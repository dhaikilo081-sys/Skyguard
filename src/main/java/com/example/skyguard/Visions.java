package com.example.skyguard;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.*;

/** Vision, hearing, threat and focus powers added in v6. */
public final class Visions {
    public static boolean micro, infrared, threats, hearing;
    private static final int[] ZOOMS = {1, 3, 8, 20};
    private static final String[] WIDTHS = {"Thin", "Normal", "Wide"};
    private static final String[] POWER = {"Low", "Medium", "High"};
    private static final int[] SECONDS = {2, 5, 10, 0};   // 0 = unlimited
    private static int zoom, width = 1, intensity = 1, duration = 3, firing;
    private static float fov = 1, prevFov = 1;
    private static KeyMapping widthKey, powerKey, timeKey, zoomKey, microKey, heatKey, threatKey, hearKey, focusKey;
    private static final Map<BlockPos, Integer> structures = new HashMap<>();

    private static KeyMapping key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("Skyguard: " + name, code, "Skyguard"));
    }

    static void init() {
        widthKey = key("Beam width", GLFW.GLFW_KEY_J);
        powerKey = key("Beam intensity", GLFW.GLFW_KEY_K);
        timeKey = key("Beam duration", GLFW.GLFW_KEY_M);
        zoomKey = key("Telescopic vision", GLFW.GLFW_KEY_Y);
        microKey = key("Microscopic vision", GLFW.GLFW_KEY_U);
        heatKey = key("Infrared vision", GLFW.GLFW_KEY_I);
        threatKey = key("Threat detection", GLFW.GLFW_KEY_O);
        hearKey = key("Super hearing", GLFW.GLFW_KEY_H);
        focusKey = key("Focus mode (hold)", GLFW.GLFW_KEY_LEFT_ALT);
        HudRenderCallback.EVENT.register((g, delta) -> hud(g));
        WorldRenderEvents.AFTER_TRANSLUCENT.register(Visions::render);
    }

    private static void say(Minecraft mc, String text) {
        mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(text), true);
    }

    static void tick(Minecraft mc) {
        prevFov = fov;
        if (mc.player == null || mc.level == null || !SkyguardClient.heroOn) {
            micro = infrared = threats = hearing = false;
            zoom = firing = 0;
            fov = prevFov = 1;
            structures.clear();
            return;
        }
        while (widthKey.consumeClick()) { width = (width + 1) % 3; say(mc, "Beam width: " + WIDTHS[width]); }
        while (powerKey.consumeClick()) { intensity = (intensity + 1) % 3; say(mc, "Beam intensity: " + POWER[intensity]); }
        while (timeKey.consumeClick()) {
            duration = (duration + 1) % 4;
            say(mc, "Beam duration: " + (SECONDS[duration] == 0 ? "Unlimited" : SECONDS[duration] + " s"));
        }
        while (zoomKey.consumeClick()) { zoom = (zoom + 1) % ZOOMS.length; micro = false; say(mc, "Zoom: " + ZOOMS[zoom] + "x"); }
        while (microKey.consumeClick()) { micro = !micro; zoom = 0; }
        while (heatKey.consumeClick()) infrared = !infrared;
        while (threatKey.consumeClick()) threats = !threats;
        while (hearKey.consumeClick()) hearing = !hearing;
        if (focusKey.isDown()) ClientPlayNetworking.send(new Power(Power.FOCUS));

        float target = micro ? 0.25f : 1f / ZOOMS[zoom];
        fov += (target - fov) * 0.4f;

        // structure clues and containers for x-ray
        if (!SkyguardClient.xrayOn) structures.clear();
        else if (structures.isEmpty() || mc.player.tickCount % 20 == 0) {
            structures.clear();
            BlockPos c = mc.player.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-24, -16, -24), c.offset(24, 16, 24))) {
                BlockState s = mc.level.getBlockState(p);
                if (s.hasBlockEntity()) structures.put(p.immutable(), s.is(Blocks.SPAWNER) ? 0xFF00C0 : 0xFFFFFF);
                else if (structures.size() < 600 && (s.is(BlockTags.STONE_BRICKS) || s.is(BlockTags.RAILS)
                        || s.is(BlockTags.PLANKS) || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.NETHER_BRICKS)))
                    structures.put(p.immutable(), 0x8060FF);
            }
        }
    }

    static boolean mayFire(boolean held) {
        if (!held) { firing = 0; return false; }
        firing++;
        return SECONDS[duration] == 0 || firing <= SECONDS[duration] * 20;
    }

    static int laserId() { return 100 + width * 10 + intensity; }
    static double beamScale() { return new double[]{0.5, 1, 2.5}[width]; }
    static double beamGlow() { return new double[]{0.6, 1, 1.25}[intensity]; }

    public static float fov(float partial) { return Mth.lerp(partial, prevFov, fov); }

    private static boolean incoming(Entity e, Entity player) {
        if (!(e instanceof Projectile) || e.getDeltaMovement().lengthSqr() < 0.04) return false;
        Vec3 to = player.getEyePosition().subtract(e.position()).normalize();
        return to.dot(e.getDeltaMovement().normalize()) > 0.8;
    }

    /** Outline colour for an entity, or -1 for no outline. */
    public static int glowColor(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || e == mc.player || e.distanceToSqr(mc.player) > 64 * 64) return -1;
        if (threats && incoming(e, mc.player)) return 0xFFFF00;
        if (threats && e instanceof Enemy) return 0xFF8000;
        if (SkyguardClient.xrayOn) return e instanceof Mob ? 0xFF2020 : 0x40E0FF;
        return -1;
    }

    private static void render(WorldRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || (!infrared && structures.isEmpty())) return;
        Vec3 cam = ctx.camera().getPosition();
        float partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        Matrix4f m = ctx.matrixStack().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        BufferBuilder buf = SkyguardClient.begin();

        structures.forEach((p, rgb) -> {            // wireframe blocks
            Vec3 o = Vec3.atLowerCornerOf(p).subtract(cam);
            for (int axis = 0; axis < 3; axis++)
                for (int i = 0; i < 4; i++) {
                    double u = i & 1, v = i >> 1;
                    Vec3 a = axis == 0 ? o.add(0, u, v) : axis == 1 ? o.add(u, 0, v) : o.add(u, v, 0);
                    Vec3 b = a.add(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0);
                    SkyguardClient.beam(buf, m, a, b, 0.015, 0.015, rgb, rgb == 0x8060FF ? 60 : 180);
                }
        });

        if (infrared)
            for (LivingEntity e : mc.level.getEntitiesOfClass(LivingEntity.class, mc.player.getBoundingBox().inflate(48),
                    x -> x != mc.player)) {
                // burning and fire-proof bodies read hottest, the undead coldest
                boolean hot = e.isOnFire() || e.fireImmune(), cold = e.isInvertedHealAndHarm();
                int outer = hot ? 0xFF6000 : cold ? 0x2040FF : 0xFF2000;
                int core = hot ? 0xFFFFC0 : cold ? 0x20C0A0 : 0xFFD000;
                Vec3 base = e.getPosition(partial).subtract(cam);
                for (int i = 1; i <= 4; i++) {
                    Vec3 at = base.add(0, e.getBbHeight() * i / 5.0, 0);
                    SkyguardClient.glow(buf, m, at, e.getBbWidth() * 0.9, outer, 110);
                    SkyguardClient.glow(buf, m, at, e.getBbWidth() * 0.35, core, 160);
                }
            }

        SkyguardClient.draw(buf);
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static String arrow(Minecraft mc, Entity e) {
        double yaw = Math.toDegrees(Math.atan2(-(e.getX() - mc.player.getX()), e.getZ() - mc.player.getZ()));
        int i = Math.floorMod(Math.round(Mth.wrapDegrees((float) yaw - mc.player.getYRot()) / 45f), 8);
        return new String[]{"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"}[i];
    }

    private static void hud(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !SkyguardClient.heroOn) return;
        int w = g.guiWidth(), h = g.guiHeight(), cx = w / 2, cy = h / 2;
        if (infrared) g.fill(0, 0, w, h, 0x77100040);
        if (mc.options.hideGui) return;

        String[] lines = {"[J] Width: " + WIDTHS[width], "[K] Intensity: " + POWER[intensity],
                "[M] Duration: " + (SECONDS[duration] == 0 ? "∞" : SECONDS[duration] + "s"),
                "[Y] Zoom: " + ZOOMS[zoom] + "x", "[U] Microscope", "[I] Infrared", "[O] Threats", "[H] Hearing", "[Alt] Focus"};
        boolean[] on = {false, false, false, zoom > 0, micro, infrared, threats, hearing, focusKey.isDown()};
        for (int i = 0; i < lines.length; i++)
            g.drawString(mc.font, lines[i], w - 4 - mc.font.width(lines[i]), 4 + i * 10, on[i] ? 0xFF40FFD0 : 0xFFDDDDDD);
        if (SECONDS[duration] > 0 && firing > 0) {          // heat gauge
            int left = Math.max(0, 60 - 60 * firing / (SECONDS[duration] * 20));
            g.fill(cx - 30, cy + 14, cx + 30, cy + 17, 0x80000000);
            g.fill(cx - 30, cy + 14, cx - 30 + left, cy + 17, 0xFFFF4020);
        }

        if (hearing) {
            List<Mob> mobs = new ArrayList<>(mc.level.getEntitiesOfClass(Mob.class, mc.player.getBoundingBox().inflate(48)));
            mobs.sort(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)));
            for (int i = 0; i < Math.min(6, mobs.size()); i++) {
                Mob e = mobs.get(i);
                String level = e.getY() > mc.player.getY() + 3 ? " above" : e.getY() < mc.player.getY() - 3 ? " below" : "";
                g.drawString(mc.font, arrow(mc, e) + " " + e.getName().getString() + " " + (int) e.distanceTo(mc.player)
                        + "m" + level, cx + 60, cy - 30 + i * 11, e instanceof Enemy ? 0xFFFF8060 : 0xFF90FF90);
            }
        }

        if (threats) {
            int hostile = 0;
            Entity shot = null;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.distanceToSqr(mc.player) > 32 * 32) continue;
                if (e instanceof Enemy) hostile++;
                if (incoming(e, mc.player)) shot = e;
            }
            g.drawCenteredString(mc.font, "Hostiles nearby: " + hostile, cx, 8, 0xFFFF9030);
            if (shot != null) g.drawCenteredString(mc.font, "! INCOMING " + arrow(mc, shot) + " !", cx, cy - 40, 0xFFFFFF00);
        }

        if (micro && mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS) {
            List<String> info = new ArrayList<>();
            ItemStack icon = ItemStack.EMPTY;
            if (mc.hitResult instanceof BlockHitResult hit) {
                BlockPos p = hit.getBlockPos();
                BlockState s = mc.level.getBlockState(p);
                icon = new ItemStack(s.getBlock());
                info.add(s.getBlock().getName().getString());
                info.add(BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString());
                info.add("Hardness: " + s.getDestroySpeed(mc.level, p));
                info.add("Blast resistance: " + s.getBlock().getExplosionResistance());
                info.add("Light above: " + mc.level.getMaxLocalRawBrightness(p.above()));
                s.getValues().forEach((prop, value) -> info.add(prop.getName() + ": " + value));
            } else if (mc.hitResult instanceof EntityHitResult hit) {
                Entity e = hit.getEntity();
                info.add(e.getName().getString());
                if (e instanceof LivingEntity l) {
                    info.add("Health: " + (int) l.getHealth() + " / " + (int) l.getMaxHealth());
                    info.add("Armor: " + l.getArmorValue());
                }
                info.add("Size: " + e.getBbWidth() + " x " + e.getBbHeight());
            }
            g.renderOutline(cx - 40, cy - 40, 80, 80, 0xFF40FFD0);
            g.fill(6, h / 2 - 10, 170, h / 2 + 46 + info.size() * 10, 0xB0001820);
            if (!icon.isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(12, h / 2f - 6, 0);
                g.pose().scale(2.5f, 2.5f, 1);
                g.renderItem(icon, 0, 0);
                g.pose().popPose();
            }
            for (int i = 0; i < info.size(); i++)
                g.drawString(mc.font, info.get(i), 12, h / 2 + 40 + i * 10, 0xFFCFFFF5);
        }
    }
}
