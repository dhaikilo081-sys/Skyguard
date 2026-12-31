package com.example.skyguard.mixin;

import com.example.skyguard.SkyguardClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws Skyguard's own arms in first person while a power pose is active. */
@Mixin(ItemInHandRenderer.class)
public class FirstPersonMixin {
    @Unique private final Vector3f[] skyguard$hand = {new Vector3f(0.6f, -0.9f, -0.7f), new Vector3f(-0.6f, -0.9f, -0.7f)};

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void skyguard$arms(float partial, PoseStack pose, MultiBufferSource.BufferSource buffers,
                               LocalPlayer player, int light, CallbackInfo ci) {
        if (!SkyguardClient.heroOn || player.isInvisible()) return;
        boolean empty = player.getMainHandItem().isEmpty();
        boolean clap = SkyguardClient.clapTicks > 0;
        boolean carry = !player.getPassengers().isEmpty();
        boolean punch = empty && player.getAttackAnim(partial) > 0;
        boolean flying = empty && player.getAbilities().flying;
        if (!(clap || carry || punch || flying)) return;

        PlayerRenderer renderer = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher()
                .<AbstractClientPlayer>getRenderer(player);
        float age = player.tickCount + partial;
        float bob = Mth.sin(age * 0.12f) * 0.03f;

        for (int i = 0; i < 2; i++) {
            float s = i == 0 ? 1 : -1;          // 0 = right arm, 1 = left arm
            Vector3f at, dir;
            if (clap) {
                float t = SkyguardClient.clapTicks - partial;
                float x = t > 8 ? 0.85f : t > 6 ? Mth.lerp((8 - t) / 2f, 0.85f, 0.07f) : 0.07f;
                at = new Vector3f(x * s, -0.22f, -0.8f);
                dir = new Vector3f(-0.55f * s, 0.25f, -1);
            } else if (carry) {
                at = new Vector3f(0.55f * s, 0.25f, -0.8f);
                dir = new Vector3f(0, 1, -0.5f);
            } else if (punch) {
                float k = i == 0 ? Mth.sin(player.getAttackAnim(partial) * Mth.PI) : 0;
                at = new Vector3f(Mth.lerp(k, 0.55f, 0.08f) * s, Mth.lerp(k, -0.45f, -0.12f), Mth.lerp(k, -0.65f, -1.2f));
                dir = new Vector3f(-0.15f * s, 0.3f, -1);
            } else if (SkyguardClient.booming) {
                float shake = Mth.sin(age * 2.7f + i) * 0.008f;
                at = new Vector3f(0.3f * s + shake, -0.25f + shake, -1.0f);
                dir = new Vector3f(-0.12f * s, 0.18f, -1);
            } else if (SkyguardClient.lean > 20) {
                at = i == 0 ? new Vector3f(0.32f, -0.23f + bob, -1.0f) : new Vector3f(-0.7f, -0.65f - bob, -0.55f);
                dir = i == 0 ? new Vector3f(-0.12f, 0.2f, -1) : new Vector3f(-0.2f, -0.1f, -1);
            } else {                            // hovering: relaxed, slightly out
                at = new Vector3f(0.65f * s, -0.52f + bob * s, -0.75f);
                dir = new Vector3f(0.3f * s, -0.35f, -1);
            }
            // glide between poses; clap and punch stay sharp
            Vector3f hand = skyguard$hand[i];
            if (clap || punch) hand.set(at);
            else hand.lerp(at, 0.2f);
            skyguard$draw(renderer, pose, buffers, light, player, i == 0, hand, dir.normalize());
        }
        buffers.endBatch();
        ci.cancel();
    }

    @Unique
    private void skyguard$draw(PlayerRenderer renderer, PoseStack pose, MultiBufferSource buffers, int light,
                               LocalPlayer player, boolean right, Vector3f hand, Vector3f dir) {
        PlayerModel<AbstractClientPlayer> model = renderer.getModel();
        pose.pushPose();
        pose.translate(hand.x, hand.y, hand.z);
        pose.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir));
        pose.translate(right ? 0.375f : -0.375f, -0.75f, 0);   // put the fist at the target point
        if (right) renderer.renderRightHand(pose, buffers, light, player);
        else renderer.renderLeftHand(pose, buffers, light, player);

        ResourceLocation suit = ResourceLocation.fromNamespaceAndPath("skyguard", "textures/suit.png");
        var out = buffers.getBuffer(RenderType.entityTranslucent(suit));
        (right ? model.rightArm : model.leftArm).render(pose, out, light, OverlayTexture.NO_OVERLAY);
        (right ? model.rightSleeve : model.leftSleeve).render(pose, out, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}
