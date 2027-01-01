package com.example.skyguard;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

import java.util.*;

public class Skyguard implements ModInitializer {
    private static final Set<UUID> HEROES = new HashSet<>();
    private static final Set<UUID> SPEEDY = new HashSet<>();
    private static final Set<UUID> SHARP = new HashSet<>();

    private static final net.minecraft.resources.ResourceLocation STEEL =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("skyguard", "steel");

    private static int focusTicks;

    static boolean isHero(UUID id) { return HEROES.contains(id); }
    private static float normalRate = 20;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(Power.TYPE, Power.CODEC);
        PayloadTypeRegistry.playS2C().register(Sync.TYPE, Sync.CODEC);
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((h, sender, server) ->
                ServerPlayNetworking.send(h.getPlayer(), new Sync(HEROES.contains(h.getPlayer().getUUID()))));
        ServerPlayNetworking.registerGlobalReceiver(Power.TYPE, (p, ctx) -> handle(ctx.player(), p.id()));

        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (focusTicks > 0) server.tickRateManager().setTickRate(normalRate);
            focusTicks = 0;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (focusTicks > 0 && --focusTicks == 0) server.tickRateManager().setTickRate(normalRate);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                if (!HEROES.contains(id)) continue;
                if (!player.getAbilities().mayfly) {
                    player.getAbilities().mayfly = true;
                    player.onUpdateAbilities();
                }
                // near-invulnerable body: fire, drowning, hunger
                effect(player, MobEffects.FIRE_RESISTANCE, 0);
                effect(player, MobEffects.WATER_BREATHING, 0);
                player.clearFire();
                player.getFoodData().setFoodLevel(20);
                if (player.getHealth() < player.getMaxHealth()) player.heal(1);
                var kb = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE);
                if (kb != null) kb.addOrUpdateTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        STEEL, 1.0, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
                effect(player, MobEffects.JUMP, 4);                       // super jump
                if (SPEEDY.contains(id)) effect(player, MobEffects.MOVEMENT_SPEED, 7);
                if (SHARP.contains(id)) {                                 // heightened perception
                    effect(player, MobEffects.NIGHT_VISION, 0);
                    for (Mob m : player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(20)))
                        m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 4, false, false));
                }
            }
        });

        // Only the void and /kill can hurt a hero
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !HEROES.contains(entity.getUUID()) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY));

        // Sneak + empty hand = super punch. A normal punch stays vanilla.
        AttackEntityCallback.EVENT.register((player, world, hand, target, hit) -> {
            if (world.isClientSide() || !HEROES.contains(player.getUUID()) || !player.getMainHandItem().isEmpty()
                    || !player.isShiftKeyDown() || player.isSpectator()
                    || !(target instanceof LivingEntity living)) return InteractionResult.PASS;
            living.hurt(player.damageSources().playerAttack(player), 100);
            Vec3 look = player.getLookAngle();
            living.setDeltaMovement(look.x * 5, 1.2, look.z * 5);
            living.hurtMarked = true;
            for (LivingEntity near : world.getEntitiesOfClass(LivingEntity.class, living.getBoundingBox().inflate(6),
                    e -> e != player && e != living && e.getVehicle() != player)) {
                Vec3 away = near.position().subtract(living.position()).normalize();
                near.hurt(player.damageSources().playerAttack(player), 12);
                near.setDeltaMovement(away.x * 2, 0.8, away.z * 2);
                near.hurtMarked = true;
            }
            sound((ServerPlayer) player, SoundEvents.LIGHTNING_BOLT_IMPACT);
            sound((ServerPlayer) player, SoundEvents.WARDEN_SONIC_BOOM);
            return InteractionResult.SUCCESS;
        });
        Combat.init();      // after the super punch, so it runs second
    }

    private static void effect(ServerPlayer p, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> e, int level) {
        // 220 ticks keeps night vision from flickering
        p.addEffect(new MobEffectInstance(e, 220, level, false, false));
    }

    private static void sound(ServerPlayer p, SoundEvent s) {
        p.level().playSound(null, p.blockPosition(), s, SoundSource.PLAYERS, 1f, 1f);
    }

    private static boolean toggle(Set<UUID> set, ServerPlayer p, String name) {
        boolean on = !set.remove(p.getUUID());
        if (on) set.add(p.getUUID());
        p.displayClientMessage(Component.literal(name + (on ? ": ON" : ": OFF")), true);
        return on;
    }

    private static void handle(ServerPlayer p, int id) {
        if (p.isSpectator()) return;
        if (id == Power.HERO) {
            boolean on = toggle(HEROES, p, "Hero mode");
            ServerPlayNetworking.send(p, new Sync(on));
            if (!on) {
                var kb = p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE);
                if (kb != null) kb.removeModifier(STEEL);
                p.removeEffect(MobEffects.FIRE_RESISTANCE);
                p.removeEffect(MobEffects.WATER_BREATHING);
                p.removeEffect(MobEffects.JUMP);
                p.removeEffect(MobEffects.MOVEMENT_SPEED);
                p.removeEffect(MobEffects.NIGHT_VISION);
                drop(p);
                if (!p.isCreative()) {
                    p.getAbilities().mayfly = false;
                    p.getAbilities().flying = false;
                    p.onUpdateAbilities();
                }
            }
            return;
        }
        if (!HEROES.contains(p.getUUID())) return;
        if (id >= 100) {
            laser(p, Math.min(2, (id - 100) / 10), Math.min(2, (id - 100) % 10));
            return;
        }
        switch (id) {
            case Power.FOCUS -> focus(p);
            case Power.KICK, Power.UPPER, Power.POUND, Power.CATCH, Power.DEFLECT, Power.THROW, Power.FINISH -> Combat.handle(p, id);
            case Power.CARRY -> { if (p.getPassengers().isEmpty()) pickUp(p); else drop(p); }
            case Power.CLAP -> clap(p);
            case Power.SPEED -> { if (!toggle(SPEEDY, p, "Super speed")) p.removeEffect(MobEffects.MOVEMENT_SPEED); }
            case Power.SENSES -> { if (!toggle(SHARP, p, "Heightened perception")) p.removeEffect(MobEffects.NIGHT_VISION); }
            case Power.SLAM -> {
                for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(5),
                        e -> e != p && e.getVehicle() != p)) {
                    e.hurt(p.damageSources().playerAttack(p), 10);
                    e.setDeltaMovement(e.getDeltaMovement().add(0, 0.9, 0));
                    e.hurtMarked = true;
                }
                sound(p, SoundEvents.ANVIL_LAND);
            }
            case Power.BOOM -> {
                sound(p, SoundEvents.WARDEN_SONIC_BOOM);
            }
        }
    }

    private static EntityHitResult aim(ServerPlayer p, Vec3 from, Vec3 to) {
        return ProjectileUtil.getEntityHitResult(p, from, to, p.getBoundingBox().expandTowards(to.subtract(from)).inflate(1),
                e -> e instanceof LivingEntity && e.isAlive() && e.getVehicle() != p, from.distanceToSqr(to));
    }

    private static void laser(ServerPlayer p, int width, int intensity) {
        ServerLevel level = p.serverLevel();
        Vec3 eyes = p.getEyePosition();
        Vec3 end = eyes.add(p.getLookAngle().scale(48));
        BlockHitResult block = level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
        EntityHitResult hit = aim(p, eyes, end);
        if (hit != null) {
            hit.getEntity().igniteForSeconds(2 + intensity * 3);
            hit.getEntity().hurt(p.damageSources().playerAttack(p), 5 << intensity);
        } else if (block.getType() != HitResult.Type.MISS && p.tickCount % (6 - intensity * 2) == 0) {
            int r = width == 2 ? 1 : 0;      // wide beam cuts a 3x3 area
            BlockPos c = block.getBlockPos();
            var side = block.getDirection().getAxis();
            for (BlockPos pos : BlockPos.betweenClosed(
                    c.offset(side == net.minecraft.core.Direction.Axis.X ? 0 : -r, side == net.minecraft.core.Direction.Axis.Y ? 0 : -r,
                            side == net.minecraft.core.Direction.Axis.Z ? 0 : -r),
                    c.offset(side == net.minecraft.core.Direction.Axis.X ? 0 : r, side == net.minecraft.core.Direction.Axis.Y ? 0 : r,
                            side == net.minecraft.core.Direction.Axis.Z ? 0 : r))) {
                BlockState state = level.getBlockState(pos);
                float hardness = state.getDestroySpeed(level, pos);
                if (!state.isAir() && hardness >= 0 && hardness < 50 && p.mayInteract(level, pos) && p.mayBuild())
                    level.destroyBlock(pos, true, p);
            }
        }
    }

    /** True slow motion in single player; slowed mobs on servers. */
    private static void focus(ServerPlayer p) {
        var server = p.server;
        if (server.isSingleplayer()) {
            if (focusTicks == 0) {
                normalRate = server.tickRateManager().tickrate();
                server.tickRateManager().setTickRate(7);
            }
            focusTicks = 5;
        } else {
            for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(20)))
                m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 6, false, false));
        }
    }

    private static void pickUp(ServerPlayer p) {
        Vec3 eyes = p.getEyePosition();
        EntityHitResult hit = aim(p, eyes, eyes.add(p.getLookAngle().scale(5)));
        if (hit == null || !(hit.getEntity() instanceof Mob mob)
                || mob instanceof EnderDragon || mob instanceof WitherBoss) return;
        mob.startRiding(p, true);
        p.connection.send(new ClientboundSetPassengersPacket(p));
    }

    private static void drop(ServerPlayer p) {
        for (Entity e : List.copyOf(p.getPassengers())) e.stopRiding();
        p.connection.send(new ClientboundSetPassengersPacket(p));
    }

    private static void clap(ServerPlayer p) {
        if (p.getCooldowns().isOnCooldown(net.minecraft.world.item.Items.AIR)) return;
        p.getCooldowns().addCooldown(net.minecraft.world.item.Items.AIR, 60);
        for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(8),
                e -> e != p && e.getVehicle() != p)) {
            Vec3 away = e.position().subtract(p.position()).normalize();
            e.hurt(p.damageSources().playerAttack(p), 8);
            e.setDeltaMovement(away.x * 2, 0.6, away.z * 2);
            e.hurtMarked = true;
        }
        sound(p, SoundEvents.LIGHTNING_BOLT_THUNDER);
    }
}
