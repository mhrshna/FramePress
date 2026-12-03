package dev.shaderflight.mixin;

import dev.shaderflight.FlightBench;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void shaderflight$beforeFrame(boolean tick, CallbackInfo ci) {
        FlightBench.frame((Minecraft) (Object) this);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void shaderflight$beforeClose(CallbackInfo ci) {
        FlightBench.close();
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"))
    private void shaderflight$beforeDisconnect(net.minecraft.client.gui.screens.Screen screen, boolean transferring,
                                                CallbackInfo ci) {
        FlightBench.disconnect();
    }
}
