package ca.saisons.client;

import ca.saisons.Saisons;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

/** Animations et interface, côté joueur seulement. */
public class Ambiance implements ClientModInitializer {
    private static final String[] NAMES = {"Été", "Hiver", "Printemps", "Automne"};
    private static final int[] ACCENTS = {0xFFFFD84A, 0xFF9FDCFF, 0xFF8CE57A, 0xFFF08A2C};
    private static final int[] LEAVES = {0xFFD9701E, 0xFFB5341F, 0xFFE0B02A, 0xFF8A5A20};
    private static final int[] RAINBOW = {0xFF3B30, 0xFF9500, 0xFFCC00, 0x34C759, 0x32ADE6, 0x3F51D5, 0xAF52DE};

    private static int ticks;
    private static int shownSeason = -1;
    private static long bannerStart;
    private static boolean wasRaining;
    private static int rainbow;
    private static double rx, ry, rz, sideX, sideZ;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(Ambiance::tick);

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("saisons", "interface"), graphics -> {
            Minecraft client = Minecraft.getInstance();
            int season = SaisonsClient.season;
            if (season < 0 || client.level == null) return;

            // Petit calendrier en haut à gauche, avec une barre de progression.
            graphics.fill(4, 4, 96, 24, 0x80000000);
            graphics.fill(4, 4, 7, 24, ACCENTS[season]);
            graphics.text(client.font, NAMES[season] + "  " + (SaisonsClient.day + 1) + "/15", 12, 8,
                    0xFFFFFFFF, true);
            graphics.fill(12, 19, 92, 21, 0x60FFFFFF);
            graphics.fill(12, 19, 12 + 80 * (SaisonsClient.day + 1) / 15, 21, ACCENTS[season]);

            // Grande bannière qui glisse à l'écran quand la saison change.
            float age = (System.currentTimeMillis() - bannerStart) / 1000f;
            if (age < 5f) {
                float shown = Math.min(1f, Math.min(age / 0.7f, (5f - age) / 0.7f));
                float eased = 1f - (1f - shown) * (1f - shown) * (1f - shown);
                int y = (int) (-40 + eased * 80);
                int middle = graphics.guiWidth() / 2;
                graphics.fill(middle - 90, y, middle + 90, y + 28, 0xB0000000);
                graphics.fill(middle - (int) (90 * eased), y + 26, middle + (int) (90 * eased), y + 28, ACCENTS[season]);
                graphics.centeredText(client.font, "~ " + NAMES[season] + " ~", middle, y + 10, ACCENTS[season]);
            }
        });
    }

    private static void tick(Minecraft client) {
        ClientLevel level = client.level;
        int season = SaisonsClient.season;
        if (level == null || client.player == null || season < 0) {
            shownSeason = -1;
            rainbow = 0;
            return;
        }
        if (client.isPaused()) return;
        if (season != shownSeason) {
            shownSeason = season;
            bannerStart = System.currentTimeMillis();
        }
        if (level.dimension() != Level.OVERWORLD) return;

        ticks++;
        RandomSource random = level.getRandom();
        double x = client.player.getX(), y = client.player.getY(), z = client.player.getZ();
        boolean outside = level.canSeeSky(client.player.blockPosition().above());
        boolean night = !SaisonsClient.daylight;
        boolean raining = level.isRaining();

        // Arc-en-ciel pendant une minute après la pluie, devant le joueur.
        if (wasRaining && !raining && !night && season != Saisons.WINTER && outside) {
            double angle = Math.toRadians(client.player.getYRot());
            rx = x - Math.sin(angle) * 22;
            ry = y;
            rz = z + Math.cos(angle) * 22;
            sideX = Math.cos(angle);
            sideZ = Math.sin(angle);
            rainbow = 1200;
        }
        wasRaining = raining;
        if (rainbow > 0 && rainbow-- % 5 == 0) {
            for (int band = 0; band < RAINBOW.length; band++) {
                double radius = 17 - band * 0.45;
                for (int i = 0; i <= 30; i++) {
                    double a = Math.PI * i / 30;
                    level.addParticle(new DustParticleOptions(RAINBOW[band], 1.4f),
                            rx + Math.cos(a) * radius * sideX, ry + Math.sin(a) * radius,
                            rz + Math.cos(a) * radius * sideZ, 0, 0, 0);
                }
            }
        }
        if (!outside) return;

        double px = x + random.nextDouble() * 24 - 12;
        double pz = z + random.nextDouble() * 24 - 12;

        if (season == Saisons.SUMMER && night && ticks % 2 == 0) {
            level.addParticle(ParticleTypes.FIREFLY, px, y + random.nextDouble() * 3, pz, 0, 0, 0);
        }
        if (season == Saisons.SPRING && !night && !raining && ticks % 3 == 0) {
            level.addParticle(ParticleTypes.CHERRY_LEAVES, px, y + 4 + random.nextDouble() * 5, pz, 0, 0, 0);
        }
        if (season == Saisons.AUTUMN) {
            BlockPos pos = BlockPos.containing(px, y + 6, pz);
            if (ticks % 3 == 0 && level.canSeeSky(pos)) {
                level.addParticle(ColorParticleOption.create(ParticleTypes.TINTED_LEAVES,
                        LEAVES[random.nextInt(LEAVES.length)]), px, y + 6, pz, 0, 0, 0);
            }
            // Petit tourbillon de feuilles au sol, de temps en temps.
            double a = ticks * 0.35;
            if (ticks % 400 < 60) {
                double height = (ticks % 400) / 25.0;
                level.addParticle(ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, LEAVES[ticks % 4]),
                        x + 5 + Math.cos(a) * (0.5 + height / 2), y + height, z + Math.sin(a) * (0.5 + height / 2),
                        0, 0, 0);
            }
        }
        // Aurore boréale : des rideaux qui ondulent vers le nord, les nuits d'hiver.
        if (season == Saisons.WINTER && night && !raining && ticks % 6 == 0) {
            for (int i = -18; i <= 18; i += 2) {
                double wave = Math.sin(i * 0.25 + ticks * 0.02);
                for (int h = 0; h < 5; h++) {
                    int color = h < 3 ? 0x3CFFA0 : h == 3 ? 0x35C8FF : 0xA060FF;
                    level.addParticle(new DustParticleOptions(color, 2.0f),
                            x + i, y + 13 + h * 1.3 + wave * 2, z - 20 + wave * 3, 0, 0, 0);
                }
            }
        }
        // Étoiles filantes les nuits d'été et d'hiver.
        if (night && !raining && (season == Saisons.SUMMER || season == Saisons.WINTER)
                && random.nextInt(300) == 0) {
            for (int i = 0; i < 14; i++) {
                level.addParticle(ParticleTypes.END_ROD, px - i * 0.5, y + 18 + i * 0.2, pz, 0.9, -0.3, 0);
            }
        }
    }
}
