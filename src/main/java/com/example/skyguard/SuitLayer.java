package com.example.skyguard;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Skyguard's suit and waving cape, shown while hero mode is on. */
public class SuitLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final ResourceLocation SUIT = ResourceLocation.fromNamespaceAndPath("skyguard", "textures/suit.png");
    private static final ResourceLocation CAPE = ResourceLocation.fromNamespaceAndPath("skyguard", "textures/cape.png");

    public SuitLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float swing,
                       float amount, float partial, float age, float yaw, float pitch) {
        if (p != Minecraft.getInstance().player || !SkyguardClient.heroOn || p.isInvisible()) return;
        getParentModel().renderToBuffer(pose, buffers.getBuffer(RenderType.entityTranslucent(SUIT)),
                light, OverlayTexture.NO_OVERLAY);

        boolean fly = p.getAbilities().flying;
        float speed = (float) Math.min(1, p.getDeltaMovement().length());
        // how far the cape lifts off the back, in radians
        float lift = fly ? (SkyguardClient.booming ? 0.12f : 0.25f + speed * 0.2f) : 0.08f + Math.min(1, amount) * 0.9f;
        float flutter = SkyguardClient.booming ? 1.6f : fly ? 0.9f : 0.4f;

        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(CAPE));
        int parts = 10;
        float y = 0, z = 0.17f, len = 1.25f / parts;
        for (int i = 0; i < parts; i++) {
            float a = lift + Mth.sin(age * flutter - i * 0.8f) * 0.04f * i * (0.5f + speed);
            float y2 = y + Mth.cos(a) * len, z2 = z + Mth.sin(a) * len;
            float w = 0.25f + i * 0.018f, w2 = w + 0.018f;
            float v = i / (float) parts, v2 = (i + 1) / (float) parts;
            vertex(out, pose, -w, y, z, 0, v, light);
            vertex(out, pose, w, y, z, 1, v, light);
            vertex(out, pose, w2, y2, z2, 1, v2, light);
            vertex(out, pose, -w2, y2, z2, 0, v2, light);
            y = y2;
            z = z2;
        }
        pose.popPose();
    }

    private static void vertex(VertexConsumer out, PoseStack pose, float x, float y, float z, float u, float v, int light) {
        out.addVertex(pose.last(), x, y, z).setColor(-1).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(), 0, 0, 1);
    }
}
