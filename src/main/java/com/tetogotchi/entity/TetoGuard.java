package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.network.JudgementCutPayload;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Ownable;
import net.minecraft.entity.Tameable;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.Angerable;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MagmaCubeEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.PiglinEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.mob.SpiderEntity;
import net.minecraft.entity.mob.WardenEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Server authority for emergency defence and personal victories. */
public final class TetoGuard {
    private static final double RANGE = TetoEntity.THREAT_RADIUS;
    private static final double CUT_RADIUS = 50;
    private static final int CUT_TICKS = 32, WINDUP = 6, COOLDOWN = 1200;
    private static final int SERIES = 3, WINDOW = 200, JOKE_DELAY = 600;
    private final TetoEntity teto;
    // A repeated notification for the same corpse must never give a second reward.
    private final Set<LivingEntity> credited = Collections.newSetFromMap(new WeakHashMap<>());
    private int cooldown, windup, streak, remaining, jokeDelay;
    private boolean cutting;

    TetoGuard(TetoEntity teto) { this.teto = teto; }

    public static void afterDeath(LivingEntity victim, DamageSource source, TetoEntity pet) {
        if (!(victim.getEntityWorld() instanceof ServerWorld) || !victim.isDead() || !monster(victim)) return;
        var attacker = source.getAttacker();
        if (pet.getEntityWorld() != victim.getEntityWorld() || pet.isTeammate(victim)) return;
        if (attacker == pet) {
            if (pet.guard.credited.add(victim)) pet.guard.victory();
        } else if (attacker instanceof ServerPlayerEntity player && pet.isOwner(player) && pet.guard.credited.add(victim)) {
            pet.onOwnerDefeatedHostile(victim);
        }
    }

    private void victory() {
        teto.addProgressionStat(StatType.DEFEAT_HOSTILES, 1);
        if (teto.progression.addSkillXp(SkillBranch.COMBAT, 8)) teto.applySkillAttributes();
        if (jokeDelay == 0) {
            streak = Math.min(SERIES, streak + 1);
            remaining = WINDOW;
            if (streak == SERIES) teto.combatChatCooldown = Math.max(teto.combatChatCooldown, 60);
        }
        if (!cutting) teto.refreshProgressTree();
    }

    private static boolean monster(LivingEntity entity) {
        return entity instanceof Monster && !(entity instanceof PlayerEntity) && !(entity instanceof Tameable)
                && !(entity instanceof Ownable owned && !(owned.getOwner() instanceof Monster));
    }

    /** Also used at melee contact: neutral mobs must actually be fighting this pair. */
    public static boolean hostile(TetoEntity pet, LivingEntity entity) {
        if (!(entity instanceof MobEntity mob) || !monster(mob) || !mob.isAlive() || mob.isSpectator()
                || !mob.isAttackable() || mob.isInvulnerable() || mob.getEntityWorld() != pet.getEntityWorld()
                || pet.isTeammate(mob)) return false;
        var owner = pet.getOwner();
        if (owner != null && owner.isTeammate(mob)) return false;
        if (mob instanceof SlimeEntity slime && slime.isSmall() && !(mob instanceof MagmaCubeEntity)) return false;
        if (mob instanceof Angerable || mob instanceof PiglinEntity || mob instanceof WardenEntity
                || mob instanceof SpiderEntity && mob.getBrightnessAtEyes() >= 0.5F) {
            return mob.getTarget() == pet || owner != null && mob.getTarget() == owner;
        }
        return true;
    }

    private List<MobEntity> threats(ServerPlayerEntity owner) {
        return owner.getEntityWorld().getEntitiesByClass(MobEntity.class, owner.getBoundingBox().expand(RANGE),
                mob -> mob.squaredDistanceTo(owner) <= RANGE * RANGE && hostile(teto, mob)
                        && (mob.getTarget() == owner || mob.getTarget() == teto
                        || mob.getTarget() == null && mob.canSee(owner)
                        || mob instanceof CreeperEntity c && (c.isIgnited() || c.getFuseSpeed() > 0)));
    }

    private boolean nearby(ServerPlayerEntity owner) {
        return owner != null && owner.isAlive() && !owner.isSpectator() && !owner.isSleeping() && !owner.hasVehicle()
                && teto.isAlive() && teto.isOwner(owner) && owner.getEntityWorld() == teto.getEntityWorld()
                && teto.squaredDistanceTo(owner) <= RANGE * RANGE;
    }

    private boolean available() {
        return teto.mode() != TetoMode.STAY && !teto.isOffended() && !teto.isSleeping() && !teto.isResting()
                && !teto.isBedLocked() && !teto.isHeadingToBed() && !teto.hasPassengers() && !teto.hasVehicle()
                && !teto.isBoosting() && !teto.isFlightMode() && !teto.isCalled() && !teto.isEscapingFluid()
                && !TetoFluidEscapeGoal.needsRescue(teto) && !teto.isOnFire() && teto.getFireTicks() <= 0
                && !teto.life.dating() && !teto.isWeddingPending() && !teto.buildingPen() && !teto.diary.waiting();
    }

    private boolean emergency(ServerPlayerEntity owner, List<MobEntity> near) {
        return teto.progression.hasJudgementCut() && !owner.isCreative() && owner.getHealth() <= 2 && near.size() >= 4;
    }

    boolean help(ServerPlayerEntity owner) {
        if (!nearby(owner)) return false;
        if (busy() && teto.visualAction() == TetoAction.CUT) return true;
        var near = threats(owner);
        if (near.isEmpty()) return false; // TetoAttention falls back to the day-off conversation.
        if (teto.visualAction() == TetoAction.GUARDIAN) cancel();
        if (!available() || teto.isBusyWithAction()) return true;
        if (cooldown == 0 && emergency(owner, near)) {
            windup = WINDUP;
            teto.setTarget(null);
            teto.getNavigation().stop();
            teto.getLookControl().lookAt(owner, 60, 35);
            teto.setVisualAction(TetoAction.CUT, CUT_TICKS);
        } else defend(owner, near);
        return true;
    }

    private void defend(ServerPlayerEntity owner, List<MobEntity> near) {
        if (near.isEmpty() || teto.isFrightened() || teto.isRegrouping()) return;
        // Keep the vanilla retreat from creepers. Never request melee against one.
        var target = near.stream().filter(mob -> !(mob instanceof CreeperEntity))
                .min(Comparator.comparingDouble(owner::squaredDistanceTo)).orElse(null);
        if (target != null && target != teto.getTarget()) teto.setTarget(target);
        if (teto.combatChatCooldown <= 0) {
            teto.combatChatCooldown = 100;
            teto.sayChat(target == null ? "guard_creeper" : "guard_cover");
        }
    }

    boolean busy() {
        return teto.actionTicks() > 0 && (teto.visualAction() == TetoAction.CUT || teto.visualAction() == TetoAction.GUARDIAN);
    }

    void cancel() {
        windup = 0;
        if (busy()) teto.clearVisualAction();
    }

    void tick(ServerPlayerEntity owner) {
        if (cooldown > 0) cooldown--;
        if (jokeDelay > 0) jokeDelay--;
        if (remaining > 0 && --remaining == 0) streak = 0;
        if (!busy() && streak < SERIES) { windup = 0; return; }
        if (!nearby(owner) || !available()) { cancel(); return; }
        if (busy() && teto.visualAction() == TetoAction.CUT) {
            if (windup > 0) {
                teto.setTarget(null);
                teto.getNavigation().stop();
                if (--windup == 0) {
                    var near = threats(owner);
                    if (cooldown != 0 || !emergency(owner, near)) {
                        cancel();
                        defend(owner, near);
                    } else cut(owner, near);
                }
            }
            return;
        }
        windup = 0;
        if (hostile(teto, teto.getTarget()) || teto.isFrightened() || teto.isRegrouping()) {
            cancel();
            return;
        }
        if (!busy()) {
            if (teto.isBusyWithAction() || teto.age % 5 != 0 || !teto.canSee(owner) || !threats(owner).isEmpty()) return;
            streak = remaining = 0;
            jokeDelay = JOKE_DELAY;
            teto.getNavigation().stop();
            teto.setVisualAction(TetoAction.GUARDIAN, 44);
            teto.sayChat("guardian_joke");
        }
        teto.getLookControl().lookAt(owner, 30, 20);
    }

    private void cut(ServerPlayerEntity owner, List<MobEntity> near) {
        var world = owner.getEntityWorld();
        var center = owner.getEntityPos();
        var closest = near.stream().min(Comparator.comparingDouble(owner::squaredDistanceTo)).orElseThrow();
        cooldown = COOLDOWN;
        dash(world, center, closest.getEntityPos());
        teto.getLookControl().lookAt(closest, 90, 45);
        teto.playSound(SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 0.85F, 1.35F);
        JudgementCutPayload.send(owner, teto.getId());
        var source = world.getDamageSources().mobAttack(teto);
        int effects = 0;
        cutting = true;
        try {
            for (var mob : world.getEntitiesByClass(MobEntity.class, owner.getBoundingBox().expand(CUT_RADIUS), TetoGuard::monster)) {
                if (!teto.isAlive() || !owner.isAlive() || teto.mode() == TetoMode.STAY) break;
                if (mob.squaredDistanceTo(center) > CUT_RADIUS * CUT_RADIUS || !hostile(teto, mob)) continue;
                // One attributed damage event; vanilla protections and death vetoes still apply.
                float damage = 64 + 8 * (mob.getHealth() + mob.getAbsorptionAmount());
                if (mob.damage(world, source, damage) && effects++ < 16) {
                    world.spawnParticles(ParticleTypes.SWEEP_ATTACK, mob.getX(), mob.getBodyY(0.55), mob.getZ(), 1, 0, 0, 0, 0);
                }
            }
        } finally {
            cutting = false;
            teto.refreshProgressTree();
        }
    }

    /** Interpose on level, dry ground. If the swept body cannot fit, cast in place. */
    private void dash(ServerWorld world, Vec3d center, Vec3d enemy) {
        if (!teto.isOnGround() || teto.isTouchingWater() || teto.isInLava() || teto.isLeashed()) return;
        var start = teto.getEntityPos();
        var direction = enemy.subtract(center).multiply(1, 0, 1).normalize();
        if (direction.lengthSquared() == 0) return;
        var end = center.add(direction.multiply(1.65));
        if (Math.abs(end.y - start.y) > 1.0E-5 || start.squaredDistanceTo(end) < 0.09) return;
        var box = teto.getBoundingBox();
        int steps = (int) Math.ceil(start.distanceTo(end) * 4);
        var step = end.subtract(start).multiply(1.0 / steps);
        for (int i = 1; i <= steps; i++) {
            var body = box.offset(step.multiply(i));
            var swept = body.stretch(step.negate());
            if (!world.getWorldBorder().contains(swept)) return;
            var min = BlockPos.ofFloored(swept.minX, swept.minY, swept.minZ);
            var max = BlockPos.ofFloored(swept.maxX, swept.minY, swept.maxZ);
            for (var feet : BlockPos.iterate(min, max)) {
                if (!world.isChunkLoaded(feet) || world.isOutOfHeightLimit(feet.up()) || world.isOutOfHeightLimit(feet.down())) return;
                var floor = world.getBlockState(feet.down());
                if (!floor.isSolidBlock(world, feet.down()) || TetoFluidEscapeGoal.hazardous(floor)
                        || !floor.getFluidState().isEmpty() || !world.getBlockState(feet).isAir()
                        || !world.getBlockState(feet.up()).isAir()) return;
            }
            if (!world.isSpaceEmpty(teto, swept)) return;
            if (i == steps && !world.getOtherEntities(teto, body, e -> e instanceof LivingEntity && e.isAlive()).isEmpty()) return;
        }
        teto.refreshPositionAndAngles(end.x, end.y, end.z, teto.getYaw(), 0);
        teto.setVelocity(Vec3d.ZERO);
        teto.fallDistance = 0;
        teto.velocityDirty = true;
        for (int i = 0; i < steps; i += 2) {
            var p = start.lerp(end, (double) i / steps);
            world.spawnParticles(ParticleTypes.END_ROD, p.x, p.y + 0.8, p.z, 1, 0.05, 0.16, 0.05, 0.005);
        }
    }

    void write(WriteView view) {
        view.putInt("JudgementCutCooldown", cooldown);
        view.putInt("GuardianDelay", jokeDelay);
        view.putInt("GuardianStreak", streak);
        view.putInt("GuardianWindow", remaining);
    }

    void read(ReadView view) {
        cancel();
        cooldown = Math.clamp(view.getInt("JudgementCutCooldown", 0), 0, COOLDOWN);
        jokeDelay = Math.clamp(view.getInt("GuardianDelay", 0), 0, JOKE_DELAY);
        remaining = Math.clamp(view.getInt("GuardianWindow", 0), 0, WINDOW);
        streak = remaining == 0 || jokeDelay > 0 ? 0 : Math.clamp(view.getInt("GuardianStreak", 0), 0, SERIES);
    }
}
