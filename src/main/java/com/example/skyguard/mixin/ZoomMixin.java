package com.example.skyguard.mixin;

import com.example.skyguard.Visions;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class ZoomMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void skyguard$zoom(Camera camera, float partial, boolean world, CallbackInfoReturnable<Double> cir) {
        if (world) cir.setReturnValue(cir.getReturnValue() * Visions.fov(partial));
    }
}
