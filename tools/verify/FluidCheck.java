package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.MutableRegistry;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.TagGroupLoader;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.resource.VanillaDataPackProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.border.WorldBorder;

import java.util.List;

public final class FluidCheck {
    // A narrow pool with one bank. Supply blocks and fluid contact; let Minecraft resolve motion.
    private static final class Level extends ServerWorld {
        WorldBorder border;
        Block fluid;
        int rim;
        int depth;
        boolean roof;
        boolean lake;
        private Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }

        static Level pool(Block fluid) throws ReflectiveOperationException {
            var unsafe = Class.forName("sun.misc.Unsafe");
            var field = unsafe.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            var world = (Level) unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), Level.class);
            world.border = new WorldBorder();
            world.depth = 1; // allocateInstance skips field initializers; depth zero fills the pool with stone.
            world.fluid = fluid;
            return world;
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            int x = pos.getX(), y = pos.getY();
            if (rim > 0) {
                if (roof && y == 3) return Blocks.STONE.getDefaultState();
                if (y < 0 || (x < 0 || x > 1 || pos.getZ() < 0 || pos.getZ() > 1) && y < rim) return Blocks.STONE.getDefaultState();
                return (y == 0 ? fluid : Blocks.AIR).getDefaultState();
            }
            if (lake) return (y < 0 || y == 0 && x >= 12 ? Blocks.STONE : y == 0 ? fluid : Blocks.AIR).getDefaultState();
            if (pos.getZ() != 0 || x < 0 || y <= -depth || x >= 3 && y <= 0) return Blocks.STONE.getDefaultState();
            return (y <= 0 ? fluid : Blocks.AIR).getDefaultState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockView getChunkAsView(int x, int z) { return this; }
        @Override public boolean isChunkLoaded(int x, int z) { return true; }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, Box box) { return List.of(); }
    }

    private static final class Companion extends TetoEntity {
        Companion(Level level) {
            super(EntityType.WOLF, null);
            setWorld(level);
            calculateDimensions();
            setPosition(0.5, 0, 0.5);
        }
        @Override protected EntityDimensions getBaseDimensions(EntityPose pose) { return EntityDimensions.fixed(0.6F, 1.8F); }
        @Override public void requestFluidChat(String key) { }
        @Override protected MoveEffect getMoveEffect() { return MoveEffect.NONE; }
        @Override protected void fall(double height, boolean grounded, BlockState state, BlockPos pos) { }
        @Override public boolean isTouchingWater() { return touches(Blocks.WATER); }
        @Override public boolean isInLava() { return touches(Blocks.LAVA); }
        private boolean touches(Block fluid) {
            Box box = getBoundingBox().contract(0.001);
            for (BlockPos pos : BlockPos.iterate(box)) {
                if (getEntityWorld().getBlockState(pos).isOf(fluid) && box.minY < pos.getY() + 8.0 / 9) return true;
            }
            return false;
        }
    }

    public static void run() throws Exception {
        try (var data = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA, List.of(VanillaDataPackProvider.createDefaultPack()))) {
            for (var registry : List.of(Registries.BLOCK, Registries.FLUID, Registries.ENTITY_TYPE, Registries.ITEM)) {
                TagGroupLoader.loadInitial(data, (MutableRegistry<?>) registry);
                registry.freeze();
            }
        }
        swim(300);
        swim(61);
        var cooled = new Companion(Level.pool(Blocks.WATER));
        cooled.setAir(300);
        cooled.setFireTicks(40);
        var escape = new TetoFluidEscapeGoal(cooled);
        escape.start();
        escape.tick();
        if (cooled.getFireTicks() > 0 || escape.shouldContinue()) throw new AssertionError("escape after extinguishing");
        escape.stop();
        var room = Level.pool(Blocks.AIR);
        room.rim = 4;
        room.roof = true;
        var idle = new Companion(room);
        idle.setOnGround(true);
        idle.setMode(TetoMode.FOLLOW);
        for (int i = 0; i < 120; i++) idle.tickSmartMovement();
        if (idle.getY() != 0) throw new AssertionError("idle companion teleported onto roof");
        land(Blocks.WATER, 60);
        land(Blocks.LAVA, 24);
        land(Blocks.WATER, 100);
        pit(Blocks.AIR);
        pit(Blocks.WATER);
        var follower = new Companion(Level.pool(Blocks.LAVA));
        follower.setMode(TetoMode.FOLLOW);
        follower.setPosition(3.4, 1, 0.5);
        follower.setOnGround(true);
        for (int i = 0; i < 8; i++) {
            follower.setVelocity(-0.28, -0.08, 0);
            follower.travel(Vec3d.ZERO);
            if (follower.getBoundingBox().minX < 3) throw new AssertionError("FOLLOW stepped off bank into lava");
        }
    }

    private static void swim(int air) throws Exception {
        var level = Level.pool(Blocks.WATER);
        level.depth = 4;
        var teto = new Companion(level);
        teto.setPosition(0.5, -2, 0.5);
        teto.setAir(air);
        var rescue = new TetoFluidEscapeGoal(teto);
        for (int i = 1; i <= 160; i++) {
            teto.age = i;
            if (!teto.isEscapingFluid() && rescue.canStart()) rescue.start();
            if (teto.isEscapingFluid()) {
                if (rescue.shouldContinue()) rescue.tick(); else rescue.stop();
            }
            teto.travel(Vec3d.ZERO);
            teto.tickSmartMovement();
            if (Math.abs(teto.getX() - 0.5) > 0.1 || Math.abs(teto.getZ() - 0.5) > 0.1
                    || i >= 30 && (teto.getY() < 0.4 || !teto.isTouchingWater()) || teto.isEscapingFluid())
                throw new AssertionError("Unsafe swim at air=" + air + " tick=" + i + " escape=" + teto.isEscapingFluid() + " pos=" + teto.getEntityPos());
        }
        System.out.println("FluidCheck: calm swim air=" + air + " 160 ticks at " + teto.getEntityPos());
    }

    private static void pit(Block fluid) throws Exception {
        var world = Level.pool(fluid);
        world.rim = 5;
        var teto = new Companion(world);
        teto.setOnGround(true);
        teto.setMode(TetoMode.FOLLOW);
        if (fluid == Blocks.WATER) teto.setAir(40);
        var rescue = new TetoFluidEscapeGoal(teto);
        if (rescue.canStart()) rescue.start();
        for (int i = 1; i <= 180; i++) {
            teto.age = i;
            if (teto.isEscapingFluid()) {
                if (rescue.shouldContinue()) rescue.tick(); else rescue.stop();
            }
            teto.travel(Vec3d.ZERO);
            teto.tickSmartMovement();
            if (teto.getY() == 5 && teto.isOnGround() && teto.getBlockPos().getSquaredDistance(BlockPos.ORIGIN.up(5)) >= 1) {
                System.out.println("PitCheck: " + fluid + " 5-block rim in " + i + " ticks");
                return;
            }
        }
        throw new AssertionError("Trapped in " + fluid + " pit: " + teto.getBoundingBox());
    }

    private static void land(Block fluid, int limit) throws Exception {
        var level = Level.pool(fluid);
        level.lake = limit == 100;
        var teto = new Companion(level);
        if (fluid == Blocks.WATER) teto.setAir(60);
        if (!level.getBlockState(teto.getBlockPos()).isOf(fluid)) throw new AssertionError("Empty pool: " + fluid);
        var rescue = new TetoFluidEscapeGoal(teto);
        if (!rescue.canStart()) throw new AssertionError("Rescue never starts in " + fluid);
        rescue.start();
        int ticks = 0;
        while (ticks < limit && rescue.shouldContinue()) {
            rescue.tick();
            teto.travel(Vec3d.ZERO);
            ticks++;
        }
        if (rescue.shouldContinue() || !teto.isOnGround() || teto.getBoundingBox().minX < (level.lake ? 12 : 3) || teto.getY() != 1)
            throw new AssertionError("No dry landing after " + ticks + " ticks: " + teto.getBoundingBox());
        rescue.stop();
        System.out.println("FluidCheck: " + fluid + " to dry bank in " + ticks + " ticks");
    }
}
