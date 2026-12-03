package dev.shaderflight.mixin;

import dev.shaderflight.FlightBench;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = {"renderItemInHand", "bobHurt"}, at = @At("HEAD"), cancellable = true)
    private void shaderflight$hidePlayerEffects(CallbackInfo ci) {
        if (FlightBench.hideHand()) {
            ci.cancel();
        }
    }
}
