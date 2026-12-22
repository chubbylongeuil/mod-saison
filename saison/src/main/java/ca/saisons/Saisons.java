package ca.saisons;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

public class Saisons implements ModInitializer {
    public static final int SUMMER = 0, WINTER = 1, SPRING = 2, AUTUMN = 3;
    public static final int DAYS = 15;
    private static final String[] NAMES = {"Été", "Hiver", "Printemps", "Automne"};
    private static final String[] IDS = {"ete", "hiver", "printemps", "automne"};

    private World world;
    private int lastDay = -1;
    private float lastRate = -1;
    private boolean slept;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(SeasonPayload.TYPE, SeasonPayload.CODEC);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            world = World.load(server);
            lastDay = -1;
            lastRate = -1;
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (world != null) world.save();
            run(server, "time of minecraft:overworld rate 1");
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(command()));
    }

    private void tick(MinecraftServer server) {
        if (world == null) return;
        ServerLevel level = server.overworld();

        // Dormir fait avancer le calendrier au matin suivant.
        boolean sleeping = false;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSleepingLongEnough()) sleeping = true;
        }
        if (slept && !sleeping && !level.isDarkOutside()) {
            world.ticks = (world.ticks / 24000 + 1) * 24000;
        }
        slept = sleeping;
        world.ticks++;

        int totalDay = (int) (world.ticks / 24000);
        int season = (totalDay / DAYS) % 4;
        int day = totalDay % DAYS;
        float progress = (world.ticks % (24000L * DAYS)) / 24000f;

        if (totalDay != lastDay) {
            lastDay = totalDay;
            newDay(server, season, day);
        }

        if (world.ticks % 20 == 0) {
            boolean night = level.isDarkOutside();
            // Plus le taux est petit, plus la période dure longtemps.
            float rate = switch (season) {
                case SUMMER -> night ? 1.35f : 0.75f;
                case AUTUMN -> night ? 1.2f : 0.85f;
                default -> night ? 0.8f : 1.3f;
            };
            if (rate != lastRate) {
                lastRate = rate;
                run(server, "time of minecraft:overworld rate " + rate);
            }
            SeasonPayload payload = new SeasonPayload(season, day, night ? 0 : 1);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (ServerPlayNetworking.canSend(p, SeasonPayload.TYPE)) ServerPlayNetworking.send(p, payload);
            }
        }

        Effects.tick(level, world, season, day, progress);
        if (world.ticks % 6000 == 0) world.save();
    }

    private void newDay(MinecraftServer server, int season, int day) {
        if (day == 0) {
            server.getPlayerList().broadcastSystemMessage(Component.literal("Nouvelle saison : " + NAMES[season]), false);
        }
        double rainChance = switch (season) {
            case SPRING -> 0.6;
            case AUTUMN -> 0.25;
            case SUMMER -> 0.1;
            default -> 0;
        };
        boolean rain = server.overworld().getRandom().nextDouble() < rainChance;
        run(server, rain ? "weather rain 10000" : "weather clear 24000");
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("saison").executes(ctx -> {
            int totalDay = (int) (world.ticks / 24000);
            String text = NAMES[(totalDay / DAYS) % 4] + ", jour " + (totalDay % DAYS + 1) + "/" + DAYS;
            ctx.getSource().sendSuccess(() -> Component.literal(text), false);
            return 1;
        });
            java.util.function.Predicate<CommandSourceStack> admin = PermissionPredicates.require(Identifier.fromNamespaceAndPath("saisons", "admin"), PermissionLevel.GAMEMASTERS);
        for (int i = 0; i < 4; i++) {
            int season = i;
            root.then(Commands.literal(IDS[i]).requires(admin).executes(ctx -> {
                world.ticks = (long) season * DAYS * 24000;
                lastDay = -1;
                return 1;
            }));
        }
                var jour = Commands.literal("jour").requires(admin);
        for (int i = 1; i <= DAYS; i++) {
            int n = i;
            jour.then(Commands.literal(Integer.toString(n)).executes(ctx -> {
                long season = world.ticks / 24000 / DAYS;
                world.ticks = (season * DAYS + n - 1) * 24000;
                lastDay = -1;
                return 1;
            }));
        }
        root.then(jour);
        return root;
    }
}
