package ca.saisons.mixin;

import ca.saisons.Effects;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** En hiver, les cultures à ciel ouvert ne poussent plus (une serre fonctionne). */
@Mixin({CropBlock.class, StemBlock.class})
public class CropMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void saisons$noGrowth(BlockState state, ServerLevel level, BlockPos pos, RandomSource random,
                                  CallbackInfo ci) {
        if (Effects.winter && level == level.getServer().overworld() && level.canSeeSky(pos)) ci.cancel();
    }
}
