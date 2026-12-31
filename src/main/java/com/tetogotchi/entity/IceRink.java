package com.tetogotchi.entity;

import net.minecraft.block.BlockState;
import net.minecraft.block.FallingBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.AbstractDecorationEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.rule.GameRules;

import java.util.ArrayList;
import java.util.List;

/** The indicated ground block is the midpoint of the near edge. Only air above it may be filled. */
public record IceRink(BlockPos center, Direction forward) {
    static final int RADIUS = 11, BUCKETS = 5;
    static final List<BlockPos> BASIN;
    public static final List<BlockPos> RIM;
    static final int WALLS;

    static {
        var basin = new ArrayList<BlockPos>();
        var rim = new ArrayList<BlockPos>();
        for (int z=-RADIUS; z<=RADIUS; z++) for (int x=-RADIUS; x<=RADIUS; x++) {
            if (inside(x,z)) basin.add(new BlockPos(x,0,z));
            else if (inside(x-1,z) || inside(x+1,z) || inside(x,z-1) || inside(x,z+1)) rim.add(new BlockPos(x,0,z));
        }
        rim.sort(java.util.Comparator.comparingDouble(p -> Math.atan2(p.getX(),-p.getZ())));
        BASIN=List.copyOf(basin);
        RIM=List.copyOf(rim);
        WALLS=RIM.size()*2-3;
    }

    static boolean inside(int x, int z) { return x*x+z*z<=110; }
    public static boolean entrance(BlockPos local) { return local.getZ()==-RADIUS && Math.abs(local.getX())<=1; }

    static IceRink fromEdge(BlockPos ground, Direction direction) {
        if (!direction.getAxis().isHorizontal()) throw new IllegalArgumentException("Horizontal direction required");
        return new IceRink(ground.up().offset(direction, RADIUS), direction);
    }

    public BlockPos at(int x, int z) { return center.offset(forward.rotateYClockwise(), x).offset(forward, z); }
    public BlockPos cell(BlockPos local) { return at(local.getX(),local.getZ()).up(local.getY()); }
    BlockPos edge() { return at(0, -RADIUS); }
    BlockPos first() { return at(-RADIUS, -RADIUS); }
    BlockPos last() { return at(RADIUS, RADIUS); }

    boolean clear(ServerPlayerEntity owner, TetoEntity pet) {
        ServerWorld world = owner.getEntityWorld();
        if (!owner.canModifyBlocks() || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING)
                || !world.isInBuildLimit(center.up(2)) || !world.isInBuildLimit(center.down())
                || !world.getWorldBorder().contains(Box.enclosing(first(), last()))) return false;
        for (var local:BASIN) if (!available(owner,pet,cell(local))) return false;
        for (var local:RIM) if (!available(owner,pet,cell(local))) return false;
        return unoccupied(world,null);
    }

    boolean unoccupied(ServerWorld world,TetoEntity builder) {
        return world.getOtherEntities(builder, Box.enclosing(first(), last().up(2)),
                entity -> !entity.isSpectator() && (entity instanceof LivingEntity || entity instanceof AbstractDecorationEntity
                        || entity.isPushable() || entity.isCollidable(null))
                        && center.toCenterPos().subtract(entity.getEntityPos()).horizontalLengthSquared()<12*12).isEmpty();
    }

    static boolean allowed(ServerPlayerEntity owner,TetoEntity pet, BlockPos p) {
        var world=owner.getEntityWorld();
        return world.isChunkLoaded(p) && world.getWorldBorder().contains(p) && owner.canModifyAt(world,p)
                && world.canEntityModifyAt(owner,p) && world.canEntityModifyAt(pet,p);
    }

    private static boolean available(ServerPlayerEntity owner,TetoEntity pet,BlockPos p) {
        var world=owner.getEntityWorld();
        return allowed(owner,pet,p) && allowed(owner,pet,p.up()) && world.isAir(p) && world.isAir(p.up()) && world.isAir(p.up(2))
                && world.getBlockState(p.down()).isFullCube(world,p.down()) && world.getBlockEntity(p.down())==null;
    }

    void outline(ServerPlayerEntity owner) {
        for (var local : RIM) {
            BlockPos p = cell(local);
            owner.getEntityWorld().spawnParticles(owner, ParticleTypes.END_ROD, false, false,
                    p.getX()+.5, p.getY()+.17, p.getZ()+.5, 1, 0, 0, 0, 0);
        }
    }

    record Material(int slot, BlockState block) {}
    record Supplies(List<Integer> buckets, ItemStack shovel, List<Material> walls) {}

    static BlockState material(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item) || item.getBlock() instanceof FallingBlock
                || !ItemStack.areItemsAndComponentsEqual(stack,item.getDefaultStack())) return null;
        var state=item.getBlock().getDefaultState();
        var empty=net.minecraft.world.EmptyBlockView.INSTANCE;
        return !state.hasBlockEntity() && !state.emitsRedstonePower() && state.isFullCube(empty,BlockPos.ORIGIN)
                && state.getFluidState().isEmpty() && !state.contains(net.minecraft.state.property.Properties.WATERLOGGED)
                && !state.isOf(Blocks.TNT) && !state.isOf(Blocks.MAGMA_BLOCK) && !state.isOf(Blocks.ICE)
                && !state.isOf(Blocks.SPONGE) && !state.isOf(Blocks.FROSTED_ICE) ? state : null;
    }

    static Supplies supplies(TetoInventory bag) {
        var shovel = bag.findBackpack(s -> s.isIn(ItemTags.SHOVELS) && (!s.isDamageable() || s.getMaxDamage() - s.getDamage() >= BUCKETS));
        if (shovel.isEmpty()) return null;
        var buckets = new ArrayList<Integer>();
        var water = Items.WATER_BUCKET.getDefaultStack();
        for (int i = TetoInventory.BACKPACK_START; i < TetoInventory.SIZE && buckets.size() < BUCKETS; i++) {
            var stack = bag.getStack(i);
            if (stack.getCount() == 1 && ItemStack.areItemsAndComponentsEqual(stack, water)) buckets.add(i);
        }
        if (buckets.size()!=BUCKETS) return null;
        var walls=new ArrayList<Material>(WALLS);
        for (int i=TetoInventory.BACKPACK_START; i<TetoInventory.SIZE && walls.size()<WALLS;i++) {
            var stack=bag.getStack(i);
            var state=material(stack);
            if (state==null) continue;
            for(int n=0;n<stack.getCount() && walls.size()<WALLS;n++) walls.add(new Material(i,state));
        }
        return walls.size()==WALLS ? new Supplies(List.copyOf(buckets),shovel,List.copyOf(walls)) : null;
    }
}
