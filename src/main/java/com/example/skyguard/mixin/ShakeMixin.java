package com.example.skyguard.mixin;

import com.example.skyguard.SkyguardClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class ShakeMixin {
    @Inject(method = "bobHurt", at = @At("TAIL"))
    private void skyguard$shake(PoseStack pose, float partial, CallbackInfo ci) {
        float s = SkyguardClient.shake;
        if (s <= 0) return;
        float t = (System.currentTimeMillis() % 100000) / 18f;
        pose.translate(Mth.sin(t * 1.7f) * 0.06f * s, Mth.cos(t * 2.3f) * 0.06f * s, 0);
    }
}
