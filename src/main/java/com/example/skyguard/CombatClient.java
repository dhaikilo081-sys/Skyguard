package com.example.skyguard;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.*;

/** Keys, animations, cracks and debris for the v7 combat moves. */
public final class CombatClient {
    private static final int NONE = 0, KICK = 1, UPPER = 2, POUND = 3, FINISH = 4;
    private static int move, ticks, age, nextCrack = 900000;
    public static boolean pounding;
    private static CameraType camera;
    private static KeyMapping kick, upper, pound, finish, catchKey, deflect;
    private static final List<Debris> debris = new ArrayList<>();
    private static final Map<Integer, Crack> cracks = new HashMap<>();
    private static final Random random = new Random();
    private record Crack(BlockPos pos, int born) {}
    private static final class Debris { Vec3 pos, old, speed; int rgb, life; double size; }

    private static KeyMapping key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("Skyguard: " + name, code, "Skyguard"));
    }

    static void init() {
        kick = key("Kick", GLFW.GLFW_KEY_COMMA);
        upper = key("Uppercut", GLFW.GLFW_KEY_PERIOD);
        pound = key("Ground pound", GLFW.GLFW_KEY_SEMICOLON);
        finish = key("Combat finisher", GLFW.GLFW_KEY_APOSTROPHE);
        catchKey = key("Catch projectile", GLFW.GLFW_KEY_LEFT_BRACKET);
        deflect = key("Deflect (hold)", GLFW.GLFW_KEY_RIGHT_BRACKET);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(CombatClient::render);
        HudRenderCallback.EVENT.register((g, delta) -> {
            if (move != FINISH) return;               // cinematic bars
            int w = g.guiWidth(), h = g.guiHeight(), bar = h / 8;
            g.fill(0, 0, w, bar, 0xFF000000);
            g.fill(0, h - bar, w, h, 0xFF000000);
            g.drawCenteredString(Minecraft.getInstance().font, "FINISHER", w / 2, h - bar / 2 - 4, 0xFFF0BE32);
        });
    }

    private static void send(int id) { ClientPlayNetworking.send(new Power(id)); }

    private static void start(int m, int length) { move = m; ticks = length; }

    static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            move = ticks = 0;
            pounding = false;
            camera = null;
            debris.clear();
            cracks.clear();
            return;
        }
        age++;
        updateDebris(mc);
        if (ticks > 0 && --ticks == 0) {
            if (move == FINISH && camera != null) {
                mc.options.setCameraType(camera);
                camera = null;
            }
            move = NONE;
        }
        if (move == FINISH) {
            mc.player.setDeltaMovement(Vec3.ZERO);
            if (ticks == 40 || ticks == 32 || ticks == 24 || ticks == 16 || ticks == 4) {
                SkyguardClient.shake = 0.7f;
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
            if (ticks == 4) impact(mc.player.position().add(mc.player.getLookAngle().scale(2)), 4);
            return;
        }
        boolean hero = SkyguardClient.heroOn;
        while (kick.consumeClick()) if (hero && move == NONE) { start(KICK, 8); send(Power.KICK); dash(mc); }
        while (upper.consumeClick()) if (hero && move == NONE) {
            start(UPPER, 10);
            send(Power.UPPER);
            mc.player.swing(InteractionHand.MAIN_HAND);
            dash(mc);
        }
        while (pound.consumeClick()) if (hero && move == NONE) {
            pounding = true;
            start(POUND, 60);
            if (mc.player.onGround()) mc.player.setDeltaMovement(0, 1.2, 0);
        }
        if (pounding) {
            if (!mc.player.onGround() && ticks < 52) {
                mc.player.getAbilities().flying = false;
                mc.player.onUpdateAbilities();
                mc.player.setDeltaMovement(0, -2.5, 0);
            } else if (mc.player.onGround() && ticks < 58) {
                send(Power.POUND);
                impact(mc.player.position(), 7);
                pounding = false;
                start(POUND, 6);
            }
            if (ticks <= 1) pounding = false;
        }
        while (finish.consumeClick()) if (hero && move == NONE) {
            if (Combat.finishable(mc.player) == null) continue;
            send(Power.FINISH);
            start(FINISH, 48);
            camera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        }
        while (catchKey.consumeClick()) if (hero) { send(Power.CATCH); mc.player.swing(InteractionHand.MAIN_HAND); }
        if (hero && deflect.isDown()) {
            send(Power.DEFLECT);
            if (age % 5 == 0) mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private static void dash(Minecraft mc) {           // air combat lunge
        if (mc.player.getAbilities().flying) mc.player.setDeltaMovement(mc.player.getLookAngle().scale(1.1));
    }

    /** Applies the current move to the model. Returns true if a move is playing. */
    public static boolean pose(ModelPart rightArm, ModelPart leftArm, ModelPart rightLeg, ModelPart leftLeg) {
        if (move == NONE) return false;
        rightArm.yRot = leftArm.yRot = 0;
        if (move == KICK) {
            rightLeg.xRot = ticks > 5 ? 0.6f : -1.8f;
            leftLeg.xRot = 0.2f;
            rightArm.xRot = 0.6f;
            leftArm.xRot = -0.8f;
        } else if (move == UPPER) {
            rightArm.xRot = ticks > 7 ? 0.8f : -2.9f;
            leftArm.xRot = -0.6f;
            leftLeg.xRot = -0.5f;
        } else if (move == POUND) {
            float x = pounding && ticks > 52 ? -3.0f : -0.7f;
            rightArm.xRot = leftArm.xRot = x;
            rightLeg.xRot = -0.9f;
            leftLeg.xRot = 0.3f;
        } else {                                       // finisher: left, right, left, then uppercut
            boolean right = (ticks / 8) % 2 == 0;
            rightArm.xRot = right ? -1.6f : -0.3f;
            leftArm.xRot = right ? -0.3f : -1.6f;
            rightLeg.xRot = ticks % 16 < 8 ? -0.4f : 0.3f;
            leftLeg.xRot = -rightLeg.xRot;
            if (ticks < 14) rightArm.xRot = -2.9f;
        }
        return true;
    }

    /** Cosmetic cracks and flying debris. No blocks are changed. */
    static void impact(Vec3 at, int radius) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        BlockPos c = BlockPos.containing(at.x, at.y - 0.5, at.z);
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-radius, -2, -radius), c.offset(radius, 1, radius))) {
            BlockState s = mc.level.getBlockState(p);
            double d = Math.sqrt(p.distSqr(c));
            if (s.isAir() || d > radius || !mc.level.getBlockState(p.above()).isAir()) continue;
            if (random.nextFloat() < 0.6f) {
                int id = nextCrack++;
                mc.levelRenderer.destroyBlockProgress(id, p.immutable(), Math.max(1, 9 - (int) (d * 9 / (radius + 1))));
                cracks.put(id, new Crack(p.immutable(), age));
            }
            if (debris.size() < 150 && random.nextFloat() < 0.4f) {
                Debris bit = new Debris();
                bit.pos = bit.old = Vec3.atCenterOf(p).add(0, 0.6, 0);
                bit.speed = new Vec3((p.getX() - c.getX()) * 0.04 + random.nextGaussian() * 0.06,
                        0.25 + random.nextDouble() * 0.4, (p.getZ() - c.getZ()) * 0.04 + random.nextGaussian() * 0.06);
                bit.rgb = s.getMapColor(mc.level, p).col;
                bit.life = 30 + random.nextInt(25);
                bit.size = 0.1 + random.nextDouble() * 0.22;
                debris.add(bit);
            }
        }
    }

    private static void updateDebris(Minecraft mc) {
        for (Debris d : debris) {
            d.old = d.pos;
            d.speed = d.speed.add(0, -0.05, 0).scale(0.98);
            Vec3 next = d.pos.add(d.speed);
            if (!mc.level.getBlockState(BlockPos.containing(next)).isAir() && d.speed.y < 0)
                d.speed = new Vec3(d.speed.x * 0.5, -d.speed.y * 0.35, d.speed.z * 0.5);
            else d.pos = next;
            d.life--;
        }
        debris.removeIf(d -> d.life <= 0);
        cracks.entrySet().removeIf(e -> {
            if (age - e.getValue().born() < 100) return false;
            mc.levelRenderer.destroyBlockProgress(e.getKey(), e.getValue().pos(), -1);
            return true;
        });
    }

    private static void render(WorldRenderContext ctx) {
        if (debris.isEmpty()) return;
        Vec3 cam = ctx.camera().getPosition();
        float partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        Matrix4f m = ctx.matrixStack().last().pose();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf = SkyguardClient.begin();
        for (Debris d : debris)
            SkyguardClient.cube(buf, m, d.old.lerp(d.pos, partial).subtract(cam), d.size, d.rgb, 255);
        SkyguardClient.draw(buf);
        RenderSystem.enableCull();
    }
}
