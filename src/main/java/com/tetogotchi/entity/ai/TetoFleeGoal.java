package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.Vec3d;

import java.util.EnumSet;

/**
 * Retreat goal for the companion's fear and hit-and-run tactics: runs toward the owner when that is
 * safe, otherwise straight away from the nearest threat. Never runs while mounted, boosting or asleep.
 */
public final class TetoFleeGoal extends Goal {
    private final TetoEntity teto;
    private final double speed;
    private int recalcTicks;

    public TetoFleeGoal(TetoEntity teto, double speed) {
        this.teto = teto;
        this.speed = speed;
        this.setControls(EnumSet.of(Goal.Control.MOVE, Goal.Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (this.teto.isSleeping() || this.teto.isBoosting() || this.teto.hasPassengers() || this.teto.hasVehicle()
                || this.teto.isEscapingFluid() || TetoFluidEscapeGoal.needsRescue(teto)) {
            return false;
        }
        return this.teto.isFrightened() || (this.teto.isRegrouping() && !this.teto.isBusyWithAction()
                && !this.teto.isResting() && !this.teto.isOffended() && !this.teto.isCalled() && !this.teto.isBedLocked());
    }

    @Override
    public boolean shouldContinue() {
        return this.canStart();
    }

    @Override
    public void start() {
        this.recalcTicks = 6;
        this.move();
    }

    @Override
    public void stop() {
        this.teto.getNavigation().stop();
        this.teto.setSprinting(false);
    }

    @Override
    public boolean shouldRunEveryTick() { return true; }

    @Override
    public void tick() {
        if (--this.recalcTicks <= 0) {
            this.recalcTicks = 6;
            this.move();
        }
        LivingEntity threat = this.teto.nearestThreat();
        if (threat != null) {
            this.teto.getLookControl().lookAt(threat, 20.0F, 20.0F);
        }
    }

    private void move() {
        LivingEntity threat = this.teto.nearestThreat();
        double runSpeed = this.teto.isFrightened() ? this.speed : this.speed * 0.92D;
        if (this.teto.isWeakFromHunger()) {
            runSpeed *= 0.62D;
            this.teto.setSprinting(false);
        } else if (this.teto.isFrightened()) {
            this.teto.setSprinting(true);
        }
        // A close blast takes priority even when the owner is on the other side of the creeper.
        if (threat instanceof net.minecraft.entity.mob.CreeperEntity && teto.squaredDistanceTo(threat) < 49) {
            returning = false;
            returnPath = null;
            retreat(teto, retreatDirection(threat), runSpeed);
            return;
        }
        // Re-evaluate the owner's position even if a new mob replaces the previous threat.
        if (teto.mode() == com.tetogotchi.entity.TetoMode.FOLLOW && !teto.isOffended()
                && teto.getOwner() instanceof net.minecraft.server.network.ServerPlayerEntity partner
                && partner.isAlive() && !partner.isSpectator() && partner.getEntityWorld() == teto.getEntityWorld()
                && returnToSafety(partner, threat, runSpeed)) return;
        if (this.teto.tryHideInBed(runSpeed)) return;
        if (threat instanceof net.minecraft.entity.mob.AbstractSkeletonEntity shooter
                && teto.mode() == com.tetogotchi.entity.TetoMode.FOLLOW && !teto.isOffended()
                && teto.getOwner() instanceof net.minecraft.server.network.ServerPlayerEntity partner
                && partner.isAlive() && !partner.isSpectator() && partner.getEntityWorld() == teto.getEntityWorld()
                && seekCover(shooter, partner, runSpeed)) return;
        LivingEntity owner = this.teto.getOwner();
        if (owner != null && owner.isAlive() && owner.getEntityWorld() == this.teto.getEntityWorld()
                && this.teto.squaredDistanceTo(owner) > 12.0D && this.teto.squaredDistanceTo(owner) < 900.0D
                && (threat == null || owner.squaredDistanceTo(threat) > 25.0D
                && owner.getEntityPos().subtract(this.teto.getEntityPos()).dotProduct(this.retreatDirection(threat)) > 0)) {
            if (this.teto.getNavigation().startMovingTo(owner, runSpeed)) return;
        }
        retreat(teto, retreatDirection(threat), runSpeed);
    }

    static void retreat(TetoEntity teto, Vec3d direction, double speed) {
        for (int turn : new int[]{0, 1, -1, 2, -2}) {
            Vec3d step = direction.rotateY(turn * 0.65F).multiply(turn == 0 ? 9 : 5);
            Vec3d target = teto.getEntityPos().add(step);
            if (teto.getNavigation().startMovingTo(target.x, target.y, target.z, speed)) return;
        }
    }

    private Vec3d retreatDirection(LivingEntity threat) {
        Vec3d away;
        if (threat != null) {
            away = this.teto.getEntityPos().subtract(threat.getEntityPos());
        } else {
            away = this.teto.getRotationVector().multiply(1.0D, 0.0D, 1.0D);
        }
        away = new Vec3d(away.x, 0.0D, away.z);
        if (away.lengthSquared() < 1.0E-4D) {
            away = Vec3d.fromPolar(0.0F, this.teto.getYaw() + 90.0F);
        }
        return away.normalize();
    }

    private boolean returning;
    private int nextReturnPath;
    private net.minecraft.entity.ai.pathing.Path returnPath;

    /** Outside escort range, use reachable flanks towards the owner. Never chain blind nine-block retreats. */
    private boolean returnToSafety(LivingEntity owner, LivingEntity threat, double speed) {
        var origin = teto.getEntityPos();
        var toOwner = owner.getEntityPos().subtract(origin);
        double range = toOwner.length();
        if (range <= 5 || (!returning && range < 11)) {
            returning = false;
            returnPath = null;
            return false;
        }
        returning = true;
        var nav = teto.getNavigation();
        if (teto.age < nextReturnPath && returnPath != null && nav.getCurrentPath() == returnPath && !nav.isIdle()) return true;
        nextReturnPath = teto.age + 10;
        returnPath = null;
        var forward = toOwner.multiply(1, 0, 1).normalize();
        var danger = threat == null ? null : threat.getEntityPos();
        var behind = danger == null ? null : danger.subtract(origin);
        boolean obstructed = behind != null && behind.horizontalLengthSquared() < 64 && behind.dotProduct(forward) > 0;
        double turn = behind == null || behind.dotProduct(forward.rotateY(1.1F)) < behind.dotProduct(forward.rotateY(-1.1F)) ? 1 : -1;
        var angles = obstructed ? new double[]{1.1*turn,-1.1*turn,.65*turn,-.65*turn,0} : new double[]{0,.65,-.65,1.1,-1.1};
        for (double angle : angles) {
            var dest = angle == 0 ? owner.getEntityPos() : origin.add(forward.rotateY((float)angle).multiply(Math.min(7,range*.65)));
            var pos = net.minecraft.util.math.BlockPos.ofFloored(dest);
            if (!teto.getEntityWorld().isChunkLoaded(pos)) continue;
            var path = nav.findPathTo(pos, angle == 0 ? 2 : 1);
            if (path == null || path.getLength() == 0 || path.getEnd() == null) continue;
            var end = path.getEnd().getBlockPos().toBottomCenterPos();
            if (end.distanceTo(owner.getEntityPos()) >= range - .25 || end.squaredDistanceTo(origin)<.25) continue;
            if (danger != null && end.squaredDistanceTo(danger) < Math.min(9,origin.squaredDistanceTo(danger))) continue;
            if (nav.startMovingAlong(path, speed)) {
                returnPath = nav.getCurrentPath();
                return true;
            }
        }
        // Stop an obsolete escape path. Replan on the next goal tick, without teleporting or changing combat mode.
        nav.stop();
        return true;
    }

    private int coverRetry;
    private net.minecraft.entity.ai.pathing.Path coverPath;

    /** Prefer solid cover near the owner over repeatedly running directly away from an archer. */
    private boolean seekCover(LivingEntity shooter, net.minecraft.server.network.ServerPlayerEntity partner, double speed) {
        var nav = teto.getNavigation();
        if (teto.age < coverRetry) return coverPath != null && !nav.isIdle() && nav.getCurrentPath() == coverPath;
        coverRetry = teto.age + 16;
        coverPath = null;
        var world = partner.getEntityWorld();
        double ownerRange = teto.distanceTo(partner);
        double shooterRange = teto.distanceTo(shooter);
        if (shooterRange < 3.5) return false;
        if (!shooter.canSee(teto) && ownerRange < 7) {
            nav.stop();
            coverRetry = teto.age;
            return true;
        }
        var origin = teto.getEntityPos();
        var candidates = new java.util.TreeMap<Double, net.minecraft.util.math.BlockPos>();
        double bearing = Math.atan2(partner.getZ()-origin.z, partner.getX()-origin.x);
        for (int ray=0; ray<12; ray++) {
            double angle = bearing + ray * Math.PI / 6;
            for (int radius : new int[]{4, 8, 11}) {
                var base = net.minecraft.util.math.BlockPos.ofFloored(origin.add(radius*Math.cos(angle),0,radius*Math.sin(angle)));
                if (!world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(base))) continue;
                for (int dy : new int[]{0,1,-1,2,-2}) {
                    var feet = base.up(dy);
                    if (!world.isInBuildLimit(feet) || !world.getWorldBorder().contains(feet)
                            || !world.getBlockState(feet.down()).isSideSolidFullSquare(world,feet.down(),net.minecraft.util.math.Direction.UP)
                            || !world.isAir(feet) || !world.isAir(feet.up())) continue;
                    var landing = net.minecraft.util.math.Vec3d.ofBottomCenter(feet);
                    double toOwner = partner.getEntityPos().distanceTo(landing);
                    double toArcher = shooter.getEntityPos().distanceTo(landing);
                    if (toOwner > Math.max(10,ownerRange-1) || toArcher < 5) continue;
                    var hit = world.raycast(new net.minecraft.world.RaycastContext(shooter.getEyePos(),landing.add(0,teto.getEyeY()-teto.getY(),0),
                            net.minecraft.world.RaycastContext.ShapeType.COLLIDER,net.minecraft.world.RaycastContext.FluidHandling.NONE,teto));
                    boolean blocked = hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK;
                    if (!blocked && toArcher < shooterRange && toOwner >= ownerRange) continue;
                    double score = toOwner + radius*.25 - Math.min(16,toArcher)*.25 - (blocked ? 16 : 0);
                    candidates.putIfAbsent(score,feet);
                    break;
                }
            }
        }
        int attempts=0;
        for (var pos : candidates.values()) {
            if (++attempts>4) break;
            var path=nav.findPathTo(pos,0);
            if (path!=null && path.reachesTarget() && nav.startMovingAlong(path,speed)) {
                coverPath=nav.getCurrentPath();
                return true;
            }
        }
        return false;
    }
}
