package com.example.skyguard;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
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
import org.joml.Vector3f;

import java.util.*;

public class Skyguard implements ModInitializer {
    private static final Set<UUID> HEROES = new HashSet<>();
    private static final Set<UUID> SPEEDY = new HashSet<>();
    private static final Set<UUID> SHARP = new HashSet<>();

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(Power.TYPE, Power.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Power.TYPE, (p, ctx) -> handle(ctx.player(), p.id()));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                if (!HEROES.contains(id)) continue;
                if (!player.getAbilities().mayfly) {
                    player.getAbilities().mayfly = true;
                    player.onUpdateAbilities();
                }
                effect(player, MobEffects.JUMP, 4);                       // super jump
                if (SPEEDY.contains(id)) effect(player, MobEffects.MOVEMENT_SPEED, 7);
                if (SHARP.contains(id)) {                                 // heightened perception
                    effect(player, MobEffects.NIGHT_VISION, 0);
                    for (Mob m : player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(20)))
                        m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 4, false, false));
                }
            }
        });

        // Heroes take no fall damage
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(HEROES.contains(entity.getUUID()) && source.is(DamageTypeTags.IS_FALL)));

        // Super punch: empty hand only
        AttackEntityCallback.EVENT.register((player, world, hand, target, hit) -> {
            if (world.isClientSide() || !HEROES.contains(player.getUUID()) || !player.getMainHandItem().isEmpty()
                    || player.isSpectator() || !(target instanceof LivingEntity living)) return InteractionResult.PASS;
            living.hurt(player.damageSources().playerAttack(player), 20);
            Vec3 look = player.getLookAngle();
            living.setDeltaMovement(look.x * 3, 0.8, look.z * 3);
            living.hurtMarked = true;
            sound((ServerPlayer) player, SoundEvents.ANVIL_LAND);
            return InteractionResult.SUCCESS;
        });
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
            if (!toggle(HEROES, p, "Hero mode")) {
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
        switch (id) {
            case Power.LASER -> laser(p);
            case Power.CARRY -> { if (p.getPassengers().isEmpty()) pickUp(p); else drop(p); }
            case Power.CLAP -> clap(p);
            case Power.SPEED -> { if (!toggle(SPEEDY, p, "Super speed")) p.removeEffect(MobEffects.MOVEMENT_SPEED); }
            case Power.SENSES -> { if (!toggle(SHARP, p, "Heightened perception")) p.removeEffect(MobEffects.NIGHT_VISION); }
            case Power.BOOM -> {
                sound(p, SoundEvents.WARDEN_SONIC_BOOM);
                p.serverLevel().sendParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
            }
        }
    }

    private static EntityHitResult aim(ServerPlayer p, Vec3 from, Vec3 to) {
        return ProjectileUtil.getEntityHitResult(p, from, to, p.getBoundingBox().expandTowards(to.subtract(from)).inflate(1),
                e -> e instanceof LivingEntity && e.isAlive() && e.getVehicle() != p, from.distanceToSqr(to));
    }

    private static void laser(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eyes = p.getEyePosition();
        Vec3 end = eyes.add(p.getLookAngle().scale(48));
        BlockHitResult block = level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
        EntityHitResult hit = aim(p, eyes, end);
        if (hit != null) {
            end = hit.getLocation();
            hit.getEntity().igniteForSeconds(4);
            hit.getEntity().hurt(p.damageSources().playerAttack(p), 5);
        } else if (block.getType() != HitResult.Type.MISS && p.tickCount % 4 == 0) {
            BlockState state = level.getBlockState(block.getBlockPos());
            float hardness = state.getDestroySpeed(level, block.getBlockPos());
            if (hardness >= 0 && hardness < 50 && p.mayInteract(level, block.getBlockPos()) && p.mayBuild())
                level.destroyBlock(block.getBlockPos(), true, p);
        }
        DustParticleOptions red = new DustParticleOptions(new Vector3f(1f, 0f, 0f), 0.6f);
        Vec3 dir = end.subtract(eyes);
        for (double d = 1; d < dir.length(); d += 0.4) {
            Vec3 at = eyes.add(dir.normalize().scale(d));
            level.sendParticles(red, at.x, at.y - 0.1, at.z, 1, 0, 0, 0, 0);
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
        p.serverLevel().sendParticles(ParticleTypes.EXPLOSION, p.getX(), p.getY() + 1, p.getZ(), 20, 3, 0.5, 3, 0);
    }
}
