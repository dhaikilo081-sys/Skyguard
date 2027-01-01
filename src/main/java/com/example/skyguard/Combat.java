package com.example.skyguard;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Server side of the v7 combat moves. */
public final class Combat {
    private static final Map<UUID, int[]> COMBO = new HashMap<>();            // count, last tick
    private static final Map<UUID, Integer> CATCHING = new HashMap<>();
    private static final Map<Mob, Thrown> THROWN = new HashMap<>();
    private static final Map<UUID, Finish> FINISH = new HashMap<>();
    private record Thrown(ServerPlayer by, int start) {}
    private static final class Finish { Mob mob; int t; boolean hadNoAi; }

    static void init() {
        AttackEntityCallback.EVENT.register((player, world, hand, target, hit) -> {
            if (world.isClientSide() || !Skyguard.isHero(player.getUUID()) || !player.getMainHandItem().isEmpty()
                    || player.isSpectator() || !(target instanceof LivingEntity living)) return InteractionResult.PASS;
            ServerPlayer p = (ServerPlayer) player;
            int n = combo(p);
            boolean air = p.getAbilities().flying;
            if (n == 1 && !air) return InteractionResult.PASS;               // first hit stays a normal punch
            strike(p, living, Math.min(25, n * 3) * (air ? 1.5f : 1), p.getLookAngle().scale(n % 4 == 0 ? 2.5 : 0.35)
                    .add(0, air ? 0.15 : 0.25, 0));
            return InteractionResult.SUCCESS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            CATCHING.replaceAll((id, t) -> t - 1);
            CATCHING.values().removeIf(t -> t <= 0);
            for (ServerPlayer p : server.getPlayerList().getPlayers())
                if (CATCHING.containsKey(p.getUUID())) catchNear(p);
            THROWN.entrySet().removeIf(e -> {
                Mob mob = e.getKey();
                int age = mob.tickCount - e.getValue().start();
                if (!mob.isAlive()) return true;
                if (age < 4 || (!mob.onGround() && !mob.horizontalCollision && age < 60)) return false;
                ServerPlayer by = e.getValue().by();
                for (LivingEntity near : mob.level().getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(4),
                        x -> x != by)) {
                    near.invulnerableTime = 0;
                    near.hurt(by.damageSources().playerAttack(by), near == mob ? 20 : 10);
                }
                sound(by, mob, SoundEvents.LIGHTNING_BOLT_IMPACT);
                return true;
            });
            FINISH.entrySet().removeIf(e -> {
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                return finishStep(p, e.getValue());
            });
        });
    }

    private static void sound(ServerPlayer p, Entity at, SoundEvent s) {
        p.level().playSound(null, at.blockPosition(), s, SoundSource.PLAYERS, 1f, 1f);
    }

    private static int combo(ServerPlayer p) {
        int[] c = COMBO.computeIfAbsent(p.getUUID(), k -> new int[2]);
        int gap = p.tickCount - c[1];
        c[0] = gap >= 0 && gap <= 30 ? c[0] + 1 : 1;
        c[1] = p.tickCount;
        if (c[0] > 1) p.displayClientMessage(Component.literal("COMBO x" + c[0]), true);
        return c[0];
    }

    private static void strike(ServerPlayer p, LivingEntity target, float damage, Vec3 push) {
        target.invulnerableTime = 0;
        target.hurt(p.damageSources().playerAttack(p), damage);
        target.setDeltaMovement(push);
        target.hurtMarked = true;
        sound(p, target, SoundEvents.PLAYER_ATTACK_CRIT);
    }

    private static LivingEntity target(Player p, double reach) {
        Vec3 from = p.getEyePosition(), to = from.add(p.getLookAngle().scale(reach));
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p, from, to, p.getBoundingBox().expandTowards(to.subtract(from)).inflate(1),
                e -> e instanceof LivingEntity && e.isAlive() && e.getVehicle() != p, reach * reach);
        return hit == null ? null : (LivingEntity) hit.getEntity();
    }

    /** Weakened or small hostile mobs only, never bosses. */
    public static Mob finishable(Player p) {
        if (!(target(p, 5) instanceof Mob m) || !(m instanceof Enemy)
                || m instanceof EnderDragon || m instanceof WitherBoss || m instanceof Warden) return null;
        return m.getMaxHealth() <= 24 || m.getHealth() <= m.getMaxHealth() * 0.4f ? m : null;
    }

    static void handle(ServerPlayer p, int id) {
        if (FINISH.containsKey(p.getUUID())) return;
        Vec3 look = p.getLookAngle();
        switch (id) {
            case Power.KICK, Power.UPPER -> {
                LivingEntity t = target(p, 5);
                if (t == null) return;
                int n = combo(p);
                boolean air = p.getAbilities().flying;
                if (id == Power.UPPER) strike(p, t, 12 + n * 2, new Vec3(look.x * 0.2, 1.5, look.z * 0.2));
                else strike(p, t, 9 + n * 2, new Vec3(look.x * 2, air ? -1.5 : 0.4, look.z * 2));   // air kick spikes down
            }
            case Power.POUND -> {
                for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(7),
                        e -> e != p && e.getVehicle() != p)) {
                    Vec3 away = e.position().subtract(p.position()).normalize();
                    strike(p, e, 25, new Vec3(away.x * 1.5, 1.1, away.z * 1.5));
                }
                sound(p, p, SoundEvents.LIGHTNING_BOLT_IMPACT);
                sound(p, p, SoundEvents.ANVIL_LAND);
            }
            case Power.CATCH -> CATCHING.put(p.getUUID(), 12);
            case Power.DEFLECT -> {
                for (Projectile shot : incoming(p, 7)) {
                    Vec3 away = shot.position().subtract(p.getEyePosition()).normalize();
                    shot.setOwner(p);
                    shot.setDeltaMovement(away.add(look).normalize().scale(Math.max(1.2, shot.getDeltaMovement().length())));
                    shot.hurtMarked = true;
                    sound(p, shot, SoundEvents.PLAYER_ATTACK_SWEEP);
                }
            }
            case Power.THROW -> {
                if (!(p.getFirstPassenger() instanceof Mob mob)) return;
                mob.stopRiding();
                p.connection.send(new ClientboundSetPassengersPacket(p));
                Vec3 at = p.getEyePosition().add(look.scale(1.5));
                mob.teleportTo(at.x, at.y, at.z);
                mob.setDeltaMovement(look.scale(2.8).add(0, 0.25, 0));
                mob.hurtMarked = true;
                THROWN.put(mob, new Thrown(p, mob.tickCount));
                sound(p, p, SoundEvents.PLAYER_ATTACK_KNOCKBACK);
            }
            case Power.FINISH -> {
                Mob mob = finishable(p);
                if (mob == null) return;
                Finish f = new Finish();
                f.mob = mob;
                f.hadNoAi = mob.isNoAi();
                mob.setNoAi(true);
                FINISH.put(p.getUUID(), f);
            }
        }
    }

    private static boolean finishStep(ServerPlayer p, Finish f) {
        Mob mob = f.mob;
        if (p == null || !mob.isAlive() || p.level() != mob.level()) {
            mob.setNoAi(f.hadNoAi);
            return true;
        }
        f.t++;
        Vec3 look = p.getLookAngle();
        double lift = f.t < 34 ? 0.3 : 0.3 + (f.t - 34) * 0.35;
        mob.teleportTo(p.getX() + look.x * 1.8, p.getY() + lift, p.getZ() + look.z * 1.8);
        if (f.t == 10 || f.t == 18 || f.t == 26 || f.t == 34) {
            sound(p, mob, SoundEvents.PLAYER_ATTACK_CRIT);
            mob.animateHurt(0);
        }
        if (f.t < 46) return false;
        mob.setNoAi(f.hadNoAi);
        mob.invulnerableTime = 0;
        mob.hurt(p.damageSources().playerAttack(p), 1000);
        sound(p, mob, SoundEvents.LIGHTNING_BOLT_IMPACT);
        return true;
    }

    private static List<Projectile> incoming(ServerPlayer p, double range) {
        return p.serverLevel().getEntitiesOfClass(Projectile.class, p.getBoundingBox().inflate(range),
                s -> s.getDeltaMovement().lengthSqr() > 0.04
                        && p.getEyePosition().subtract(s.position()).dot(s.getDeltaMovement()) > 0);
    }

    private static void catchNear(ServerPlayer p) {
        for (Projectile shot : incoming(p, 4)) {
            ItemStack item;
            if (shot instanceof AbstractArrow && !(shot instanceof ThrownTrident)) item = new ItemStack(Items.ARROW);
            else if (shot instanceof Snowball) item = new ItemStack(Items.SNOWBALL);
            else if (shot instanceof Fireball) item = new ItemStack(Items.FIRE_CHARGE);
            else continue;
            shot.discard();
            p.getInventory().add(item);
            p.displayClientMessage(Component.literal("Caught it!"), true);
            sound(p, p, SoundEvents.ARROW_HIT_PLAYER);
        }
    }
}
