package dev.shaderflight.mixin;

import dev.shaderflight.FlightBench;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GuiMixin {
    @Shadow @Final private GuiRenderState guiRenderState;

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void shaderflight$hideInterface(DeltaTracker tracker, boolean renderLevel, boolean toasts, CallbackInfo ci) {
        if (FlightBench.hideHud()) {
            guiRenderState.reset();
            guiRenderState.isHudHidden = true;
            ci.cancel();
        }
    }
}
