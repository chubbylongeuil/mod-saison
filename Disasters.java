package ca.saisons;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Avalanches, inondations, sécheresse et feux de broussailles. Désactivés par défaut. */
public class Disasters implements ModInitializer {
    private static World current;
    private static final List<BlockPos> fire = new ArrayList<>(); // front du feu en cours
    private static int fireBudget;

    @Override
    public void onInitialize() {
        Predicate<CommandSourceStack> admin = PermissionPredicates.require(
                Identifier.fromNamespaceAndPath("saisons", "admin"), PermissionLevel.GAMEMASTERS);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var root = Commands.literal("catastrophes").requires(admin);
            for (boolean on : new boolean[] {true, false}) {
                root.then(Commands.literal(on ? "on" : "off").executes(ctx -> {
                    if (current == null) return 0;
                    current.disasters = on;
                    if (!on) fire.clear();
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "Catastrophes " + (on ? "activées" : "désactivées")), true);
                    return 1;
                }));
            }
            dispatcher.register(root);
        });
    }

    public static void tick(ServerLevel level, World world, int season, int day) {
        if (current != world) {
            current = world;
            fire.clear();
        }
        RandomSource random = level.getRandom();
        boolean drought = season == Saisons.SUMMER && day >= 7 && day <= 11;

        // Les réparations se font même si les catastrophes sont désactivées.
        if (!drought) restore(level, world.dried, Blocks.AIR, Blocks.WATER.defaultBlockState());
        if (season != Saisons.SPRING || day >= 8) {
            restore(level, world.flooded, Blocks.WATER, Blocks.AIR.defaultBlockState());
        }
        if (!drought) regrow(level, world, random);
        if (!world.disasters) return;

        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level) continue;
            for (int i = 0; i < 8; i++) {
                int x = player.getBlockX() + random.nextInt(65) - 32;
                int z = player.getBlockZ() + random.nextInt(65) - 32;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                if (drought) dry(level, world, x, z);
                if (season == Saisons.SPRING && day < 5) flood(level, world, x, z);
                if (season == Saisons.WINTER && day >= 7 && random.nextInt(40) == 0) avalanche(level, x, z);
            }
            if (drought && fire.isEmpty() && random.nextInt(2400) == 0) ignite(level, player, random);
        }
        if (world.ticks % 20 == 0) burn(level, world, random);
    }

    private static BlockPos top(ServerLevel level, int x, int z) {
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void restore(ServerLevel level, List<BlockPos> list,
                                net.minecraft.world.level.block.Block expected, BlockState result) {
        for (int i = list.size() - 1, done = 0; i >= 0 && done < 20; i--) {
            BlockPos pos = list.get(i);
            if (!loaded(level, pos)) continue;
            if (level.getBlockState(pos).is(expected)) level.setBlock(pos, result, 3);
            list.remove(i);
            done++;
        }
    }

    /** Les mares d'un bloc de profond s'assèchent (pas l'eau d'irrigation). */
    private static void dry(ServerLevel level, World world, int x, int z) {
        BlockPos pos = top(level, x, z).below();
        BlockState state = level.getBlockState(pos);
        BlockState ground = level.getBlockState(pos.below());
        if (!state.is(Blocks.WATER) || !state.getFluidState().isSource()
                || !(ground.is(BlockTags.DIRT) || ground.is(Blocks.SAND) || ground.is(Blocks.GRAVEL))) {
            return;
        }
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-4, 0, -4), pos.offset(4, 1, 4))) {
            if (loaded(level, p) && level.getBlockState(p).is(Blocks.FARMLAND)) return;
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        world.dried.add(pos);
    }

    /** L'eau de fonte déborde sur les champs et les berges. */
    private static void flood(ServerLevel level, World world, int x, int z) {
        BlockPos pos = top(level, x, z);
        BlockState state = level.getBlockState(pos);
        BlockState ground = level.getBlockState(pos.below());
        if (!(state.isAir() || state.getBlock() instanceof CropBlock)
                || !(ground.is(Blocks.FARMLAND) || ground.is(Blocks.GRASS_BLOCK))) {
            return;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int d = 1; d <= 4; d++) {
                BlockPos near = pos.below().relative(side, d);
                if (loaded(level, near) && level.getBlockState(near).is(Blocks.WATER)) {
                    if (!state.isAir()) level.destroyBlock(pos, true);
                    level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2 | 16);
                    world.flooded.add(pos);
                    return;
                }
            }
        }
    }

    /** La neige épaisse sur une pente sans arbres dévale. Seule la neige est déplacée. */
    private static void avalanche(ServerLevel level, int x, int z) {
        BlockPos start = top(level, x, z);
        if (!level.getBlockState(start).is(Blocks.SNOW)) start = start.below();
        BlockState snow = level.getBlockState(start);
        if (!snow.is(Blocks.SNOW) || snow.getValue(SnowLayerBlock.LAYERS) < 5) return;
        for (BlockPos p : BlockPos.betweenClosed(start.offset(-4, -2, -4), start.offset(4, 3, 4))) {
            if (loaded(level, p) && level.getBlockState(p).is(BlockTags.LOGS)) return; // les arbres retiennent
        }
        BlockPos pos = start;
        int carried = 0;
        for (int step = 0; step < 24; step++) {
            BlockPos next = null;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos n = pos.relative(side);
                if (!loaded(level, n)) continue;
                BlockPos ground = top(level, n.getX(), n.getZ());
                if (level.getBlockState(ground.below()).is(Blocks.SNOW)) ground = ground.below();
                if (ground.getY() < pos.getY() && (next == null || ground.getY() < next.getY())) next = ground;
            }
            if (next == null) break;
            BlockState here = level.getBlockState(pos);
            if (here.is(Blocks.SNOW)) {
                carried += here.getValue(SnowLayerBlock.LAYERS) - 1;
                level.setBlock(pos, Blocks.SNOW.defaultBlockState(), 2 | 16);
            }
            level.sendParticles(ParticleTypes.POOF, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5,
                    12, 1, 0.6, 1, 0.05);
            for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
                if (p.level() == level && p.blockPosition().closerThan(pos, 2.5)) {
                    p.hurtServer(level, level.damageSources().freeze(), 3f);
                }
            }
            pos = next;
        }
        BlockState end = level.getBlockState(pos);
        if (carried > 0 && (end.isAir() || end.is(Blocks.SNOW))) {
            level.setBlock(pos, Blocks.SNOW.defaultBlockState()
                    .setValue(SnowLayerBlock.LAYERS, Math.min(8, carried)), 2 | 16);
        }
    }

    private static void ignite(ServerLevel level, ServerPlayer player, RandomSource random) {
        int x = player.getBlockX() + random.nextInt(49) - 24;
        int z = player.getBlockZ() + random.nextInt(49) - 24;
        if (!level.hasChunk(x >> 4, z >> 4)) return;
        BlockPos ground = top(level, x, z).below();
        if (!level.getBlockState(ground).is(Blocks.GRASS_BLOCK) || level.isRaining()) return;
        fire.add(ground);
        fireBudget = 250;
        level.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal("La foudre a allumé un feu de broussailles !"), false);
    }

    /** Feu simulé : il ne touche que l'herbe, jamais les constructions ; l'eau et les chemins l'arrêtent. */
    private static void burn(ServerLevel level, World world, RandomSource random) {
        if (level.isRaining()) fire.clear();
        List<BlockPos> next = new ArrayList<>();
        for (BlockPos ground : fire) {
            if (!loaded(level, ground) || !level.getBlockState(ground).is(Blocks.GRASS_BLOCK)) continue;
            BlockPos above = ground.above();
            BlockState plant = level.getBlockState(above);
            if (!plant.isAir() && plant.canBeReplaced() && plant.getFluidState().isEmpty()) {
                level.setBlock(above, Blocks.AIR.defaultBlockState(), 3);
            }
            level.setBlock(ground, Blocks.COARSE_DIRT.defaultBlockState(), 2 | 16);
            world.burned.add(ground);
            level.sendParticles(ParticleTypes.FLAME, above.getX() + 0.5, above.getY() + 0.2, above.getZ() + 0.5,
                    8, 0.3, 0.2, 0.3, 0.01);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, above.getX() + 0.5, above.getY() + 0.8, above.getZ() + 0.5,
                    2, 0.2, 0.3, 0.2, 0.01);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos n = ground.relative(side);
                if (!loaded(level, n) || fireBudget <= 0 || random.nextFloat() > 0.6f) continue;
                BlockPos g = top(level, n.getX(), n.getZ()).below();
                if (Math.abs(g.getY() - ground.getY()) <= 1 && level.getBlockState(g).is(Blocks.GRASS_BLOCK)) {
                    next.add(g);
                    fireBudget--;
                }
            }
        }
        fire.clear();
        fire.addAll(next);
    }

    /** La terre brûlée reverdit vite et de jeunes arbres y poussent. */
    private static void regrow(ServerLevel level, World world, RandomSource random) {
        if (world.burned.isEmpty() || random.nextInt(10) != 0) return;
        int i = random.nextInt(world.burned.size());
        BlockPos pos = world.burned.get(i);
        if (!loaded(level, pos)) return;
        if (level.getBlockState(pos).is(Blocks.COARSE_DIRT)) {
            level.setBlock(pos, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            if (level.getBlockState(pos.above()).isAir() && random.nextInt(25) == 0) {
                level.setBlock(pos.above(), Blocks.OAK_SAPLING.defaultBlockState(), 3);
            }
        }
        world.burned.remove(i);
    }
}
