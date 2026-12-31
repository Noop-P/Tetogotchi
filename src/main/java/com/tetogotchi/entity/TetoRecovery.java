package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Last resort after normal navigation, jumping or swimming has made no progress. */
final class TetoRecovery {
    private BlockPos anchor;
    private int stalled;

    void tick(TetoEntity teto) {
        boolean wet = teto.isTouchingWater() || teto.isInLava();
        if (teto.isSleeping() || teto.hasPassengers() || teto.hasVehicle() || teto.isBoosting() || teto.isFlightMode()
                || wet && !teto.isEscapingFluid() && !TetoFluidEscapeGoal.needsRescue(teto)
                || !wet && (teto.mode() == TetoMode.STAY || teto.isHeadingToBed() || teto.isResting() || teto.isBusyWithAction()
                || teto.life.dating() || teto.visualAction().isWork())) {
            anchor = null;
            return;
        }
        BlockPos pos = teto.getBlockPos();
        if (anchor == null || Math.abs(anchor.getX() - pos.getX()) > 1 || Math.abs(anchor.getZ() - pos.getZ()) > 1
                || Math.abs(anchor.getY() - pos.getY()) > 2) {
            anchor = pos.toImmutable();
            stalled = 0;
        }
        int limit = teto.isInLava() ? 22 : wet ? 70 : 100;
        if (++stalled < limit || !wet && !teto.isOnGround()) return;
        stalled = 0;
        // Even an active call must never turn a stalled route on open ground into a teleport.
        if (!wet) {
            if (teto.getOwner() != null && teto.squaredDistanceTo(teto.getOwner()) <= 9) return;
            // A ceiling above a stationary companion is not the rim of an open pit.
            for (int height = 2; height <= 8; height++) {
                BlockPos above = pos.up(height);
                if (!teto.getEntityWorld().getBlockState(above).getCollisionShape(teto.getEntityWorld(), above).isEmpty()) return;
            }
            for (Direction dir : Direction.Type.HORIZONTAL) {
                BlockPos side = pos.offset(dir);
                // An adjacent floor can still be inside a two-block-wide pit.
                BlockPos beyond = side.offset(dir);
                if ((safe(teto, side) || safe(teto, side.up()) || safe(teto, side.down()))
                        && (safe(teto, beyond) || safe(teto, beyond.up()) || safe(teto, beyond.down()))) return;
            }
        }
        BlockPos best = null;
        double score = Double.MAX_VALUE;
        for (BlockPos candidate : BlockPos.iterateOutwards(pos, 5, 8, 5)) {
            int dy = candidate.getY() - pos.getY();
            if (dy < -1 || candidate.getX() == pos.getX() && candidate.getZ() == pos.getZ()) continue;
            if (!wet && dy < 2) continue;
            double cost = candidate.getSquaredDistance(pos);
            if (cost >= score || !safe(teto, candidate)) continue;
            best = candidate.toImmutable();
            score = cost;
        }
        if (best == null) return;
        teto.getNavigation().stop();
        teto.refreshPositionAndAngles(best.getX() + 0.5, best.getY(), best.getZ() + 0.5, teto.getYaw(), 0);
        teto.setVelocity(Vec3d.ZERO);
        teto.fallDistance = 0;
        teto.velocityDirty = true;
        anchor = null;
    }

    static boolean safe(TetoEntity teto, BlockPos feet) {
        var world = teto.getEntityWorld();
        if (!world.isChunkLoaded(feet) || !world.getWorldBorder().contains(feet) || world.isOutOfHeightLimit(feet.up())) return false;
        var floor = world.getBlockState(feet.down());
        if (!floor.isSolidBlock(world, feet.down()) || TetoFluidEscapeGoal.hazardous(floor)
                || !floor.getFluidState().isEmpty() || !world.getBlockState(feet).isAir() || !world.getBlockState(feet.up()).isAir()) return false;
        var box = teto.getBoundingBox().offset(feet.toBottomCenterPos().subtract(teto.getEntityPos()));
        return world.isSpaceEmpty(teto, box);
    }
}
