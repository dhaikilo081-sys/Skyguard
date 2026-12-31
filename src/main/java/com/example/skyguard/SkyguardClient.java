package com.example.skyguard;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.world.InteractionResult;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.sounds.SoundEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalBlockTags;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.BlockTags;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import com.mojang.blaze3d.platform.GlStateManager;
import org.joml.Matrix4f;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.*;

public class SkyguardClient implements ClientModInitializer {
    private KeyMapping hero, boom, laser, carry, clap, speed, senses, xray, hearing;
    public static boolean heroOn, xrayOn, booming;
    public static int clapTicks;
    public static float lean, prevLean;          // body tilt in degrees
    private boolean lasering;
    public static float shake;
    private final List<Burst> bursts = new ArrayList<>();
    private record Burst(Vec3 pos, int born, float size) {}
    private double fallSpeed;
    private int age;
    private final Map<BlockPos, Integer> ores = new HashMap<>();
    private final List<Ring> rings = new ArrayList<>();
    private final Deque<Vec3> trail = new ArrayDeque<>();

    private record Ring(Vec3 pos, Vec3 normal, int born, float radius, int rgb) {}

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
        ClientPlayNetworking.registerGlobalReceiver(Sync.TYPE, (sync, ctx) -> heroOn = sync.on());
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof PlayerRenderer player) helper.register(new SuitLayer(player));
        });
        AttackEntityCallback.EVENT.register((player, world, hand, target, hit) -> {
            if (world.isClientSide() && heroOn && player.isShiftKeyDown() && player.getMainHandItem().isEmpty()
                    && target instanceof LivingEntity) {
                Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
                Vec3 look = player.getLookAngle();
                bursts.add(new Burst(at, age, 3.5f));
                for (int i = 0; i < 3; i++)
                    rings.add(new Ring(at.add(look.scale(i * 1.5)), look, age + i * 2, 7f - i * 1.5f, i == 1 ? 0xFFD27F : 0xDDF4FF));
                rings.add(new Ring(target.position().add(0, 0.15, 0), new Vec3(0, 1, 0), age, 9f, 0x9FD8FF));
                shake = 1f;
            }
            return InteractionResult.PASS;
        });
        HudRenderCallback.EVENT.register((g, delta) -> {
            if (shake > 0.6f) g.fill(0, 0, g.guiWidth(), g.guiHeight(), ((int) ((shake - 0.6f) * 250) << 24) | 0xFFFFFF);
            Minecraft mc = Minecraft.getInstance();
            if (heroOn && !mc.options.hideGui) {                        // power list
                KeyMapping[] keys = {boom, laser, carry, clap, speed, senses, xray, hearing};
                String[] names = {"Sonic flight", "Laser eyes", "Carry", "Thunder clap", "Super speed", "Perception", "X-ray", "Hearing"};
                boolean[] active = {booming, lasering, !mc.player.getPassengers().isEmpty(), clapTicks > 0, false, false, xrayOn, false};
                g.drawString(mc.font, "SKYGUARD", 4, 4, 0xFFF0BE32);
                for (int i = 0; i < keys.length; i++)
                    g.drawString(mc.font, "[" + keys[i].getTranslatedKeyMessage().getString() + "] " + names[i],
                            4, 16 + i * 10, active[i] ? 0xFF40FFD0 : 0xFFDDDDDD);
            }
            int w = g.guiWidth(), h = g.guiHeight();
            if (xrayOn) g.fill(0, 0, w, h, 0x55001A44);                 // blue x-ray tint
            if (booming) {                                               // speed lines
                Random r = new Random(age);
                for (int i = 0; i < 24; i++) {
                    int y = r.nextInt(h), len = 20 + r.nextInt(w / 5);
                    g.fill(0, y, len, y + 1, 0x66FFFFFF);
                    g.fill(w - len, h - y, w, h - y + 1, 0x66FFFFFF);
                }
            }
        });
    }

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            ores.clear(); rings.clear(); trail.clear(); bursts.clear(); shake = 0;
            xrayOn = heroOn = booming = lasering = false;
            return;
        }
        age++;
        shake *= 0.75f;
        if (shake < 0.02f) shake = 0;
        bursts.removeIf(b -> age - b.born() > 10);
        while (hero.consumeClick()) send(Power.HERO);
        while (carry.consumeClick()) send(Power.CARRY);
        while (clap.consumeClick()) if (heroOn && clapTicks == 0) clapTicks = 12;
        if (clapTicks > 0) {
            if (clapTicks == 6) {                       // the moment the hands meet
                send(Power.CLAP);
                bursts.add(new Burst(mc.player.getEyePosition().add(mc.player.getLookAngle().scale(1.6)), age, 1.5f));
                shake = 0.6f;
                Vec3 at = mc.player.position().add(0, 1.1, 0);
                rings.add(new Ring(at, new Vec3(0, 1, 0), age, 10f, 0xBFE8FF));
                rings.add(new Ring(at, mc.player.getLookAngle(), age, 5f, 0xFFFFFF));
            }
            clapTicks--;
        }
        while (speed.consumeClick()) send(Power.SPEED);
        while (senses.consumeClick()) send(Power.SENSES);
        lasering = heroOn && laser.isDown();
        if (lasering) send(Power.LASER);

        boolean boost = heroOn && boom.isDown() && mc.player.getAbilities().flying;
        if (boost) {
            mc.player.setDeltaMovement(mc.player.getLookAngle().scale(3));
            if (!booming) {
                send(Power.BOOM);
                for (int i = 0; i < 3; i++) rings.add(new Ring(mc.player.position().add(0, 1, 0).add(mc.player.getLookAngle().scale(2 + i * 2)),
                        mc.player.getLookAngle(), age + i * 2, 6f - i, 0xFFFFFF));
            } else if (age % 5 == 0) {
                rings.add(new Ring(mc.player.position().add(0, 1, 0), mc.player.getLookAngle(), age, 3f, 0x9FD8FF));
            }
        }
        booming = boost;
        if (booming) trail.addFirst(mc.player.position().add(0, 0.9, 0));
        else trail.pollLast();
        while (trail.size() > 14) trail.pollLast();
        rings.removeIf(r -> age - r.born() > 12);

        // landing slam: fast descent followed by touching the ground
        if (heroOn && mc.player.onGround() && fallSpeed < -0.9) {
            send(Power.SLAM);
            bursts.add(new Burst(mc.player.position().add(0, 0.5, 0), age, 4f));
            shake = 0.9f;
            Vec3 ground = mc.player.position().add(0, 0.15, 0);
            rings.add(new Ring(ground, new Vec3(0, 1, 0), age, 8f, 0xFFD27F));
            rings.add(new Ring(ground, new Vec3(0, 1, 0), age + 3, 5f, 0xFFFFFF));
        }
        fallSpeed = mc.player.getDeltaMovement().y;

        if (booming && age % 30 == 0) mc.player.playSound(SoundEvents.ELYTRA_FLYING, 0.8f, 1.4f);
        if (lasering && age % 8 == 0) mc.player.playSound(SoundEvents.BEACON_AMBIENT, 1f, 2f);

        prevLean = lean;
        float target = 0;
        if (heroOn && mc.player.getAbilities().flying) {
            double speedNow = mc.player.getDeltaMovement().horizontalDistance();
            if (booming) target = Math.max(0, 90 + mc.player.getXRot());
            else if (speedNow > 0.15) target = (float) Math.min(75, speedNow * 140);
        }
        lean += (target - lean) * 0.3f;

        while (xray.consumeClick()) { xrayOn = !xrayOn; ores.clear(); }
        if (xrayOn && (ores.isEmpty() || mc.player.tickCount % 20 == 0)) {
            ores.clear();
            BlockPos c = mc.player.blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(c.offset(-16, -16, -16), c.offset(16, 16, 16)))
                if (mc.level.getBlockState(pos).is(ConventionalBlockTags.ORES))
                    ores.put(pos.immutable(), color(mc.level.getBlockState(pos)));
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

    private static int color(BlockState s) {
        if (s.is(BlockTags.DIAMOND_ORES)) return 0x30F0FF;
        if (s.is(BlockTags.EMERALD_ORES)) return 0x20FF60;
        if (s.is(BlockTags.GOLD_ORES)) return 0xFFD800;
        if (s.is(BlockTags.IRON_ORES)) return 0xFFB088;
        if (s.is(BlockTags.COPPER_ORES)) return 0xFF7A20;
        if (s.is(BlockTags.REDSTONE_ORES)) return 0xFF2020;
        if (s.is(BlockTags.LAPIS_ORES)) return 0x2050FF;
        if (s.is(BlockTags.COAL_ORES)) return 0x707070;
        return 0xD050FF;
    }

    private void render(WorldRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Vec3 cam = ctx.camera().getPosition();
        float partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        Matrix4f m = ctx.matrixStack().last().pose();

        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        if (xrayOn && !ores.isEmpty()) {             // glowing ore blocks, seen through walls
            RenderSystem.disableDepthTest();
            RenderSystem.defaultBlendFunc();
            BufferBuilder buf = begin();
            ores.forEach((p, rgb) -> {
                Vec3 lo = Vec3.atLowerCornerOf(p).subtract(cam);
                cube(buf, m, lo.add(0.08, 0.08, 0.08), 0.84, rgb, 90);
                cube(buf, m, lo.add(0.3, 0.3, 0.3), 0.4, rgb, 220);
            });
            draw(buf);
        }

        RenderSystem.enableDepthTest();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);  // additive glow
        BufferBuilder buf = begin();

        if (lasering) {
            Vec3 eyes = mc.player.getEyePosition(partial), look = mc.player.getViewVector(partial);
            Vec3 end = eyes.add(look.scale(48));
            BlockHitResult block = mc.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
            if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
            EntityHitResult hit = ProjectileUtil.getEntityHitResult(mc.player, eyes, end,
                    mc.player.getBoundingBox().expandTowards(end.subtract(eyes)).inflate(1),
                    e -> e instanceof LivingEntity && e.isAlive() && e.getVehicle() != mc.player, eyes.distanceToSqr(end));
            if (hit != null) end = hit.getLocation();
            Vec3 right = look.cross(new Vec3(0, 1, 0)).normalize();
            Vec3 up = right.cross(look).normalize();
            float pulse = 1f + 0.2f * (float) Math.sin((age + partial) * 2.5);
            for (int side = -1; side <= 1; side += 2) {
                Vec3 from = eyes.add(look.scale(0.35)).add(right.scale(0.11 * side)).subtract(up.scale(0.04)).subtract(cam);
                Vec3 to = end.subtract(cam);
                beam(buf, m, from, to, 0.012 * pulse, 0.09 * pulse, 0xFF0000, 90);
                beam(buf, m, from, to, 0.006, 0.04, 0xFF2010, 200);
                beam(buf, m, from, to, 0.003, 0.012, 0xFFD0C0, 255);
            }
            Vec3 spot = end.subtract(cam).subtract(look.scale(0.05));
            glow(buf, m, spot, 0.45 * pulse, 0xFF4010, 170);
            glow(buf, m, spot, 0.15, 0xFFE0C0, 255);
        }

        for (Burst burst : bursts) {                  // flash, energy streaks and lightning
            float t = (age - burst.born() + partial) / 10f;
            if (t < 0 || t > 1) continue;
            Vec3 c = burst.pos().subtract(cam);
            double size = burst.size();
            int fade = (int) (255 * (1 - t));
            glow(buf, m, c, size * (0.4 + t), 0x70C8FF, fade * 2 / 3);
            glow(buf, m, c, size * 0.35 * (1 - t), 0xFFFFFF, fade);
            Random random = new Random(burst.born() * 31L);
            for (int k = 0; k < 28; k++) {
                Vec3 d = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
                double far = size * (0.5 + 1.5 * Math.sqrt(t)) * (0.6 + random.nextDouble() * 0.6);
                beam(buf, m, c.add(d.scale(far * t)), c.add(d.scale(far)), 0.01, 0.06 * (1 - t),
                        k % 3 == 0 ? 0xFFD27F : 0xCFEFFF, fade);
            }
            for (int k = 0; k < 6; k++) {             // jagged arcs
                Vec3 d = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
                Vec3 from = c;
                for (int j = 1; j <= 5; j++) {
                    Vec3 to = c.add(d.scale(size * j / 5.0)).add((random.nextDouble() - 0.5) * 0.5,
                            (random.nextDouble() - 0.5) * 0.5, (random.nextDouble() - 0.5) * 0.5);
                    beam(buf, m, from, to, 0.03, 0.03, 0x80D0FF, fade);
                    from = to;
                }
            }
        }

        for (Ring r : rings) {                        // expanding shockwaves
            float t = (age - r.born() + partial) / 12f;
            if (t < 0 || t > 1) continue;
            Vec3 n = r.normal().normalize();
            Vec3 a = n.cross(Math.abs(n.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
            Vec3 b = n.cross(a).normalize();
            double out = r.radius() * Math.sqrt(t), in = out * 0.75;
            int alpha = (int) (180 * (1 - t));
            Vec3 c = r.pos().subtract(cam);
            for (int i = 0; i < 48; i++) {
                double q = i * Math.PI / 24, w = (i + 1) * Math.PI / 24;
                Vec3 d1 = a.scale(Math.cos(q)).add(b.scale(Math.sin(q)));
                Vec3 d2 = a.scale(Math.cos(w)).add(b.scale(Math.sin(w)));
                vert(buf, m, c.add(d1.scale(in)), r.rgb(), 0);
                vert(buf, m, c.add(d1.scale(out)), r.rgb(), alpha);
                vert(buf, m, c.add(d2.scale(out)), r.rgb(), alpha);
                vert(buf, m, c.add(d2.scale(in)), r.rgb(), 0);
            }
        }

        Vec3 last = null;                             // sonic flight trail
        int i = 0;
        for (Vec3 point : trail) {
            if (last != null) beam(buf, m, last.subtract(cam), point.subtract(cam), 0.25, 0.25, 0x80C8FF, 80 - i * 5);
            last = point;
            i++;
        }
        draw(buf);

        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static BufferBuilder begin() {
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
    }

    private static void draw(BufferBuilder buf) {
        MeshData mesh = buf.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    private static void vert(BufferBuilder buf, Matrix4f m, Vec3 v, int rgb, int alpha) {
        buf.addVertex(m, (float) v.x, (float) v.y, (float) v.z)
                .setColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, Math.max(0, alpha));
    }

    private static void beam(BufferBuilder buf, Matrix4f m, Vec3 from, Vec3 to, double w1, double w2, int rgb, int alpha) {
        Vec3 dir = to.subtract(from);
        Vec3 s1 = dir.cross(from).normalize().scale(w1);
        Vec3 s2 = dir.cross(to).normalize().scale(w2);
        vert(buf, m, from.add(s1), rgb, alpha);
        vert(buf, m, from.subtract(s1), rgb, alpha);
        vert(buf, m, to.subtract(s2), rgb, alpha);
        vert(buf, m, to.add(s2), rgb, alpha);
    }

    /** A soft camera-facing disc of light. */
    private static void glow(BufferBuilder buf, Matrix4f m, Vec3 c, double radius, int rgb, int alpha) {
        Vec3 n = c.normalize();
        Vec3 a = n.cross(Math.abs(n.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
        Vec3 b = n.cross(a).normalize();
        for (int i = 0; i < 24; i++) {
            double q = i * Math.PI / 12, w = (i + 1) * Math.PI / 12;
            vert(buf, m, c, rgb, alpha);
            vert(buf, m, c, rgb, alpha);
            vert(buf, m, c.add(a.scale(Math.cos(w) * radius)).add(b.scale(Math.sin(w) * radius)), rgb, 0);
            vert(buf, m, c.add(a.scale(Math.cos(q) * radius)).add(b.scale(Math.sin(q) * radius)), rgb, 0);
        }
    }

    private static void cube(BufferBuilder buf, Matrix4f m, Vec3 o, double s, int rgb, int alpha) {
        int[][] faces = {{0,1,3,2},{4,6,7,5},{0,4,5,1},{2,3,7,6},{0,2,6,4},{1,5,7,3}};
        for (int[] face : faces)
            for (int c : face)
                vert(buf, m, o.add((c & 4) == 0 ? 0 : s, (c & 2) == 0 ? 0 : s, (c & 1) == 0 ? 0 : s), rgb, alpha);
    }
}
