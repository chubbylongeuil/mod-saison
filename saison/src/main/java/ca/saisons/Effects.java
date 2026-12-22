package ca.saisons;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Neige, haleine et feuilles, autour des joueurs. */
public class Effects {
    private static final int FLAGS = 2 | 16; // Informe les clients sans mettre à jour les voisins.
    private static final int RADIUS = 8;     // en chunks
    private static int cursor;

    public static void tick(ServerLevel level, World world, int season, int day, float progress) {
        float fallen = switch (season) {
            case Saisons.WINTER -> Math.min(1f, progress / 5f);
            case Saisons.SPRING -> 1f;
            case Saisons.AUTUMN -> Math.max(0f, 1f - progress / 10f);
            default -> 0f;
        };
        int maxSnow = switch (season) {
            case Saisons.WINTER -> Math.min(4, 1 + day / 3);
            case Saisons.SPRING -> Math.max(0, 4 - day / 2);
            default -> 0;
        };
        cursor++;
        RandomSource random = level.getRandom();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level) continue;
            snow(level, player, maxSnow, season == Saisons.WINTER, random);
            int side = RADIUS * 2 + 1;
            int index = cursor % (side * side);
            int cx = (player.getBlockX() >> 4) + index % side - RADIUS;
            int cz = (player.getBlockZ() >> 4) + index / side - RADIUS;
            if (level.hasChunk(cx, cz)) leaves(level, world, cx, cz, fallen);
            if (season == Saisons.WINTER) {
                if (cursor % 2 == 0) flakes(level, player, random);
                if (random.nextInt(80) == 0 && !player.isUnderWater()) breath(level, player);
            }
        }
    }

    private static void snow(ServerLevel level, ServerPlayer player, int max, boolean winter, RandomSource random) {
        for (int i = 0; i < 48; i++) {
            int x = player.getBlockX() + random.nextInt(97) - 48;
            int z = player.getBlockZ() + random.nextInt(97) - 48;
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
            // Une mince couche de neige ne compte pas dans cette carte de hauteur.
            BlockState state = level.getBlockState(pos);
            BlockState below = level.getBlockState(pos.below());
            if (!state.is(Blocks.SNOW) && below.is(Blocks.SNOW)) {
                pos = pos.below();
                state = below;
            }
            if (state.is(Blocks.SNOW)) {
                int layers = state.getValue(SnowLayerBlock.LAYERS);
                if (winter && layers < max) {
                    level.setBlock(pos, state.setValue(SnowLayerBlock.LAYERS, layers + 1), FLAGS);
                } else if (!winter && layers > max && level.getBiome(pos).value().getBaseTemperature() >= 0.15f) {
                    BlockState next = max == 0 && layers == 1
                            ? Blocks.AIR.defaultBlockState()
                            : state.setValue(SnowLayerBlock.LAYERS, layers - 1);
                    level.setBlock(pos, next, FLAGS);
                }
            } else if (winter && state.isAir() && Blocks.SNOW.defaultBlockState().canSurvive(level, pos)) {
                level.setBlock(pos, Blocks.SNOW.defaultBlockState(), FLAGS);
            }
        }
    }

    /** Valeur fixe entre 0 et 1 pour chaque position : l'ordre de chute des feuilles. */
    private static float order(BlockPos pos) {
        long h = pos.asLong() * 0x9E3779B97F4A7C15L;
        return (h >>> 40) / (float) (1 << 24);
    }

    private static void leaves(ServerLevel level, World world, int cx, int cz, float fallen) {
        long key = World.key(cx, cz);
        Map<BlockPos, World.Leaf> stored = world.leaves.get(key);
        if (stored != null) {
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
        for (int x = cx << 4; x < (cx << 4) + 16; x++) {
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

    private static void flakes(ServerLevel level, ServerPlayer player, RandomSource random) {
        for (int i = 0; i < 25; i++) {
            double x = player.getX() + random.nextDouble() * 24 - 12;
            double y = player.getY() + 2 + random.nextDouble() * 7;
            double z = player.getZ() + random.nextDouble() * 24 - 12;
            if (level.canSeeSky(BlockPos.containing(x, y, z))) {
                level.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 1, 0.2, 0.2, 0.2, 0.01);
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
