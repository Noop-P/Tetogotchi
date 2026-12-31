package com.tetogotchi.entity;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.ActionResult;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.event.BlockPositionSource;
import net.minecraft.world.event.GameEvent;
import net.minecraft.world.event.listener.EntityGameEventHandler;
import net.minecraft.world.event.listener.GameEventListener;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The private bed identifies the room. A hole made after closing the door cannot enlarge it. */
final class TetoRoom implements GameEventListener {
    record Entrance(BlockPos pos, Direction inward) {}
    enum Missing { NEVER, OWNER, BLAST, UNKNOWN }
    private static final int LIMIT = 144, RADIUS = 10;
    private final TetoEntity teto;
    private final Set<BlockPos> floor = new HashSet<>();
    private BlockPos bed, shared, watched, shelter;
    private Entrance entrance;
    private Missing missing;
    private long explosion = -1;
    private EntityGameEventHandler<TetoRoom> listener;

    TetoRoom(TetoEntity teto) { this.teto = teto; }

    static void register() {
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            var pos = hit.getBlockPos();
            var state = world.getBlockState(pos);
            if (player.isSpectator() || !(state.getBlock() instanceof DoorBlock) || state.get(DoorBlock.OPEN)) return ActionResult.PASS;
            var lower = lower(pos, state);
            if (world.isClient()) {
                // SUCCESS suppresses vanilla prediction, but Fabric still sends the actual use packet.
                for (var pet : world.getEntitiesByClass(TetoEntity.class, new Box(lower).expand(RADIUS + 2),
                        e -> e.isAlive() && e.isOwner(player) && e.getDataTracker().get(TetoEntity.LOCKED_DOOR).filter(lower::equals).isPresent())) {
                    if (opposite(pet, player, lower)) return ActionResult.SUCCESS;
                }
            } else if (player instanceof ServerPlayerEntity owner) {
                var pet = TetoCompanionManager.loaded(owner);
                if (pet != null && pet.solitude.blocks(owner, pos)) {
                    pet.solitude.askForSpace(owner);
                    return ActionResult.FAIL;
                }
            }
            return ActionResult.PASS;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (!(state.getBlock() instanceof DoorBlock) || !(player instanceof ServerPlayerEntity owner)) return;
            var pet = TetoCompanionManager.loaded(owner);
            if (pet == null || pet.getEntityWorld() != world || !pet.isOwner(owner)) return;
            var room = pet.solitude.room;
            if (lower(pos, state).equals(room.watched)) room.missing = Missing.OWNER;
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof TetoEntity pet) pet.solitude.room.unlisten(world);
        });
    }

    private static BlockPos lower(BlockPos pos, BlockState state) {
        return state.get(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.down() : pos;
    }

    private static boolean shut(World world, BlockPos pos) {
        if (!world.isPosLoaded(pos)) return false;
        var state = world.getBlockState(pos);
        return state.getBlock() instanceof DoorBlock && state.isIn(BlockTags.WOODEN_DOORS)
                && state.get(DoorBlock.HALF) == DoubleBlockHalf.LOWER && !state.get(DoorBlock.OPEN)
                && !state.get(DoorBlock.POWERED) && !world.isReceivingRedstonePower(pos) && !world.isReceivingRedstonePower(pos.up())
                && world.getBlockState(pos.up()) == state.with(DoorBlock.HALF, DoubleBlockHalf.UPPER);
    }

    // The panel occupies 3/16 of the block on one side. Either side can be the room.
    private static double side(World world, BlockPos pos, Vec3d point, Direction normal) {
        var state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof DoorBlock)) return 0;
        var shape = state.with(DoorBlock.OPEN, false).getCollisionShape(world, pos);
        if (shape.isEmpty()) return 0;
        return point.subtract(shape.getBoundingBox().offset(pos).getCenter()).dotProduct(normal.getDoubleVector());
    }

    private static boolean opposite(TetoEntity pet, PlayerEntity owner, BlockPos pos) {
        var world = pet.getEntityWorld();
        if (!shut(world, pos)) return false;
        var normal = world.getBlockState(pos).get(DoorBlock.FACING);
        return side(world, pos, pet.getEntityPos(), normal) * side(world, pos, owner.getEntityPos(), normal) < 0;
    }

    boolean blocks(ServerPlayerEntity owner, BlockPos pos) {
        var state = owner.getEntityWorld().getBlockState(pos);
        return entrance != null && state.getBlock() instanceof DoorBlock && lower(pos, state).equals(entrance.pos())
                && valid() && opposite(teto, owner, entrance.pos());
    }

    void sync(boolean locked) {
        var pos = locked && entrance != null ? Optional.of(entrance.pos()) : Optional.<BlockPos>empty();
        teto.getDataTracker().set(TetoEntity.LOCKED_DOOR, pos);
    }

    boolean valid() {
        if (entrance == null) return false;
        var world = teto.getEntityWorld();
        var pos = entrance.pos();
        return teto.squaredDistanceTo(pos.toCenterPos()) <= (RADIUS + 1) * (RADIUS + 1) && shut(world, pos)
                && world.getBlockState(pos).get(DoorBlock.FACING).getAxis() == entrance.inward().getAxis()
                && side(world, pos, teto.getEntityPos(), entrance.inward()) > 0 && contains(teto.getEntityPos());
    }

    boolean open() {
        if (entrance == null || !teto.getEntityWorld().isPosLoaded(entrance.pos())) return false;
        var state = teto.getEntityWorld().getBlockState(entrance.pos());
        return state.getBlock() instanceof DoorBlock && state.get(DoorBlock.OPEN) && !state.get(DoorBlock.POWERED)
                && state.get(DoorBlock.FACING).getAxis() == entrance.inward().getAxis() && contains(teto.getEntityPos());
    }

    boolean contains(Vec3d feet) {
        if (shelter != null) return Math.abs(feet.y - shelter.getY()) < 1.9 && shelter.toBottomCenterPos().squaredDistanceTo(feet) < 6.25;
        if (entrance == null || feet.y < entrance.pos().getY() - .35 || feet.y >= entrance.pos().getY() + 2) return false;
        var cell = BlockPos.ofFloored(feet).withY(entrance.pos().getY());
        if (cell.equals(entrance.pos())) return side(teto.getEntityWorld(), cell, feet, entrance.inward()) > 0;
        return floor.contains(cell);
    }

    boolean inside(ServerPlayerEntity owner) {
        return contains(owner.getEntityPos()) && (shelter == null || !nearSharedBed(owner.getBlockPos()) && teto.canSee(owner));
    }

    boolean outside(ServerPlayerEntity owner) {
        if (inside(owner) || teto.squaredDistanceTo(owner) > 100) return false;
        if (shelter != null) return teto.squaredDistanceTo(owner) >= 9;
        return valid() && entrance.pos().toCenterPos().squaredDistanceTo(owner.getEntityPos()) <= 25
                && opposite(teto, owner, entrance.pos());
    }

    void reset() {
        sync(false);
        shelter = null;
        entrance = null;
        floor.clear();
    }

    void hideHere() {
        reset();
        shelter = teto.getBlockPos().toImmutable();
    }

    boolean settled() { return shelter != null || entrance != null; }
    boolean hidden() { return shelter != null; }
    Missing missing() { return missing; }
    boolean nearSharedBed(BlockPos pos) { return shared != null && pos.getSquaredDistance(shared) < 16; }
    Entrance entrance() { return entrance; }

    // TetoHome.destination(false) can silently fall back to the shared bed. Only a
    // separate, explicitly assigned TetoRoom may be used to restrict access.
    private BlockPos assignedBed(ServerWorld world) {
        shared = null;
        if (!teto.home.defined()) return null;
        var snapshot = NbtWriteView.create(ErrorReporter.EMPTY, world.getRegistryManager());
        teto.home.write(snapshot);
        var view = NbtReadView.create(ErrorReporter.EMPTY, world.getRegistryManager(), snapshot.getNbt());
        shared = view.read("TetoHome", GlobalPos.CODEC).filter(p -> p.dimension().equals(world.getRegistryKey())).map(GlobalPos::pos).orElse(null);
        return view.read("TetoRoom", GlobalPos.CODEC).filter(p -> p.dimension().equals(world.getRegistryKey()))
                .map(GlobalPos::pos).filter(p -> p.equals(teto.home.destination(false))).orElse(null);
    }

    /** Observe the assigned door before a quarrel too, so a missing door is never blamed on a guess. */
    void observe(ServerWorld world, boolean plan) {
        if (watched != null && world.isPosLoaded(watched) && !(world.getBlockState(watched).getBlock() instanceof DoorBlock)) {
            if (missing != Missing.OWNER) missing = explosion >= 0 && world.getTime() - explosion <= 1 ? Missing.BLAST : Missing.UNKNOWN;
            unlisten(world);
            watched = null;
        }
        if (!plan && (settled() || teto.age % 100 != 0)) return;
        if (plan) entrance = null;
        var next = assignedBed(world);
        if (!java.util.Objects.equals(bed, next)) {
            unlisten(world);
            bed = next;
            watched = null;
            missing = null;
        }
        if (bed == null || !world.isPosLoaded(bed) || !bed.isWithinDistance(teto.getEntityPos(), 24)) return;
        if (!plan && watched != null && listener != null) return;
        var candidate = survey(world);
        if (candidate != null) {
            if (!candidate.pos().equals(watched) || listener == null) {
                unlisten(world);
                watched = candidate.pos();
                listener = new EntityGameEventHandler<>(this);
                listener.onEntitySetPos(world);
            }
            missing = null;
            if (plan) entrance = candidate;
        }
        if (!plan) floor.clear();
    }

    private Entrance survey(ServerWorld world) {
        floor.clear();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(bed);
        floor.add(bed);
        Entrance best = null;
        boolean enclosed = true, sawDoor = false;
        while (!queue.isEmpty()) {
            var cell = queue.remove();
            for (var dir : Direction.Type.HORIZONTAL) {
                var next = cell.offset(dir);
                if (floor.contains(next)) continue;
                if (!world.isPosLoaded(next)) { enclosed = false; continue; }
                var state = world.getBlockState(next);
                if (state.getBlock() instanceof DoorBlock) {
                    sawDoor = true;
                    if (state.get(DoorBlock.FACING).getAxis() == dir.getAxis() && state.isIn(BlockTags.WOODEN_DOORS)
                            && state.get(DoorBlock.HALF) == DoubleBlockHalf.LOWER && !state.get(DoorBlock.POWERED)
                            && (best == null || next.getSquaredDistance(bed) < best.pos().getSquaredDistance(bed))) {
                        best = new Entrance(next, dir.getOpposite());
                    }
                    continue;
                }
                if (!world.getBlockState(next.up()).getCollisionShape(world, next.up()).isEmpty()
                        || !(state.getBlock() instanceof BedBlock) && !state.getCollisionShape(world, next).isEmpty()) continue;
                if (next.equals(shared) || floor.size() >= LIMIT || next.getSquaredDistance(bed) > RADIUS * RADIUS
                        || !world.getBlockState(next.down()).isSideSolidFullSquare(world, next.down(), Direction.UP)) {
                    enclosed = false;
                    continue;
                }
                floor.add(next);
                queue.add(next);
            }
        }
        if (!sawDoor && missing == null && watched == null) missing = Missing.NEVER;
        if (!enclosed || best == null || floor.contains(best.pos().offset(best.inward().getOpposite()))) {
            floor.clear();
            return null;
        }
        return best;
    }

    @Override public BlockPositionSource getPositionSource() { return new BlockPositionSource(watched); }
    @Override public int getRange() { return 8; }
    @Override public boolean listen(ServerWorld world, RegistryEntry<GameEvent> event, GameEvent.Emitter emitter, Vec3d point) {
        if (event != GameEvent.EXPLODE || watched == null || !(world.getBlockState(watched).getBlock() instanceof DoorBlock)) return false;
        explosion = world.getTime();
        return true;
    }

    private void unlisten(ServerWorld world) {
        if (listener != null) listener.onEntityRemoval(world);
        listener = null;
        explosion = -1;
    }

    void write(WriteView view) {
        if (bed == null && !settled()) return;
        view.putString("HurtWorld", teto.getEntityWorld().getRegistryKey().getValue().toString());
        if (bed != null) view.put("HurtBed", BlockPos.CODEC, bed);
        if (shared != null) view.put("HurtShared", BlockPos.CODEC, shared);
        if (watched != null) view.put("HurtObserved", BlockPos.CODEC, watched);
        if (missing != null) view.putString("HurtMissing", missing.name());
        if (shelter != null) view.put("HurtShelter", BlockPos.CODEC, shelter);
        if (entrance != null) {
            view.put("HurtDoor", BlockPos.CODEC, entrance.pos());
            view.put("HurtInside", Direction.CODEC, entrance.inward());
            view.put("HurtFloor", BlockPos.CODEC.listOf(), List.copyOf(floor));
        }
    }

    void read(ReadView view) {
        reset();
        bed = watched = shared = null;
        missing = null;
        if (!(teto.getEntityWorld() instanceof ServerWorld world)) return;
        unlisten(world);
        if (!view.getString("HurtWorld", "").equals(world.getRegistryKey().getValue().toString())) return;
        bed = view.read("HurtBed", BlockPos.CODEC).orElse(null);
        shared = view.read("HurtShared", BlockPos.CODEC).orElse(null);
        watched = view.read("HurtObserved", BlockPos.CODEC).filter(p -> bed != null && p.getSquaredDistance(bed) <= 121).orElse(null);
        for (var reason : Missing.values()) if (reason.name().equals(view.getString("HurtMissing", ""))) missing = reason;
        shelter = view.read("HurtShelter", BlockPos.CODEC).orElse(null);
        var door = view.read("HurtDoor", BlockPos.CODEC).orElse(null);
        var inward = view.read("HurtInside", Direction.CODEC).filter(d -> d.getAxis().isHorizontal()).orElse(null);
        if (door != null && inward != null && shelter == null && bed != null && door.getSquaredDistance(bed) <= 121) {
            view.read("HurtFloor", BlockPos.CODEC.listOf()).orElse(List.of()).stream().limit(LIMIT)
                    .filter(p -> p.getY() == bed.getY() && p.getSquaredDistance(bed) <= RADIUS * RADIUS).forEach(floor::add);
            if (floor.contains(door.offset(inward))) entrance = new Entrance(door, inward);
        }
        if (watched != null && world.isPosLoaded(watched)) {
            listener = new EntityGameEventHandler<>(this);
            listener.onEntitySetPos(world);
        }
    }
}
