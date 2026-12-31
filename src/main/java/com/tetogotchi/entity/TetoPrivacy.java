package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import net.minecraft.world.rule.GameRules;

import java.util.HashSet;
import java.util.Set;

/** Temporary, server-only route. Never trust a saved position, door or sight line. */
final class TetoPrivacy {
    enum Result { MOVING, READY, BLOCKED }
    private enum Step { FIND, ENTER, SHUT, HIDE, CHECK, LEAVE, RESTORE }
    private static final int GLANCE = 20, PULL = 18;
    private static final double[] HEIGHTS = {1.04, 0.9, 0.5, 0.03};
    private final TetoEntity teto;
    private Step step;
    private BlockPos goal;
    private Door door;
    private boolean passedOpenDoor, shutByTeto;

    TetoPrivacy(TetoEntity teto) { this.teto = teto; }

    BlockPos entryDoor() { return door == null ? null : door.pos(); }
    boolean closedEntry() { return shutByTeto && door != null; }
    Direction inward() { return door == null ? null : door.inward(); }

    void reset() {
        step = Step.FIND;
        goal = null;
        door = null;
        passedOpenDoor = shutByTeto = false;
    }

    void start() {
        reset();
        teto.setVisualAction(TetoAction.LOOK_AROUND, GLANCE);
    }

    // A closed oak door still has windows. Only solid panels can screen a ray, and only
    // where the thin panel actually intersects it. Unknown door textures are conservative.
    private static boolean solidPanel(BlockState state) {
        return state.isOf(Blocks.SPRUCE_DOOR) || state.isOf(Blocks.DARK_OAK_DOOR) || state.isOf(Blocks.BIRCH_DOOR)
                || state.isOf(Blocks.CRIMSON_DOOR) || state.isOf(Blocks.WARPED_DOOR) || state.isOf(Blocks.MANGROVE_DOOR)
                || state.isOf(Blocks.PALE_OAK_DOOR);
    }

    private static boolean screened(World world, Vec3d point, Vec3d eye, boolean planning) {
        // Walk from the subject outwards: distant observers must not cause chunk loads.
        return BlockView.raycast(point, eye, world, (w, pos) -> {
            if (!w.isPosLoaded(pos)) return false;
            var state = w.getBlockState(pos);
            if (state.isOpaqueFullCube()) return true;
            if (state.getBlock() instanceof DoorBlock && solidPanel(state) && (!state.get(DoorBlock.OPEN) || planning && !state.get(DoorBlock.POWERED))
                    && state.with(DoorBlock.OPEN, false).getCollisionShape(w, pos).raycast(point, eye, pos) != null) return true;
            return null;
        }, w -> false);
    }

    private static boolean hidden(PlayerEntity viewer, Box body, boolean planning) {
        return hidden(viewer.getEntityWorld(), viewer.getEyePos(), body, planning);
    }

    boolean screenedFrom(Vec3d eye) {
        return hidden(teto.getEntityWorld(), eye, teto.getBoundingBox(), false);
    }

    private static boolean hidden(World world, Vec3d eye, Box body, boolean planning) {
        if (!screened(world, body.getCenter(), eye, planning)) return false;
        // Allow for arms, hair and turning outside the standing collision box.
        var outline = body.expand(0.16, 0, 0.16);
        for (double height : HEIGHTS) {
            double y = body.minY + height * body.getLengthY();
            if (height != 0.5 && !screened(world, body.getCenter().withAxis(Direction.Axis.Y, y), eye, planning)) return false;
            for (int i = 0; i < 4; i++) {
                var point = new Vec3d((i & 1) == 0 ? outline.minX : outline.maxX, y, i < 2 ? outline.minZ : outline.maxZ);
                if (!screened(world, point, eye, planning)) return false;
            }
        }
        return true;
    }

    boolean visibleTo(ServerPlayerEntity owner) { return !hidden(owner, teto.getBoundingBox(), false); }

    private boolean covered(ServerPlayerEntity owner, Box box, boolean planning) {
        if (!hidden(owner, box, planning)) return false;
        var world = owner.getEntityWorld();
        double range = world.getServer().adjustTrackingDistance(teto.getType().getMaxTrackDistance() * 16);
        for (var other : world.getPlayers()) {
            if (other == owner || !other.isAlive() || other.isSpectator()) continue;
            if (other.getEntityPos().subtract(box.getCenter()).horizontalLengthSquared() <= range * range
                    && !hidden(other, box, planning)) return false;
        }
        return true;
    }

    private boolean fits(Box box) {
        var world = teto.getEntityWorld();
        if (!world.getWorldBorder().contains(box)) return false;
        var body = box.contract(0.001);
        for (var pos : BlockPos.iterate(body)) {
            if (!world.isPosLoaded(pos) || !world.getBlockState(pos).isAir()) return false;
            if (pos.getY() > body.minY) continue;
            var floor = pos.down();
            var state = world.getBlockState(floor);
            if (!state.isSideSolidFullSquare(world, floor, Direction.UP) || !state.getFluidState().isEmpty()
                    || TetoFluidEscapeGoal.hazardous(state)) return false;
        }
        return world.isSpaceEmpty(teto, body);
    }

    boolean privateHere(ServerPlayerEntity owner) {
        var box = teto.getBoundingBox();
        return teto.isOnGround() && fits(box) && covered(owner, box, false);
    }

    private boolean find(ServerPlayerEntity owner, BlockPos center, boolean bedroom) {
        // One multi-target search per area, first beside the designated bed and then locally.
        var world = owner.getEntityWorld();
        int radius = bedroom ? 2 : 8;
        var targets = new HashSet<BlockPos>();
        for (var pos : BlockPos.iterateOutwards(center, radius, bedroom ? 0 : 1, radius)) {
            var feet = pos.toBottomCenterPos();
            double distance = owner.squaredDistanceTo(feet);
            if (distance < 16 || distance > 23 * 23) continue;
            var box = teto.getBoundingBox().offset(feet.subtract(teto.getEntityPos()));
            if (!fits(box) || !covered(owner, box, true)) continue;
            // A bed against an outside wall should not send her to the far side of it.
            if (bedroom && world.raycast(new RaycastContext(pos.up().toCenterPos(), center.up().toCenterPos(),
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, teto)).getType() != HitResult.Type.MISS) continue;
            targets.add(pos.toImmutable());
            if (targets.size() == 32) break;
        }
        if (targets.isEmpty()) return false;
        var path = pathTo(targets);
        if (path == null) return false;
        Door passage = null;
        for (int i = 0; i < path.getLength(); i++) {
            var pos = path.getNodePos(i);
            var state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof DoorBlock)) continue;
            if (passage != null || i == 0 || i + 1 == path.getLength()) return false;
            var side = state.get(DoorBlock.FACING);
            if (path.getNodePos(i - 1).equals(pos.offset(side))) side = side.getOpposite();
            if (!path.getNodePos(i - 1).equals(pos.offset(side.getOpposite()))
                    || !path.getNodePos(i + 1).equals(pos.offset(side))) return false;
            passage = new Door(pos, side, state);
            if (!passage.usable(owner)) return false;
            if (!fits(teto.getBoundingBox().offset(passage.landing(true).toBottomCenterPos().subtract(teto.getEntityPos())))) return false;
        }
        goal = path.getTarget();
        door = passage;
        step = door == null ? Step.HIDE : Step.ENTER;
        return goal.equals(teto.getBlockPos()) || teto.getNavigation().startMovingAlong(path, 1.05);
    }

    private Path pathTo(Set<BlockPos> targets) {
        var nav = teto.getNavigation();
        boolean doors = nav.getNodeMaker().canOpenDoors();
        Path path;
        try {
            nav.setCanOpenDoors(true);
            path = nav.findPathTo(targets, 0);
        } finally {
            nav.setCanOpenDoors(doors);
        }
        if (path == null || !path.reachesTarget()) return null;
        var world = teto.getEntityWorld();
        for (int i = 0; i < path.getLength(); i++) {
            var pos = path.getNodePos(i);
            if (!world.isPosLoaded(pos) || !world.getWorldBorder().contains(pos)
                    || i > 0 && Math.abs(pos.getY() - path.getNode(i - 1).y) > 1) return null;
            switch (path.getNode(i).type) {
                case OPEN, WALKABLE, WALKABLE_DOOR, DOOR_OPEN -> { }
                default -> { return null; }
            }
            for (int dy = -1; dy <= 1; dy++) {
                var block = world.getBlockState(pos.up(dy));
                if (!block.getFluidState().isEmpty() || TetoFluidEscapeGoal.hazardous(block)) return null;
            }
        }
        return path;
    }

    private record Door(BlockPos pos, Direction inward, BlockState original) {
        BlockPos landing(boolean entering) { return pos.offset(entering ? inward : inward.getOpposite()); }

        boolean usable(ServerPlayerEntity owner) {
            var world = owner.getEntityWorld();
            if (!world.isPosLoaded(pos) || !owner.getAbilities().allowModifyWorld
                    || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING)
                    || !world.canEntityModifyAt(owner, pos) || !world.canEntityModifyAt(owner, pos.up())) return false;
            var state = world.getBlockState(pos);
            return state.isIn(BlockTags.WOODEN_DOORS) && DoorBlock.canOpenByHand(state)
                    && state.get(DoorBlock.HALF) == DoubleBlockHalf.LOWER && !state.get(DoorBlock.POWERED)
                    && original.with(DoorBlock.OPEN, state.get(DoorBlock.OPEN)) == state
                    && world.getBlockState(pos.up()) == state.with(DoorBlock.HALF, DoubleBlockHalf.UPPER)
                    && !world.isReceivingRedstonePower(pos) && !world.isReceivingRedstonePower(pos.up());
        }

        boolean clear(TetoEntity teto, ServerPlayerEntity owner) {
            var world = owner.getEntityWorld();
            var passage = new Box(pos).stretch(0, 1, 0);
            if (!world.getOtherEntities(teto, passage.expand(0.75, 0, 0.75)).isEmpty()) return false;
            for (var player : world.getPlayers()) {
                if (!player.isSpectator() && passage.expand(1, 0, 1).intersects(player.getBoundingBox().stretch(player.getVelocity().multiply(4)))) return false;
            }
            return true;
        }

        boolean turn(TetoEntity teto, ServerPlayerEntity owner, boolean open) {
            if (teto.squaredDistanceTo(pos.toBottomCenterPos()) > 5.76 || !usable(owner)
                    || new Box(pos).stretch(0, 1, 0).intersects(teto.getBoundingBox()) || !clear(teto, owner)) return false;
            var world = owner.getEntityWorld();
            var state = world.getBlockState(pos);
            if (state.get(DoorBlock.OPEN) == open) return false;
            var handle = state.getCollisionShape(world, pos).getBoundingBox().offset(pos.up()).getCenter();
            var hit = world.raycast(new RaycastContext(teto.getEyePos(), handle, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, teto));
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos.up())) return false;
            ((DoorBlock) state.getBlock()).setOpen(teto, world, state, pos, open);
            return world.getBlockState(pos) == state.with(DoorBlock.OPEN, open) && usable(owner);
        }
    }

    private Result cross(ServerPlayerEntity owner, boolean entering) {
        if (!door.usable(owner)) return Result.BLOCKED;
        var pos = door.pos();
        var nav = teto.getNavigation();
        var landing = door.landing(entering).toBottomCenterPos();
        if (teto.squaredDistanceTo(pos.toBottomCenterPos()) <= 4) {
            if (!door.clear(teto, owner)) return Result.BLOCKED;
            if (!owner.getEntityWorld().getBlockState(pos).get(DoorBlock.OPEN)) {
                // Do not fight someone who deliberately closed it during the crossing.
                if (passedOpenDoor || entering && door.original().get(DoorBlock.OPEN)) return Result.BLOCKED;
                // The lower half notifies navigation before the upper half has opened.
                // Keep the validated path off the navigator during that intermediate state.
                var path = nav.getCurrentPath();
                nav.stop();
                if (path == null || !path.reachesTarget() || !door.turn(teto, owner, true)
                        || !nav.startMovingAlong(path, 1.05)) return Result.BLOCKED;
            }
            passedOpenDoor = true;
        }
        if (teto.squaredDistanceTo(landing) > 0.12) {
            if (!nav.isIdle()) return Result.MOVING;
            return center(landing);
        }
        nav.stop();
        passedOpenDoor = false;
        if (!entering && door.original().get(DoorBlock.OPEN)) return Result.READY;
        step = entering ? Step.SHUT : Step.RESTORE;
        teto.setVisualAction(TetoAction.SHUT_DOOR, PULL);
        return Result.MOVING;
    }

    private Result shut(ServerPlayerEntity owner) {
        var pos = door.pos();
        teto.getLookControl().lookAt(pos.getX() + 0.5, pos.getY() + 1.35, pos.getZ() + 0.5, 50, 25);
        if (teto.visualAction() != TetoAction.SHUT_DOOR || !teto.isOnGround() || !door.usable(owner)) return Result.BLOCKED;
        if (teto.actionTicks() == PULL / 2) {
            if (!door.turn(teto, owner, false)) return Result.BLOCKED;
            shutByTeto = true;
        }
        if (teto.actionTicks() > 0) return Result.MOVING;
        return owner.getEntityWorld().getBlockState(pos).get(DoorBlock.OPEN) ? Result.BLOCKED : Result.READY;
    }

    // Vanilla navigation stops up to 0.45 blocks short; move the last fraction normally.
    private Result center(Vec3d spot) {
        if (teto.squaredDistanceTo(spot) > 0.81) return Result.BLOCKED;
        teto.getMoveControl().moveTo(spot.x, spot.y, spot.z, 0.55);
        return Result.MOVING;
    }

    // Quarrels require a real threshold, not the complete visual cover needed for changing clothes.
    // Walk just past the door; going straight to a bed can take us out of reach of the handle.
    Result seekRoom(ServerPlayerEntity owner, TetoRoom room) {
        if (step == Step.FIND) {
            var entry = room.entrance();
            if (entry == null) return seekShelter(owner, room);
            door = new Door(entry.pos(), entry.inward(), owner.getEntityWorld().getBlockState(entry.pos()));
            if (!door.usable(owner)) return Result.BLOCKED;
            goal = door.landing(true);
            var feet = goal.toBottomCenterPos();
            if (!fits(teto.getBoundingBox().offset(feet.subtract(teto.getEntityPos())))) return Result.BLOCKED;
            boolean within = room.contains(teto.getEntityPos());
            if (within && !door.original().get(DoorBlock.OPEN)) {
                shutByTeto = true;
                return Result.READY;
            }
            if (teto.squaredDistanceTo(feet) > .12) {
                var path = pathTo(Set.of(goal));
                if (path == null) return Result.BLOCKED;
                boolean crossed = false;
                for (int i = 0; i < path.getLength(); i++) {
                    var pos = path.getNodePos(i);
                    if (!(owner.getEntityWorld().getBlockState(pos).getBlock() instanceof DoorBlock)) continue;
                    if (!door.pos().equals(pos) || within || crossed) return Result.BLOCKED;
                    crossed = true;
                }
                if (!within && !crossed || !teto.getNavigation().startMovingAlong(path, 1.05)) return Result.BLOCKED;
            }
            step = Step.ENTER;
        }
        if (step == Step.ENTER) return cross(owner, true);
        if (step == Step.SHUT) return shut(owner);
        return approachShelter();
    }

    private Result seekShelter(ServerPlayerEntity owner, TetoRoom room) {
        // Prefer cover. On an open plain, put real distance between the two instead.
        var secluded = new HashSet<BlockPos>();
        var distant = new HashSet<BlockPos>();
        for (var pos : BlockPos.iterateOutwards(teto.getBlockPos(), 8, 1, 8)) {
            var feet = pos.toBottomCenterPos();
            double distance = owner.squaredDistanceTo(feet);
            if (distance < 16 || distance > 100 || room.nearSharedBed(pos)) continue;
            var box = teto.getBoundingBox().offset(feet.subtract(teto.getEntityPos()));
            if (!fits(box)) continue;
            if (hidden(owner, box, false)) secluded.add(pos.toImmutable());
            else if (distance >= 36 && distant.size() < 32) distant.add(pos.toImmutable());
            if (secluded.size() == 24) break;
        }
        var resume = goal != null && (secluded.contains(goal) || distant.contains(goal)) ? Set.of(goal) : Set.<BlockPos>of();
        for (var options : java.util.List.of(resume, secluded, distant)) {
            if (options.isEmpty()) continue;
            var path = pathTo(options);
            if (path == null) continue;
            boolean throughDoor = false;
            for (int i = 0; i < path.getLength(); i++) {
                if (owner.getEntityWorld().getBlockState(path.getNodePos(i)).getBlock() instanceof DoorBlock) {
                    throughDoor = true;
                    break;
                }
            }
            if (throughDoor) continue;
            goal = path.getTarget();
            if (!goal.equals(teto.getBlockPos()) && !teto.getNavigation().startMovingAlong(path, 1.0)) continue;
            step = Step.HIDE;
            return approachShelter();
        }
        return Result.BLOCKED;
    }

    private Result approachShelter() {
        if (!teto.getNavigation().isIdle() || !teto.isOnGround()) return Result.MOVING;
        var feet = goal.toBottomCenterPos();
        return teto.squaredDistanceTo(feet) > .12 ? center(feet) : Result.READY;
    }

    void writeRoute(WriteView view) {
        if (step != null) view.putString("HurtStep", step.name());
        if (goal != null) view.put("HurtGoal", BlockPos.CODEC, goal);
        if (teto.visualAction() == TetoAction.SHUT_DOOR || teto.visualAction() == TetoAction.LOOK_AROUND) {
            view.putInt("HurtRouteLeft", teto.actionTicks());
            view.putBoolean("HurtPull", teto.visualAction() == TetoAction.SHUT_DOOR);
        }
    }

    void readRoute(ReadView view, TetoRoom room, boolean moving) {
        reset();
        boolean pull = view.getBoolean("HurtPull", false);
        int left = Math.clamp(view.getInt("HurtRouteLeft", 0), 0, pull ? PULL : GLANCE);
        if (left > 0 && (moving || pull && room.entrance() != null)) {
            teto.setVisualAction(pull ? TetoAction.SHUT_DOOR : TetoAction.LOOK_AROUND, pull ? PULL : GLANCE);
            teto.getDataTracker().set(TetoEntity.ACTION_TICKS, left);
        }
        if (moving && room.entrance() == null && view.getString("HurtStep", "").equals(Step.HIDE.name())) {
            goal = view.read("HurtGoal", BlockPos.CODEC).orElse(null);
        }
        // Navigation paths may have become unsafe while unloaded. Replan at the saved
        // time budget; resume an in-progress pull only at the original, still open door.
        if (!moving || !pull || left <= PULL / 2 || room.entrance() == null
                || !view.getString("HurtStep", "").equals(Step.SHUT.name())) return;
        var entry = room.entrance();
        var state = teto.getEntityWorld().getBlockState(entry.pos());
        if (!(state.getBlock() instanceof DoorBlock) || !state.get(DoorBlock.OPEN)) return;
        door = new Door(entry.pos(), entry.inward(), state);
        goal = door.landing(true);
        step = Step.SHUT;
    }

    Result seek(ServerPlayerEntity owner) {
        var nav = teto.getNavigation();
        if (step == Step.FIND) {
            var bed = teto.home.destination(false);
            if (!(bed != null && bed.isWithinDistance(teto.getEntityPos(), 23) && find(owner, bed, true))
                    && !find(owner, teto.getBlockPos(), false)) return Result.BLOCKED;
        }
        if (step == Step.ENTER) return cross(owner, true);
        if (step == Step.SHUT) {
            var result = shut(owner);
            if (result != Result.READY) return result;
            step = Step.HIDE;
            if (!goal.equals(teto.getBlockPos())) {
                var path = pathTo(Set.of(goal));
                if (path == null || !nav.startMovingAlong(path, 1.0)) return Result.BLOCKED;
            }
        }
        if (!nav.isIdle()) return Result.MOVING;
        if (!teto.isOnGround()) return Result.MOVING;
        if (step == Step.HIDE) {
            var feet = goal.toBottomCenterPos();
            if (teto.squaredDistanceTo(feet) > 0.025) return center(feet);
            step = Step.CHECK;
            teto.setVisualAction(TetoAction.LOOK_AROUND, GLANCE);
        }
        if (teto.squaredDistanceTo(owner) < 16 || !privateHere(owner)) return Result.BLOCKED;
        return teto.actionTicks() > 0 ? Result.MOVING : Result.READY;
    }

    void leaveOpenIfSafe(ServerPlayerEntity owner) {
        if (shutByTeto && door.original().get(DoorBlock.OPEN)) door.turn(teto, owner, true);
    }

    /** Go back through our own door; never chase a player by opening arbitrary doors. */
    boolean walkOut(ServerPlayerEntity owner) {
        if (door == null) return false;
        if (step == Step.CHECK) {
            var outside = door.landing(false);
            if (owner.squaredDistanceTo(outside.toBottomCenterPos()) >= owner.squaredDistanceTo(door.landing(true).toBottomCenterPos())) {
                reset();
                return false;
            }
            var path = pathTo(Set.of(outside));
            if (path == null || !teto.getNavigation().startMovingAlong(path, 1.05)) {
                reset();
                return false;
            }
            step = Step.LEAVE;
        }
        var result = step == Step.LEAVE ? cross(owner, false) : shut(owner);
        if (result == Result.MOVING) return true;
        if (result == Result.BLOCKED) {
            teto.getNavigation().stop();
            if (teto.visualAction() == TetoAction.SHUT_DOOR) teto.clearVisualAction();
        }
        reset();
        return false;
    }
}
