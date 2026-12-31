package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoMode;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.Vec3d;

import java.util.EnumSet;

/**
 * Custom follow goal: respects the companion mode (FOLLOW), never moves while sleeping, while
 * boosting, while mounted or during a pet/feed gesture.
 */
public final class TetoFollowOwnerGoal extends Goal {
    public static final float START_DISTANCE = 8.0F;
    private final TetoEntity teto;
    private final double speed;
    private final float startDistance;
    private final float stopDistance;
    private LivingEntity owner;
    private int recalculateTicks;
    private Vec3d anchor, heading, destination;

    public TetoFollowOwnerGoal(TetoEntity teto, double speed, float startDistance, float stopDistance, boolean leavesAllowed) {
        this.teto = teto;
        this.speed = speed;
        this.startDistance = startDistance;
        this.stopDistance = stopDistance;
        this.setControls(EnumSet.of(Goal.Control.MOVE, Goal.Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (!teto.followsClosely() || teto.isCalled()) anchor=null;
        if (this.teto.mode() != TetoMode.FOLLOW || this.teto.wantsSpace() || this.teto.isSleeping() || this.teto.isBusyWithAction()
                || this.teto.isBoosting() || this.teto.hasPassengers() || this.teto.getTarget() != null
                || this.teto.isFrightened() || this.teto.isRegrouping() || this.teto.isEscapingFluid()
                || this.teto.isHeadingToBed() || this.teto.isResting() || this.teto.isOffended()
                || this.teto.isCalled() || this.teto.isBedLocked()) {
            return false;
        }
        LivingEntity owner = this.teto.getOwner();
        if (owner == null || !owner.isAlive() || owner.isSpectator() || owner.getEntityWorld() != teto.getEntityWorld()) {
            return false;
        }
        if (!needsMove(owner,false)) {
            return false;
        }
        this.owner = owner;
        return true;
    }

    @Override
    public boolean shouldContinue() {
        if (this.owner == null || !this.owner.isAlive() || this.owner.isSpectator() || this.owner.getEntityWorld() != teto.getEntityWorld()
                || this.teto.isSleeping() || this.teto.isBoosting()
                || this.teto.hasPassengers() || this.teto.getTarget() != null
                || this.teto.isFrightened() || this.teto.isRegrouping() || this.teto.isEscapingFluid()
                || this.teto.isHeadingToBed() || this.teto.wantsSpace() || this.teto.mode() != TetoMode.FOLLOW || this.teto.isResting()
                || this.teto.isOffended() || this.teto.isCalled() || this.teto.isBedLocked() || this.teto.isBusyWithAction()) {
            return false;
        }
        return needsMove(owner,true);
    }

    private boolean needsMove(LivingEntity player, boolean moving) {
        destination=null;
        double distance=teto.squaredDistanceTo(player);
        if (!teto.followsClosely()) return moving ? distance>stopDistance*stopDistance : distance>=startDistance*startDistance;
        if (player.isOnGround()) {
            // A stationary player can turn to face Teto without sending her round in circles.
            Vec3d position=player.getEntityPos();
            if (anchor==null) {
                anchor=position;
                heading=Vec3d.fromPolar(0,player.getYaw());
            } else if (position.subtract(anchor).horizontalLengthSquared()>=.25) {
                heading=position.subtract(anchor).multiply(1,0,1).normalize();
                anchor=position;
            }
            double behind=position.subtract(teto.getEntityPos()).dotProduct(heading);
            if (distance>=1 && distance<=4 && behind>=.8) return false;
            destination=teto.trailingSpot(player,heading);
            if (destination!=null) return true;
        }
        return moving ? distance>1.4*1.4 : distance>=4;
    }

    @Override
    public void start() {
        this.recalculateTicks = 0;
    }

    @Override
    public void stop() {
        this.teto.getNavigation().stop();
        this.owner = null;
    }

    @Override
    public void tick() {
        if (this.owner == null) {
            return;
        }
        this.teto.getLookControl().lookAt(this.owner, 10.0F, (float) this.teto.getMaxLookPitchChange());
        if (--this.recalculateTicks <= 0) {
            this.recalculateTicks = teto.followsClosely() ? 3 : 6;
            double moveSpeed = teto.followsClosely() && teto.squaredDistanceTo(owner) > 9 ? 1.45D : speed;
            if (teto.isWeakFromHunger()) moveSpeed *= 0.75D;
            if (destination!=null && teto.getNavigation().startMovingTo(destination.x,destination.y,destination.z,moveSpeed)) return;
            this.teto.getNavigation().startMovingTo(this.owner, moveSpeed);
        }
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }
}
