package dev.shaderflight.mixin;

import dev.shaderflight.FlightBench;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Hud.class)
abstract class HudMixin {
    @Inject(method = "isHidden", at = @At("HEAD"), cancellable = true)
    private void shaderflight$hideHandsForIris(CallbackInfoReturnable<Boolean> cir) {
        if (FlightBench.hideHand()) {
            cir.setReturnValue(true);
        }
    }
}
