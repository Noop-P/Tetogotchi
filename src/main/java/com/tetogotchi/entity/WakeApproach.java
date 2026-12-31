package com.tetogotchi.entity;

import net.minecraft.block.BedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Approach the near side first. Within arm's reach, keep the player's collision box clear. */
final class WakeApproach {
    enum Result { MOVING, REACHED, STOP }
    private static final double RADIUS = 1.07;
    private int nextPath, side;
    private boolean reversed;

    void reset() {
        nextPath = side = 0;
        reversed = false;
    }

    static boolean inFront(Vec3d offset, Vec3d forward) {
        double distance = offset.horizontalLength();
        return distance >= .89 && distance <= 1.19 && Math.max(Math.abs(offset.x),Math.abs(offset.z)) >= .70
                && forward.dotProduct(offset) >= .988 * distance;
    }

    /** The chord stays outside both 0.6-wide bodies, even on diagonal approaches. */
    Vec3d step(Vec3d offset, Vec3d forward) {
        double distance = offset.horizontalLength();
        if (distance < .001) return forward.multiply(.08);
        Vec3d radial = offset.multiply(1 / distance, 0, 1 / distance);
        double dot = Math.clamp(radial.dotProduct(forward), -1, 1);
        double cross = radial.x * forward.z - radial.z * forward.x;
        if (side==0 || dot > .65) side = cross < 0 ? -1 : 1;
        double angle = side * Math.min(.135, Math.acos(dot));
        double x = Math.cos(angle) * RADIUS, z = Math.sin(angle) * RADIUS;
        Vec3d delta = new Vec3d(radial.x*x - radial.z*z - offset.x,0,radial.z*x + radial.x*z - offset.z);
        double length = delta.horizontalLength();
        return length > .145 ? delta.multiply(.145 / length) : delta;
    }

    private static boolean clear(TetoEntity pet, ServerPlayerEntity owner, Vec3d step) {
        var world = pet.getEntityWorld();
        var body = pet.getBoundingBox().offset(step);
        if (body.intersects(owner.getBoundingBox().expand(.09,0,.09)) || !world.getWorldBorder().contains(body)) return false;
        var feet = BlockPos.ofFloored(pet.getEntityPos().add(step).add(0,.01,0));
        if (!world.isChunkLoaded(feet)) return false;
        var at = world.getBlockState(feet);
        if (!(at.getBlock() instanceof BedBlock)) {
            var floor = world.getBlockState(feet.down());
            if (!at.isAir() || !floor.isSideSolidFullSquare(world,feet.down(),Direction.UP) || floor.isOf(Blocks.MAGMA_BLOCK)) return false;
        }
        double support = Double.NEGATIVE_INFINITY;
        var probe = body.withMinY(body.minY-.65).withMaxY(body.minY+pet.getStepHeight()+.001);
        for (var shape : world.getBlockCollisions(pet,probe)) {
            support = Math.max(support,shape.getMax(Direction.Axis.Y));
        }
        if (!Double.isFinite(support) || support - body.minY > pet.getStepHeight()+.001) return false;
        var swept = body.offset(0,Math.max(0,support-body.minY),0).stretch(step.negate()).contract(.001);
        return world.isSpaceEmpty(pet,swept) && world.getOtherEntities(pet,swept,
                other -> other!=owner && other.isAlive() && other.isPushable()).isEmpty();
    }

    Result tick(TetoEntity pet, ServerPlayerEntity owner) {
        Vec3d offset = pet.getEntityPos().subtract(owner.getEntityPos()).multiply(1,0,1);
        Vec3d forward = Vec3d.fromPolar(0,owner.getYaw());
        var nav = pet.getNavigation();
        if (inFront(offset,forward) && pet.isOnGround() && Math.abs(pet.getY()-owner.getY())<=.57) {
            nav.stop();
            pet.setVelocity(0,pet.getVelocity().y,0);
            return pet.canHug(owner) ? Result.REACHED : Result.MOVING;
        }
        if (pet.mode()==TetoMode.STAY) return Result.STOP;
        if (offset.horizontalLength() > 2.3 || Math.abs(pet.getY()-owner.getY())>1.1) {
            if (pet.age >= nextPath) {
                nextPath=pet.age+10;
                nav.setCanOpenDoors(true);
                nav.startMovingTo(owner,.85);
                side=0;
                reversed=false;
            }
            return Result.MOVING;
        }
        nav.stop();
        if (!pet.isOnGround()) return Result.MOVING;
        var move=step(offset,forward);
        if (!clear(pet,owner,move)) {
            pet.setVelocity(0,pet.getVelocity().y,0);
            if (reversed || side==0) return Result.STOP;
            reversed=true;
            side=-side;
            return Result.MOVING;
        }
        float toward=(float)Math.toDegrees(Math.atan2(offset.x,-offset.z));
        float yaw=MathHelper.stepUnwrappedAngleTowards(pet.getYaw(),toward,22);
        pet.setYaw(yaw);
        pet.setBodyYaw(yaw);
        pet.setHeadYaw(yaw);
        pet.setVelocity(move.x,pet.getVelocity().y,move.z);
        pet.velocityDirty=true;
        return Result.MOVING;
    }
}
