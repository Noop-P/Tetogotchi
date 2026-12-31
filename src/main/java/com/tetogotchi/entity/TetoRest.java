package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BedPart;
import net.minecraft.entity.EntityPose;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.server.network.ServerPlayerEntity;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import java.util.Optional;

/**
 * Rest and bed subsystem: daytime rest, bed lock, sleeping in beds and waking up.
 * Server-side subsystem extracted from {@link TetoEntity}; all state lives on the entity.
 */
final class TetoRest {
    private final TetoEntity teto;
    final TetoBedtime bedtime;
    private BlockPos target;
    private boolean command, nightRoute;
    private int deadline, nextSearch, nextPath, hugUntil;
    private final WakeApproach approach = new WakeApproach();
    int slept;

    TetoRest(TetoEntity teto) {
        this.teto = teto;
        this.bedtime = new TetoBedtime(teto);
    }

    boolean valid(BlockPos head, boolean free) {
        var world = teto.getEntityWorld();
        if (!world.isChunkLoaded(head)) return false;
        var state = world.getBlockState(head);
        if (!(state.getBlock() instanceof BedBlock) || state.get(BedBlock.PART) != BedPart.HEAD) return false;
        var facing = state.get(BedBlock.FACING);
        var foot = head.offset(facing.getOpposite());
        if (!world.isChunkLoaded(foot)) return false;
        var other = world.getBlockState(foot);
        return other.isOf(state.getBlock()) && other.get(BedBlock.PART) == BedPart.FOOT && other.get(BedBlock.FACING) == facing
                && (!free || !state.get(BedBlock.OCCUPIED) && !other.get(BedBlock.OCCUPIED)
                && world.getBlockState(head.up()).getCollisionShape(world, head.up()).isEmpty()
                && world.getBlockState(foot.up()).getCollisionShape(world, foot.up()).isEmpty());
    }

    BlockPos nearest(BlockPos origin, int radius, boolean free, BlockPos excluded) {
        BlockPos best = null;
        double limit = radius * radius + 1;
        for (var pos : BlockPos.iterate(origin.add(-radius, -2, -radius), origin.add(radius, 2, radius))) {
            double d = pos.getSquaredDistance(origin);
            if (d >= limit || pos.equals(excluded) || !valid(pos, free)) continue;
            limit = d;
            best = pos.toImmutable();
        }
        return best;
    }

    Optional<BlockPos> findBedHeadNear(BlockPos origin, int radius) {
        return Optional.ofNullable(nearest(origin, radius, true, null));
    }

    boolean manual() {
        if (teto.isBedLocked() || teto.isCalled() || teto.hasPassengers() || teto.isFrightened() || teto.getTarget() != null
                || teto.isBoosting() || teto.isEscapingFluid() || teto.isOnFire() || teto.life.dating()) return false;
        BlockPos bed = nearest(teto.getBlockPos(), 2, true, null);
        if (bed == null || !teto.canReachBed(bed)) return false;
        return layInBed(bed);
    }

    void cancelRoute() {
        if (teto.headingToBed) teto.getNavigation().setCanOpenDoors(false);
        if (teto.headingToBed && !teto.isEscapingFluid() && !teto.isFrightened() && teto.getTarget() == null) teto.getNavigation().stop();
        teto.headingToBed = command = false;
        target = null;
        hugUntil = 0;
        approach.reset();
    }

    boolean shouldSeek(boolean night) {
        return !greeting() && (command || !teto.followsClosely() && (night || teto.fatigue >= 80 || target != null && !nightRoute));
    }
    boolean greeting() { return hugUntil > 0; }

    private boolean approach(BlockPos head) {
        if (head == null) return false;
        if (teto.canReachBed(head)) return true;
        var nav = teto.getNavigation();
        nav.setCanOpenDoors(true);
        var path = nav.findPathTo(head, 1);
        if (path != null && path.reachesTarget() && nav.startMovingAlong(path, teto.isWeakFromHunger() ? 0.8 : 1.1)) return true;
        if (path != null && path.reachesTarget()) {
            var exact = nav.findPathTo(head, 0);
            if (exact != null && exact.reachesTarget() && nav.startMovingAlong(exact, teto.isWeakFromHunger() ? 0.8 : 1.1)) return true;
        }
        nav.setCanOpenDoors(false);
        return false;
    }

    void seek(boolean requested) {
        if (greeting()) return;
        boolean home = teto.home.defined() || requested;
        if (target == null) {
            if (!requested && teto.age < nextSearch) return;
            command = requested;
            nightRoute = teto.getEntityWorld().isNight();
            BlockPos bed = home ? teto.home.destination(!requested)
                    : teto.findBedHeadNear(teto.getBlockPos(), TetoEntity.BED_SEARCH_RADIUS).orElse(null);
            if (!home && bed == null && teto.getOwner() instanceof ServerPlayerEntity owner
                    && owner.getEntityWorld() == teto.getEntityWorld() && teto.squaredDistanceTo(owner) <= 256) {
                bed = teto.findBedHeadNear(owner.getBlockPos(), TetoEntity.BED_SEARCH_RADIUS).orElse(null);
            }
            if (bed != null) teto.getNavigation().stop();
            boolean reached = approach(bed);
            if (!home && !reached && bed != null) {
                bed = nearest(teto.getBlockPos(), TetoEntity.BED_SEARCH_RADIUS, true, bed);
                reached = approach(bed);
            }
            if (!reached) {
                failed(home);
                return;
            }
            target = bed;
            teto.headingToBed = true;
            deadline = teto.age + 400;
            nextPath = teto.age + 10;
        } else if (!valid(target, !command) || teto.age >= deadline) {
            failed(home);
            return;
        }
        if (teto.canReachBed(target)) {
            var bed = target;
            boolean ordered = command;
            cancelRoute();
            if (ordered) {
                teto.sayChat("home_arrived");
                if (!teto.getEntityWorld().isNight() || !valid(bed, true)) {
                    teto.setMode(TetoMode.STAY);
                    return;
                }
            }
            if (layInBed(bed) && !bedtime.spoken() && !teto.dialogue.busy()) {
                teto.dialogue.pause();
                teto.sayChat(teto.nightSleeping ? "sleep_night" : "sleep_nap");
            }
        } else if (teto.isOnGround() && teto.age >= nextPath && teto.getNavigation().isIdle()) {
            // MobNavigation cannot start a ground path while airborne. The bed and deadline remain authoritative.
            nextPath = teto.age + 20;
            if (!approach(target)) failed(home);
        }
    }

    private void failed(boolean home) {
        boolean ordered = command;
        cancelRoute();
        nextSearch = teto.age + 60;
        if (home) teto.home.unavailable(ordered);
        else if (teto.sleepyChatCooldown <= 0 && !teto.dialogue.busy()) {
            teto.sleepyChatCooldown = TetoEntity.DAY_TICKS / 2;
            teto.dialogue.pause();
            teto.sayChat("sleepy_no_bed");
        }
    }

    boolean layInBed(BlockPos headPos) {
        if (teto.isSleeping() || !valid(headPos, true) || !teto.canReachBed(headPos)) return false;
        cancelRoute();
        teto.getNavigation().stop();
        bedtime.begin(headPos);
        teto.sleep(headPos);
        slept = 0;
        teto.nightSleeping = teto.getEntityWorld().isNight();
        teto.bedSleep = true;
        teto.bedLockTicks = TetoEntity.BED_LOCK_TICKS;
        teto.setBodyYaw(teto.getYaw());
        teto.setHeadYaw(teto.getYaw());
        teto.setVelocity(Vec3d.ZERO);
        teto.setNoGravity(true);
        if (teto.getTarget() != null) {
            teto.superSetTarget(null);
        }
        teto.audio.soft(TetoSound.BREATH);
        return true;
    }

    void tickGreeting() {
        if (!greeting()) return;
        if (teto.age > hugUntil || !(teto.getOwner() instanceof ServerPlayerEntity player) || !player.isAlive()
                || player.isSpectator() || player.getEntityWorld() != teto.getEntityWorld() || teto.squaredDistanceTo(player) > 256
                || teto.isOffended() || teto.isFrightened() || teto.isCalled() || teto.isSleeping() || teto.hasPassengers()
                || teto.isResting() || teto.getTarget() != null || teto.nearbyHostiles() > 0 || teto.hurtTime > 0
                || teto.isEscapingFluid() || TetoFluidEscapeGoal.needsRescue(teto) || teto.life.dating()
                || teto.wantsSpace() || player.hasVehicle() || player.isOnFire() || teto.isOnFire()) {
            cancelRoute();
            return;
        }
        if (player.isSleeping() || teto.hugCooldown > 0 || teto.isBusyWithAction()) return;
        switch (approach.tick(teto, player)) {
            case REACHED -> {
                cancelRoute();
                teto.romance.greetAfterSleep(player);
            }
            case STOP -> cancelRoute();
            case MOVING -> teto.headingToBed = true;
        }
    }

    void wakeUpFromBed() {
        if (!teto.isSleeping()) {
            return;
        }
        boolean wasInBed = teto.bedSleep;
        boolean earned = wasInBed && !teto.autoSleeping && slept >= 100 && teto.isAlive()
                && teto.getSleepingPosition().filter(p -> valid(p, false)
                && teto.getEntityWorld().getBlockState(p).get(BedBlock.OCCUPIED)).isPresent();
        slept = 0;
        teto.tracker().set(TetoEntity.SLEEP_PARTNER, 0);
        teto.getSleepingPosition().ifPresent(pos -> {
            BlockState state = teto.getEntityWorld().getBlockState(pos);
            Vec3d wakePos = Vec3d.ofBottomCenter(pos.up());
            if (wasInBed && state.getBlock() instanceof BedBlock) {
                Direction facing = state.get(BedBlock.FACING);
                BlockPos otherPart = pos.offset(state.get(BedBlock.PART) == BedPart.HEAD ? facing.getOpposite() : facing);
                for (BlockPos bedPart : new BlockPos[]{pos, otherPart}) {
                    BlockState partState = teto.getEntityWorld().getBlockState(bedPart);
                    if (partState.getBlock() instanceof BedBlock && partState.get(BedBlock.OCCUPIED)) {
                        teto.getEntityWorld().setBlockState(bedPart, partState.with(BedBlock.OCCUPIED, Boolean.FALSE));
                    }
                }
                wakePos = BedBlock.findWakeUpPosition(teto.getType(), teto.getEntityWorld(), pos, facing, teto.getYaw())
                        .orElse(wakePos);
            }
            teto.refreshPositionAndAngles(wakePos.x, wakePos.y, wakePos.z, teto.getYaw(), 0.0F);
        });
        teto.clearSleepingPosition();
        teto.bedSleep = false;
        teto.autoSleeping = false;
        teto.nightSleeping = false;
        teto.headingToBed = false;
        teto.safeTicks = 0;
        teto.bedLockTicks = TetoEntity.BED_LOCK_TICKS;
        if (earned) {
            teto.fatigue = Math.max(0, teto.fatigue - 30);
            teto.addProgressionStat(StatType.SLEEP_TOGETHER, 1);
            teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 20);
            teto.refreshProgressTree();
            hugUntil = teto.age + 260;
            approach.reset();
        }
        teto.setPose(EntityPose.STANDING);
        teto.setVelocity(Vec3d.ZERO);
        teto.setNoGravity(false);
        teto.fallDistance = 0.0F;
        teto.getNavigation().stop();
        teto.applySkillAttributes();
        teto.audio.soft(TetoSound.NOTICE);
        if (teto.isOffended()) {
            teto.sayChat("offended_leave");
        }
    }

    void wakeUp() {
        if (teto.isSleeping()) {
            teto.wakeUpFromBed();
        }
    }
}
