package com.example.skyguard;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalBlockTags;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.*;

public class SkyguardClient implements ClientModInitializer {
    private KeyMapping hero, boom, laser, carry, clap, speed, senses, xray, hearing;
    private boolean xrayOn, booming;
    private final List<BlockPos> ores = new ArrayList<>();

    private static KeyMapping key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("Skyguard: " + name, code, "Skyguard"));
    }

    private static void send(int id) { ClientPlayNetworking.send(new Power(id)); }

    @Override
    public void onInitializeClient() {
        hero = key("Hero mode", GLFW.GLFW_KEY_R);
        boom = key("Sonic flight (hold)", GLFW.GLFW_KEY_V);
        laser = key("Laser eyes (hold)", GLFW.GLFW_KEY_Z);
        carry = key("Carry or drop mob", GLFW.GLFW_KEY_G);
        clap = key("Thunder clap", GLFW.GLFW_KEY_C);
        speed = key("Super speed", GLFW.GLFW_KEY_B);
        senses = key("Perception", GLFW.GLFW_KEY_N);
        xray = key("X-ray vision", GLFW.GLFW_KEY_X);
        hearing = key("Super hearing", GLFW.GLFW_KEY_H);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(this::render);
    }

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) { ores.clear(); xrayOn = false; return; }
        while (hero.consumeClick()) send(Power.HERO);
        while (carry.consumeClick()) send(Power.CARRY);
        while (clap.consumeClick()) send(Power.CLAP);
        while (speed.consumeClick()) send(Power.SPEED);
        while (senses.consumeClick()) send(Power.SENSES);
        if (laser.isDown()) send(Power.LASER);

        boolean boost = boom.isDown() && mc.player.getAbilities().flying;
        if (boost) {
            mc.player.setDeltaMovement(mc.player.getLookAngle().scale(3));
            if (!booming) send(Power.BOOM);
        }
        booming = boost;

        while (xray.consumeClick()) { xrayOn = !xrayOn; ores.clear(); }
        if (xrayOn && (ores.isEmpty() || mc.player.tickCount % 20 == 0)) {
            ores.clear();
            BlockPos c = mc.player.blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(c.offset(-16, -16, -16), c.offset(16, 16, 16)))
                if (mc.level.getBlockState(pos).is(ConventionalBlockTags.ORES)) ores.add(pos.immutable());
        }

        while (hearing.consumeClick()) {
            List<Mob> mobs = new ArrayList<>(mc.level.getEntitiesOfClass(Mob.class, mc.player.getBoundingBox().inflate(48)));
            mobs.sort(Comparator.comparingDouble(m -> m.distanceToSqr(mc.player)));
            mc.player.displayClientMessage(Component.literal("You hear " + mobs.size() + " mobs. Nearest:"), false);
            for (Mob m : mobs.subList(0, Math.min(10, mobs.size())))
                mc.player.displayClientMessage(Component.literal(" - ").append(m.getName())
                        .append(" at " + m.getBlockX() + ", " + m.getBlockY() + ", " + m.getBlockZ()), false);
        }
    }

    private void render(WorldRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (!xrayOn || mc.level == null || mc.player == null) return;
        Vec3 cam = ctx.camera().getPosition();
        PoseStack pose = ctx.matrixStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        boolean any = false;
        for (BlockPos p : ores) {   // ores in yellow
            LevelRenderer.renderLineBox(pose, buf, new AABB(p), 1f, 0.9f, 0f, 1f);
            any = true;
        }
        for (Mob m : mc.level.getEntitiesOfClass(Mob.class, mc.player.getBoundingBox().inflate(48))) {   // mobs in red
            LevelRenderer.renderLineBox(pose, buf, m.getBoundingBox(), 1f, 0f, 0f, 1f);
            any = true;
        }
        if (any) BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.enableDepthTest();
        pose.popPose();
    }
}
