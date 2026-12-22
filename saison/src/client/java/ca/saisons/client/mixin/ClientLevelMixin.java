package ca.saisons.client.mixin;

import ca.saisons.client.SeasonColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
public class ClientLevelMixin {
    @Inject(method = "calculateBlockTint", at = @At("RETURN"), cancellable = true)
    private void saisons$tint(BlockPos pos, ColorResolver resolver, CallbackInfoReturnable<Integer> cir) {
        if (resolver == BiomeColors.GRASS_COLOR_RESOLVER) {
            cir.setReturnValue(SeasonColors.apply(cir.getReturnValueI(), pos, false));
        } else if (resolver == BiomeColors.FOLIAGE_COLOR_RESOLVER) {
            cir.setReturnValue(SeasonColors.apply(cir.getReturnValueI(), pos, true));
        }
    }
}
