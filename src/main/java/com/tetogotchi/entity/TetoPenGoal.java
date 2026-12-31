package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.FenceBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;

final class TetoPenGoal extends Goal {
    private final TetoEntity teto;
    private BlockPos origin;
    private BlockItem fence;
    private BlockItem gate;
    private String dimension;
    private int index, approachTicks, windup;

    TetoPenGoal(TetoEntity teto) {
        this.teto = teto;
        setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    boolean pending() { return origin != null; }

    void request(ServerWorld world, ServerPlayerEntity owner) {
        String result = plan(world, owner);
        owner.sendMessage(Text.translatable("message.tetogotchi." + result), true);
    }

    private String plan(ServerWorld world, ServerPlayerEntity owner) {
        if (pending()) return "pen_started";
        if (teto.progression().getLevel(SkillBranch.HUSBANDRY) < 3) return "pen_level";
        if (!ready(owner) || !owner.getAbilities().allowModifyWorld) return "pen_busy";
        TetoInventory bag = teto.tetoInventory();
        ItemStack fences = bag.findBackpack(s -> s.getItem() instanceof BlockItem b && b.getBlock() instanceof FenceBlock
                && bag.countBackpack(b) >= PenRoute.FENCES);
        ItemStack gates = bag.findBackpack(s -> s.getItem() instanceof BlockItem b && b.getBlock() instanceof FenceGateBlock);
        if (fences.isEmpty() || gates.isEmpty()) return "pen_no_materials";
        BlockPos start = teto.getBlockPos().add(2, 0, -4);
        for (BlockPos p : BlockPos.iterate(start, start.add(8, 0, 8))) {
            if (!clear(world, owner, p)) return "pen_failed";
        }
        origin = start;
        dimension = world.getRegistryKey().getValue().toString();
        fence = (BlockItem) fences.getItem();
        gate = (BlockItem) gates.getItem();
        index = 0;
        return "pen_started";
    }

    private boolean clear(ServerWorld world, ServerPlayerEntity owner, BlockPos pos) {
        return world.isChunkLoaded(pos) && world.isInBuildLimit(pos) && world.canEntityModifyAt(owner, pos)
                && world.getBlockState(pos).isReplaceable() && world.getFluidState(pos).isEmpty()
                && world.isAir(pos.up()) && world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP);
    }

    private boolean ready(ServerPlayerEntity owner) {
        return !teto.dayOff() && owner.isAlive() && owner.getEntityWorld() == teto.getEntityWorld() && owner.squaredDistanceTo(teto) <= 1024
                && teto.mode() == TetoMode.FOLLOW && !teto.hasPassengers() && !teto.isBusyWithAction()
                && !teto.isCalled() && !teto.isSleeping() && !teto.isResting() && !teto.isHeadingToBed()
                && !teto.isOffended() && !teto.isFrightened() && !teto.isTired() && !teto.isRegrouping()
                && !teto.isEscapingFluid() && !teto.isOnFire() && !teto.isWeddingPending() && teto.getTarget() == null;
    }

    @Override public boolean canStart() {
        if (!pending()) return false;
        if (!dimension.equals(teto.getEntityWorld().getRegistryKey().getValue().toString())
                || !origin.isWithinDistance(teto.getBlockPos(), 40)) {
            origin = null;
            return false;
        }
        return teto.getOwner() instanceof ServerPlayerEntity owner && ready(owner);
    }

    @Override public boolean shouldRunEveryTick() { return true; }

    @Override public void stop() {
        approachTicks = windup = 0;
        teto.endWork();
        teto.getNavigation().stop();
    }

    private BlockPos cell(int step) {
        PenRoute p = PenRoute.step(step);
        return origin.add(p.x(), 0, p.z());
    }

    private boolean intact(ServerWorld world) {
        for (int i = 0; i < index; i++) {
            if (!world.isChunkLoaded(cell(i)) || !world.getBlockState(cell(i)).isOf(fence.getBlock())) return false;
        }
        return true;
    }

    private void cancel(ServerPlayerEntity owner) {
        origin = null;
        owner.sendMessage(Text.translatable("message.tetogotchi.pen_interrupted"), true);
        stop();
    }

    @Override public void tick() {
        if (!canStart() || !(teto.getOwner() instanceof ServerPlayerEntity owner)) return;
        ServerWorld world = owner.getEntityWorld();
        PenRoute step = PenRoute.step(index);
        BlockPos target = cell(index);
        BlockPos stand = step.gate() ? target.west() : origin.add(Math.clamp(step.x(), 1, 7), 0, Math.clamp(step.z(), 1, 7));
        if (++approachTicks > 180 || !owner.getAbilities().allowModifyWorld || !clear(world, owner, target)) {
            cancel(owner);
            return;
        }
        if (teto.squaredDistanceTo(Vec3d.ofBottomCenter(stand)) > 0.49 || teto.getBoundingBox().intersects(new Box(target))) {
            if (windup > 0) teto.endWork();
            windup = 0;
            var nav = teto.getNavigation();
            if (nav.isIdle() && teto.squaredDistanceTo(Vec3d.ofBottomCenter(stand)) < 2.25) {
                teto.getMoveControl().moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0.8);
            } else if (approachTicks % 10 == 1) {
                var path = nav.findPathTo(stand, 0);
                if (path != null && path.reachesTarget()) nav.startMovingAlong(path, 1.05);
            }
            return;
        }
        teto.getNavigation().stop();
        teto.getLookControl().lookAt(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5, 35, 35);
        BlockItem material = step.gate() ? gate : fence;
        ItemStack supply = teto.tetoInventory().findBackpack(s -> s.isOf(material));
        if (supply.isEmpty()) {
            cancel(owner);
            return;
        }
        var hit = world.raycast(new RaycastContext(teto.getEyePos(), Vec3d.ofCenter(target),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, teto));
        if ((hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(target))
                || !world.isSpaceEmpty(null, new Box(target).stretch(0, 0.5, 0))) {
            windup = 0;
            return;
        }
        if (windup == 0) {
            windup = Math.max(9, 19 - teto.progression().getLevel(SkillBranch.HUSBANDRY));
            teto.showWork(TetoAction.PLACE, windup, supply);
            return;
        }
        if (--windup > 0) return;
        BlockState state = material.getBlock().getDefaultState();
        if (step.gate()) state = state.with(FenceGateBlock.FACING, Direction.WEST);
        state = Block.postProcessState(state, world, target);
        if (!intact(world) || !state.isOf(material.getBlock()) || !state.canPlaceAt(world, target)
                || !world.setBlockState(target, state) || !world.getBlockState(target).isOf(material.getBlock())) {
            cancel(owner);
            return;
        }
        supply.decrement(1);
        teto.tetoInventory().markDirty();
        world.playSound(null, target, state.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, 0.8F, 1.0F);
        approachTicks = 0;
        if (++index > PenRoute.FENCES) {
            origin = null;
            teto.addChoreProgress(StatType.BUILD_PENS, 1, SkillBranch.HUSBANDRY, 25, "pen_built");
            teto.addEmotion(14, -4, 0, 0);
            owner.sendMessage(Text.translatable("message.tetogotchi.pen_built"), true);
            teto.syncToOwner(owner);
        }
    }

    void write(WriteView view) {
        if (!pending()) return;
        view.putLong("PenBase", origin.asLong());
        view.putString("PenWorld", dimension);
        view.putInt("PenNext", index);
        view.putString("PenFence", Registries.ITEM.getId(fence).toString());
        view.putString("PenGate", Registries.ITEM.getId(gate).toString());
    }

    void read(ReadView view) {
        origin = null;
        index = view.getInt("PenNext", -1);
        if (index < 0 || index > PenRoute.FENCES) return;
        Identifier f = Identifier.tryParse(view.getString("PenFence", ""));
        Identifier g = Identifier.tryParse(view.getString("PenGate", ""));
        if (f == null || g == null || !(Registries.ITEM.get(f) instanceof BlockItem a) || !(a.getBlock() instanceof FenceBlock)
                || !(Registries.ITEM.get(g) instanceof BlockItem b) || !(b.getBlock() instanceof FenceGateBlock)) return;
        fence = a;
        gate = b;
        dimension = view.getString("PenWorld", "");
        origin = BlockPos.fromLong(view.getLong("PenBase", Long.MIN_VALUE));
    }
}
