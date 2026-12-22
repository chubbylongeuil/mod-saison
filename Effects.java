package ca.saisons;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Neige, haleine et feuilles, autour des joueurs. */
public class Effects {
    private static final int FLAGS = 2 | 16; // Informe les clients sans mettre à jour les voisins.
    private static final int RADIUS = 8;     // en chunks
    private static final int SLICES = 4;     // un chunk est balayé en 4 ticks
    private static final List<int[]> AROUND = new ArrayList<>(); // du plus proche au plus loin
    private static int cursor;
    private static boolean blizzardBefore;
    public static volatile boolean winter; // lu par CropMixin

    static {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) AROUND.add(new int[] {x, z});
        }
        AROUND.sort((a, b) -> Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]));
    }

    public static void tick(ServerLevel level, World world, int season, int day, float progress) {
        float fallen = switch (season) {
            case Saisons.WINTER -> Math.min(1f, progress / 5f);
            case Saisons.SPRING -> 1f;
            case Saisons.AUTUMN -> Math.max(0f, 1f - progress / 10f);
            default -> 0f;
        };
        int maxSnow = switch (season) {
            case Saisons.WINTER -> Math.min(8, 1 + day / 2);
            case Saisons.SPRING -> Math.max(0, 8 - day * 2 / 3);
            default -> 0;
        };
        cursor++;
        winter = season == Saisons.WINTER;
        // Blizzard les jours 4, 8 et 12 de l'hiver, pendant le premier quart de la journée.
        boolean blizzard = winter && day % 4 == 3 && world.ticks % 24000 < 6000;
        if (blizzard && !blizzardBefore) {
            level.getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("Un blizzard se lève ! Mets-toi à l'abri."), false);
        }
        blizzardBefore = blizzard;
        Disasters.tick(level, world, season, day);
        RandomSource random = level.getRandom();
        // Le vent change de direction chaque jour.
        Direction wind = Direction.from2DDataValue((int) Math.floorMod(world.ticks / 24000 * 7 + 1, 4L));
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level) continue;
            snow(level, player, maxSnow, season == Saisons.WINTER, season == Saisons.SPRING ? day : -1, wind, random);
            if (winter && day < 5) {
                litter(level, world, player, wind, random);
                if (cursor % 4 == 0) flyingLeaves(level, player, wind, random);
            } else if (season == Saisons.SPRING) {
                cleanLitter(level, world);
            }
            int[] offset = AROUND.get((cursor / SLICES) % AROUND.size());
            int cx = (player.getBlockX() >> 4) + offset[0];
            int cz = (player.getBlockZ() >> 4) + offset[1];
            if (level.hasChunk(cx, cz)) leaves(level, world, cx, cz, fallen, cursor % SLICES);
            water(level, player, season == Saisons.WINTER, random);
            if (winter) crackIce(level, player, day, random);
            if (blizzard) {
                blizzard(level, player);
                flakes(level, player, wind, random);
                flakes(level, player, wind, random);
            }
            if (season == Saisons.WINTER) {
                if (cursor % 2 == 0) flakes(level, player, wind, random);
                if (random.nextInt(80) == 0 && !player.isUnderWater()) breath(level, player);
            }
        }
    }

    private static void snow(ServerLevel level, ServerPlayer player, int max, boolean winter, int springDay,
                             Direction wind, RandomSource random) {
        for (int i = 0; i < 48; i++) {
            int x = player.getBlockX() + random.nextInt(97) - 48;
            int z = player.getBlockZ() + random.nextInt(97) - 48;
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos pos = surface(level, x, z);
            BlockState state = level.getBlockState(pos);

            // Toit en escalier : jusqu'à 4 couches, puis le surplus glisse devant le bord.
            BlockState roof = level.getBlockState(pos.below());
            if (winter && roof.getBlock() instanceof StairBlock
                    && level.getBrightness(LightLayer.BLOCK, pos) < 10) {
                if (state.isAir()) {
                    level.setBlock(pos, Blocks.SNOW.defaultBlockState(), FLAGS);
                    continue;
                }
                if (state.is(Blocks.SNOW)) {
                    int layers = state.getValue(SnowLayerBlock.LAYERS);
                    if (layers < Math.min(4, max)) {
                        level.setBlock(pos, state.setValue(SnowLayerBlock.LAYERS, layers + 1), FLAGS);
                    } else {
                        slide(level, pos, roof.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
                    }
                    continue;
                }
            }

            // Les torches et autres lumières font fondre la neige.
            boolean warm = level.getBrightness(LightLayer.BLOCK, pos) >= 10;
            if (state.is(Blocks.SNOW)) {
                int layers = state.getValue(SnowLayerBlock.LAYERS);
                boolean cold = level.getBiome(pos).value().getBaseTemperature() < 0.15f;
                if (winter && !warm) {
                    if (layers < drift(level, pos, wind, max)) {
                        level.setBlock(pos, state.setValue(SnowLayerBlock.LAYERS, layers + 1), FLAGS);
                    }
                } else if (warm || (!cold && layers > (springDay < 0 ? max : thaw(level, pos, springDay)))) {
                    BlockState next = layers == 1
                            ? Blocks.AIR.defaultBlockState()
                            : state.setValue(SnowLayerBlock.LAYERS, layers - 1);
                    level.setBlock(pos, next, FLAGS);
                }
            } else if (winter && !warm && state.isAir() && Blocks.SNOW.defaultBlockState().canSurvive(level, pos)) {
                level.setBlock(pos, Blocks.SNOW.defaultBlockState(), FLAGS);
            }
        }
    }

    /** Le dégel monte avec l'altitude ; les endroits à l'ombre fondent en dernier. */
    private static int thaw(ServerLevel level, BlockPos pos, int day) {
        int delay = Math.max(0, Math.min(5, (pos.getY() - 70) / 16));
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (wall(level, pos.relative(side).above())) {
                delay += 3;
                break;
            }
        }
        return Math.max(0, Math.min(8, 8 - Math.max(0, day - delay) * 3 / 2));
    }

    /** Pendant la chute, le vent entasse les feuilles mortes contre les murs. */
    private static void litter(ServerLevel level, World world, ServerPlayer player, Direction wind,
                               RandomSource random) {
        for (int i = 0; i < 12; i++) {
            int x = player.getBlockX() + random.nextInt(65) - 32;
            int z = player.getBlockZ() + random.nextInt(65) - 32;
            if (!level.hasChunk(x >> 4, z >> 4) || !world.leaves.containsKey(World.key(x >> 4, z >> 4))) continue;
            BlockPos pos = surface(level, x, z);
            BlockState state = level.getBlockState(pos);
            boolean thinSnow = state.is(Blocks.SNOW) && state.getValue(SnowLayerBlock.LAYERS) == 1;
            if (!state.isAir() && !thinSnow) continue;
            int distance = 0;
            for (int d = 3; d >= 1; d--) {
                if (wall(level, pos.relative(wind, d))) distance = d;
            }
            if (distance == 0 || !Blocks.LEAF_LITTER.defaultBlockState().canSurvive(level, pos)) continue;
            level.setBlock(pos, pile(5 - distance), FLAGS);
            world.litter.add(pos);
        }
    }

    private static BlockState pile(int amount) {
        BlockState state = Blocks.LEAF_LITTER.defaultBlockState();
        for (Property<?> property : state.getProperties()) {
            if (property instanceof IntegerProperty number && number.getName().equals("segment_amount")) {
                return state.setValue(number, amount);
            }
        }
        return state;
    }

    /** Au printemps, on retire seulement les tas que le mod a posés. */
    private static void cleanLitter(ServerLevel level, World world) {
        var it = world.litter.iterator();
        for (int i = 0; i < 20 && it.hasNext(); ) {
            BlockPos pos = it.next();
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            if (level.getBlockState(pos).is(Blocks.LEAF_LITTER)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
            }
            it.remove();
            i++;
        }
    }

    private static void flyingLeaves(ServerLevel level, ServerPlayer player, Direction wind, RandomSource random) {
        int[] colors = {0xD9701E, 0xB5341F, 0xE0B02A, 0x8A5A20};
        for (int i = 0; i < 4; i++) {
            double x = player.getX() + random.nextDouble() * 20 - 10 - wind.getStepX() * 4;
            double y = player.getY() + 2 + random.nextDouble() * 6;
            double z = player.getZ() + random.nextDouble() * 20 - 10 - wind.getStepZ() * 4;
            if (level.canSeeSky(BlockPos.containing(x, y, z))) {
                level.sendParticles(ColorParticleOption.create(ParticleTypes.TINTED_LEAVES,
                        0xFF000000 | colors[random.nextInt(colors.length)]), x, y, z, 1, 0.3, 0.3, 0.3, 0);
            }
        }
    }

    /** Les lacs gèlent depuis les bords en hiver et dégèlent ensuite. */
    private static void water(ServerLevel level, ServerPlayer player, boolean winter, RandomSource random) {
        for (int i = 0; i < 48; i++) {
            int x = player.getBlockX() + random.nextInt(97) - 48;
            int z = player.getBlockZ() + random.nextInt(97) - 48;
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
            BlockState state = level.getBlockState(pos);
            // Seulement l'eau d'au moins 2 blocs de profond : la glace des constructions reste intacte.
            if (!level.getBlockState(pos.below()).is(Blocks.WATER)) continue;
            if (winter) {
                if (!state.is(Blocks.WATER) || !state.getFluidState().isSource()) continue;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos next = pos.relative(side);
                    if (level.hasChunk(next.getX() >> 4, next.getZ() >> 4)
                            && !level.getBlockState(next).is(Blocks.WATER)) {
                        level.setBlock(pos, Blocks.ICE.defaultBlockState(), 3);
                        break;
                    }
                }
            } else if (state.is(Blocks.ICE) && level.getBiome(pos).value().getBaseTemperature() >= 0.15f) {
                level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
            }
        }
    }

    /** La glace de début d'hiver est mince : elle craque si on court dessus. */
    private static void crackIce(ServerLevel level, ServerPlayer player, int day, RandomSource random) {
        if (day >= 8 || !player.isSprinting() || player.isCreative() || player.isSpectator()) return;
        BlockPos under = player.blockPosition().below();
        if (!level.getBlockState(under).is(Blocks.ICE) || !level.getBlockState(under.below()).is(Blocks.WATER)
                || level.getBiome(under).value().getBaseTemperature() < 0.15f || random.nextInt(10) != 0) {
            return;
        }
        for (BlockPos p : BlockPos.betweenClosed(under.offset(-1, 0, -1), under.offset(1, 0, 1))) {
            if (level.getBlockState(p).is(Blocks.ICE) && level.getBlockState(p.below()).is(Blocks.WATER)) {
                level.setBlock(p, Blocks.WATER.defaultBlockState(), 3);
            }
        }
    }

    /** Dehors et loin d'une lumière : on gèle (cœurs) et on a faim plus vite. */
    private static void blizzard(ServerLevel level, ServerPlayer player) {
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        if (player.isCreative() || player.isSpectator() || !level.canSeeSky(head)
                || level.getBrightness(LightLayer.BLOCK, head) >= 10) {
            return;
        }
        // Le jeu retire 2 par tick : +5 donne le givre à l'écran puis les dégâts de gel.
        if (player.canFreeze()) player.setTicksFrozen(Math.min(200, player.getTicksFrozen() + 5));
        player.causeFoodExhaustion(0.03f);
    }

    /** Le dessus de la colonne : la neige s'il y en a, sinon le premier espace libre. */
    private static BlockPos surface(ServerLevel level, int x, int z) {
        BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
        // Une mince couche de neige ne compte pas dans cette carte de hauteur.
        if (!level.getBlockState(pos).is(Blocks.SNOW) && level.getBlockState(pos.below()).is(Blocks.SNOW)) {
            return pos.below();
        }
        return pos;
    }

    /** Plus de neige du côté exposé d'un mur, moins du côté abrité. */
    private static int drift(ServerLevel level, BlockPos pos, Direction wind, int max) {
        for (int d = 1; d <= 3; d++) {
            if (wall(level, pos.relative(wind, d))) return Math.min(8, max + 2);
            if (wall(level, pos.relative(wind.getOpposite(), d))) return Math.max(1, max - 3);
        }
        return max;
    }

    private static boolean wall(ServerLevel level, BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return false;
        BlockState state = level.getBlockState(pos);
        return !state.is(Blocks.SNOW) && !state.getCollisionShape(level, pos).isEmpty();
    }

    private static void slide(ServerLevel level, BlockPos roof, Direction downhill) {
        for (int d = 1; d <= 8; d++) {
            BlockPos side = roof.relative(downhill, d);
            if (!level.hasChunk(side.getX() >> 4, side.getZ() >> 4)) return;
            BlockPos ground = surface(level, side.getX(), side.getZ());
            if (ground.getY() > roof.getY() - 2) continue; // on est encore sur le toit
            if (level.getBrightness(LightLayer.BLOCK, ground) >= 10) return;
            BlockState state = level.getBlockState(ground);
            if (state.is(Blocks.SNOW)) {
                int layers = state.getValue(SnowLayerBlock.LAYERS);
                if (layers < 8) level.setBlock(ground, state.setValue(SnowLayerBlock.LAYERS, layers + 1), FLAGS);
            } else if (state.isAir() && Blocks.SNOW.defaultBlockState().canSurvive(level, ground)) {
                level.setBlock(ground, Blocks.SNOW.defaultBlockState(), FLAGS);
            }
            return;
        }
    }

    /** Valeur fixe entre 0 et 1 pour chaque position : l'ordre de chute des feuilles. */
    private static float order(BlockPos pos) {
        long h = pos.asLong() * 0x9E3779B97F4A7C15L;
        return (h >>> 40) / (float) (1 << 24);
    }

    private static void leaves(ServerLevel level, World world, int cx, int cz, float fallen, int slice) {
        long key = World.key(cx, cz);
        Map<BlockPos, World.Leaf> stored = world.leaves.get(key);
        if (slice == 0 && stored != null) {
            var it = stored.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                BlockPos pos = entry.getKey();
                if (order(pos) < fallen) continue;
                BlockState now = level.getBlockState(pos);
                // On ne remplace jamais un bloc posé par un joueur.
                if (now.isAir() || now.is(Blocks.SNOW)) {
                    BlockState leaf = BuiltInRegistries.BLOCK.getValue(Identifier.parse(entry.getValue().block()))
                            .defaultBlockState();
                    if (leaf.getBlock() instanceof LeavesBlock) {
                        level.setBlock(pos, leaf.setValue(LeavesBlock.DISTANCE, entry.getValue().distance()), FLAGS);
                    }
                }
                it.remove();
            }
        }
        if (fallen <= 0) return;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int start = (cx << 4) + slice * (16 / SLICES);
        for (int x = start; x < start + 16 / SLICES; x++) {
            for (int z = cz << 4; z < (cz << 4) + 16; z++) {
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                for (int y = top; y > top - 48 && y > level.getMinY(); y--) {
                    BlockState state = level.getBlockState(pos.set(x, y, z));
                    if (!(state.getBlock() instanceof LeavesBlock) || state.getValue(LeavesBlock.PERSISTENT)
                            || order(pos) >= fallen) continue;
                    BlockPos fixed = pos.immutable();
                    world.leaves.computeIfAbsent(key, k -> new HashMap<>()).put(fixed, new World.Leaf(
                            BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                            state.getValue(LeavesBlock.DISTANCE)));
                    // La neige posée sur cette feuille disparaît avec elle.
                    if (level.getBlockState(fixed.above()).is(Blocks.SNOW)) {
                        level.setBlock(fixed.above(), Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                    level.setBlock(fixed, Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
        }
    }

    private static void flakes(ServerLevel level, ServerPlayer player, Direction wind,
                               RandomSource random) {
        for (int i = 0; i < 25; i++) {
            double x = player.getX() + random.nextDouble() * 24 - 12;
            double y = player.getY() + 2 + random.nextDouble() * 7;
            double z = player.getZ() + random.nextDouble() * 24 - 12;
            if (level.canSeeSky(BlockPos.containing(x, y, z))) {
                // Avec un nombre de 0, les trois valeurs suivantes deviennent la vitesse (vent).
                level.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 0,
                        wind.getStepX(), -0.4, wind.getStepZ(), 0.15);
            }
        }
    }

    private static void breath(ServerLevel level, ServerPlayer player) {
        Vec3 look = player.getLookAngle();
        level.sendParticles(ParticleTypes.POOF,
                player.getX() + look.x * 0.6, player.getEyeY() - 0.2 + look.y * 0.6, player.getZ() + look.z * 0.6,
                3, 0.04, 0.02, 0.04, 0.005);
    }
}
