package com.example.skyguard.mixin;

import com.example.skyguard.SkyguardClient;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public class LeanMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V", at = @At("RETURN"))
    private void skyguard$lean(AbstractClientPlayer p, PoseStack pose, float age, float yaw, float partial, float scale, CallbackInfo ci) {
        if (p != Minecraft.getInstance().player) return;
        float lean = Mth.lerp(partial, SkyguardClient.prevLean, SkyguardClient.lean);
        if (lean < 1) return;
        pose.translate(0, 0.9, 0);
        pose.mulPose(Axis.XP.rotationDegrees(-lean));
        pose.translate(0, -0.9, 0);
    }
}
