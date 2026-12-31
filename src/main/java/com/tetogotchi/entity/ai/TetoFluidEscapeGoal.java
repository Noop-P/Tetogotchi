package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/** Follow connected surface cells through the jump and dry landing; seek water if still burning. */
public final class TetoFluidEscapeGoal extends Goal {
    private static final int WATER_SEARCH_RADIUS = 6;
    private static final int MAX_CELLS = 96;

    private final TetoEntity teto;
    private int recalcTicks;
    private final ArrayDeque<Vec3d> route = new ArrayDeque<>();
    private boolean landing;
    private int airborneTicks;
    private int jumpDelay;
    private boolean lavaMode;
    private Vec3d fireDirection;

    public TetoFluidEscapeGoal(TetoEntity teto) {
        this.teto = teto;
        this.setControls(EnumSet.of(Goal.Control.MOVE, Goal.Control.JUMP, Goal.Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return independent() && needsRescue(teto);
    }

    public static boolean needsRescue(TetoEntity teto) {
        return teto.isInLava() || teto.isOnFire() || teto.getFireTicks() > 0
                || teto.isTouchingWater() && teto.getAir() <= 60;
    }

    private boolean independent() {
        return !teto.isSleeping() && !teto.isBoosting() && !teto.isFlightMode() && !teto.hasPassengers()
                && !teto.hasVehicle();
    }

    private boolean wet() {
        return teto.isTouchingWater() || teto.isInLava();
    }

    private boolean burning() {
        return teto.isOnFire() || teto.getFireTicks() > 0;
    }

    @Override
    public boolean shouldContinue() {
        if (teto.isTouchingWater() && !needsRescue(teto)) return false;
        return independent() && (wet() || burning() || airborneTicks < 24 && (!teto.isOnGround()
                || landing && !route.isEmpty() && horizontalDistance(route.getLast()) > 0.16));
    }

    @Override
    public void start() {
        this.lavaMode = teto.isInLava();
        fireDirection = null;
        this.recalcTicks = 0;
        airborneTicks = jumpDelay = 0;
        teto.getNavigation().stop();
        if (this.teto.getTarget() != null) {
            this.teto.setTarget(null);
        }
        this.teto.setEscapingFluid(true);
        this.teto.requestFluidChat(this.lavaMode ? "lava_fear" : burning() ? "fire_fear" : "water_fear");
    }

    @Override
    public void stop() {
        this.teto.setEscapingFluid(false);
        this.teto.getNavigation().stop();
        this.teto.setSprinting(false);
        route.clear();
        landing = false;
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        boolean inFluid = wet();
        if (inFluid) {
            airborneTicks = 0;
            if (teto.isTouchingWater() && burning()) teto.setFireTicks(0);
            if (teto.isTouchingWater() && !needsRescue(teto)) return;
            if (lavaMode != teto.isInLava() || !teto.getNavigation().isIdle()) {
                lavaMode = teto.isInLava();
                teto.getNavigation().stop();
                recalcTicks = 0;
            }
        } else if (burning() && !landing || ++airborneTicks >= 24 || teto.isOnGround()
                && (!landing || route.isEmpty() || horizontalDistance(route.getLast()) <= 0.16)) {
            route.clear();
            landing = false;
            if (burning() && (lavaMode || --recalcTicks <= 0)) {
                lavaMode = false;
                recalcTicks = 10;
                fleeFire(teto.getEntityWorld(), teto.getBlockPos());
            }
            return;
        }

        if (jumpDelay > 0) jumpDelay--;
        BlockPos pos = teto.getBlockPos();
        World world = teto.getEntityWorld();
        boolean submerged = inFluid && !world.getFluidState(pos.up()).isEmpty();
        if (inFluid && !submerged && --recalcTicks <= 0) {
            findShore(world, pos);
            recalcTicks = lavaMode ? 8 : 16;
        }
        while (route.size() > 1 && horizontalDistance(route.getFirst()) < 0.12) route.removeFirst();
        Vec3d target = route.peekFirst();
        double distance = target == null ? 0 : horizontalDistance(target);
        double speed = Math.min(distance, lavaMode ? 0.32 : 0.24);
        double scale = distance < 0.001 ? 0 : speed / distance;
        double vy = teto.getVelocity().y;
        if (inFluid) {
            double surface = pos.getY() + world.getFluidState(pos).getHeight(world, pos);
            double lift = lavaMode ? 0.36 : 0.26;
            if (submerged) vy = lift;
            else if (jumpDelay == 0) {
                vy = Math.min(lift, surface - 0.12 - teto.getY());
                if (landing && route.size() == 1 && distance <= 1.1 && target.y > teto.getY()
                        && target.y - teto.getY() <= 1.26) {
                    vy = target.y - teto.getY() > 0.75 ? 0.5 : 0.34;
                    jumpDelay = 8;
                }
            }
        }
        double dx = target == null ? 0 : (target.x - teto.getX()) * scale;
        double dz = target == null ? 0 : (target.z - teto.getZ()) * scale;
        teto.setVelocity(dx, vy, dz);
        if (target != null) teto.getLookControl().lookAt(target.x, target.y + 1, target.z);
    }

    private double horizontalDistance(Vec3d pos) {
        return Math.hypot(pos.x - teto.getX(), pos.z - teto.getZ());
    }

    private record Step(BlockPos pos, Step previous) { }

    // Search only connected surface cells and retain every turn, including the last swim before the jump.
    private void findShore(World world, BlockPos origin) {
        route.clear();
        landing = false;
        ArrayDeque<Step> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        queue.add(new Step(origin, null));
        visited.add(origin);
        Step last = null;
        for (int remaining = MAX_CELLS; remaining > 0 && !queue.isEmpty(); remaining--) {
            last = queue.removeFirst();
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos next = last.pos.offset(direction);
                if (!visited.add(next) || !world.isChunkLoaded(next)) continue;
                if (world.getFluidState(next).isIn(lavaMode ? FluidTags.LAVA : FluidTags.WATER)) {
                    if (world.isSpaceEmpty(teto, body(next, next.getY() + 0.5))) queue.add(new Step(next, last));
                    continue;
                }
                Vec3d bank = landingAt(world, next);
                if (bank == null || !world.isSpaceEmpty(teto, body(last.pos, bank.y))) continue;
                route.add(bank);
                landing = true;
                if (!lavaMode) teto.requestFluidChat("water_escape");
                addSteps(last);
                return;
            }
        }
        // A large lake may fill the local search budget before we see land. Probe four straight
        // channels instead of increasing the flood-fill radius quadratically.
        if (!queue.isEmpty()) {
            Step best = null;
            Vec3d shore = null;
            int limit = 20;
            for (Direction direction : Direction.Type.HORIZONTAL) {
                Step step = new Step(origin, null);
                for (int distance = 1; distance <= limit; distance++) {
                    BlockPos next = step.pos.offset(direction);
                    if (!world.isChunkLoaded(next)) break;
                    if (!world.getFluidState(next).isIn(lavaMode ? FluidTags.LAVA : FluidTags.WATER)) {
                        Vec3d bank = landingAt(world, next);
                        if (bank != null && world.isSpaceEmpty(teto, body(step.pos, bank.y))) {
                            best = step;
                            shore = bank;
                            limit = distance - 1;
                        }
                        break;
                    }
                    if (!world.isSpaceEmpty(teto, body(next, next.getY() + 0.5))) break;
                    step = new Step(next, step);
                }
            }
            if (shore != null) {
                landing = true;
                route.add(shore);
                addSteps(best);
            } else addSteps(last);
        }
    }

    private void addSteps(Step step) {
        for (; step.previous != null; step = step.previous) route.addFirst(step.pos.toCenterPos());
    }

    private Box body(BlockPos pos, double y) {
        return teto.getBoundingBox().offset(pos.getX() + 0.5 - teto.getX(), y - teto.getY(), pos.getZ() + 0.5 - teto.getZ());
    }

    @Nullable
    private Vec3d landingAt(World world, BlockPos cell) {
        for (int dy = -1; dy <= 1; dy++) {
            BlockPos floor = cell.up(dy);
            BlockState state = world.getBlockState(floor);
            if (!state.getFluidState().isEmpty() || hazardous(state)) return null;
            VoxelShape shape = state.getCollisionShape(world, floor);
            if (shape.isEmpty()) continue;
            double top = shape.getMax(Direction.Axis.Y);
            if (top > 1 || top < 0.5) continue;
            double y = floor.getY() + top;
            Box box = body(cell, y);
            if (!world.isSpaceEmpty(teto, box)) continue;
            for (BlockPos part : BlockPos.iterate(box.contract(0.001))) {
                BlockState block = world.getBlockState(part);
                if (!block.getFluidState().isEmpty() || hazardous(block)) return null;
            }
            return new Vec3d(cell.getX() + 0.5, y, cell.getZ() + 0.5);
        }
        return null;
    }

    public static boolean hazardous(BlockState state) {
        return state.getFluidState().isIn(FluidTags.LAVA) || state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE)
                || state.isOf(Blocks.MAGMA_BLOCK) || state.isOf(Blocks.CACTUS) || state.isOf(Blocks.POWDER_SNOW)
                || state.isOf(Blocks.CAMPFIRE) || state.isOf(Blocks.SOUL_CAMPFIRE) || state.isOf(Blocks.SWEET_BERRY_BUSH);
    }

    private void fleeFire(World world, BlockPos origin) {
        teto.setSprinting(true);
        var water = findWater(world, origin);
        if (water.isPresent()) {
            var pos = water.get();
            if (teto.getNavigation().startMovingTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 1.5)) return;
        }
        for (BlockPos pos : BlockPos.iterateOutwards(origin, 4, 1, 4)) {
            if (!world.isChunkLoaded(pos) || !hazardous(world.getBlockState(pos))) continue;
            Vec3d away = new Vec3d(origin.getX() - pos.getX(), 0, origin.getZ() - pos.getZ());
            if (away.lengthSquared() == 0) continue;
            fireDirection = away.normalize();
            break;
        }
        if (fireDirection == null) fireDirection = Vec3d.fromPolar(0, teto.getYaw());
        TetoFleeGoal.retreat(teto, fireDirection, 1.5);
    }

    private Optional<BlockPos> findWater(World world, BlockPos origin) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos candidate : BlockPos.iterateOutwards(origin, WATER_SEARCH_RADIUS, 1, WATER_SEARCH_RADIUS)) {
            if (!world.isChunkLoaded(candidate) || !world.getBlockState(candidate).isOf(Blocks.WATER)
                    || !world.getBlockState(candidate.up()).isAir()) {
                continue;
            }
            double distance = candidate.getSquaredDistance(origin);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate.toImmutable();
            }
        }
        return Optional.ofNullable(best);
    }
}
