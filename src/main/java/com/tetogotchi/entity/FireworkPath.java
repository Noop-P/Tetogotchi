package com.tetogotchi.entity;

import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Check both feet, headroom and bystanders before lighting a fuse and again on each step. */
final class FireworkPath {
    private FireworkPath() {}
    static final int TOUCHDOWN = 14, SEATED = 23, STEPS = 44;

    // The saved action clock also locates both walking legs after a reload.
    static Vec3d solo(Vec3d start, Vec3d forward, int tick) {
        double out = (tick - TetoFireworks.LIFT_OFF) / 22.0;
        double back = (176 - tick) / 25.0;
        double u = Math.clamp(Math.min(out, back), 0, 1);
        return start.subtract(forward.multiply(TetoFireworks.RETREAT * u * u * (3 - 2 * u)));
    }

    static Vec3d jump(Vec3d start, Vec3d forward, int tick) {
        double u = Math.clamp((tick - 3) / 11.0, 0, 1);
        return start.subtract(forward.multiply(2*u)).add(0, 2.08*u*(1-u), 0);
    }

    static boolean clear(TetoEntity pet, ServerWorld world, Vec3d start, Vec3d forward) {
        var box = pet.getBoundingBox().offset(start.subtract(pet.getEntityPos())).contract(.005);
        for (int i = 0; i <= 12; i++) {
            var at = box.offset(forward.multiply(-i/6.0));
            var air = at.stretch(0,.54,0);
            if (!world.getWorldBorder().contains(air) || !world.isChunkLoaded(BlockPos.ofFloored(at.getCenter()))) return false;
            for (var p : BlockPos.iterate(BlockPos.ofFloored(at.minX,at.minY-.05,at.minZ),
                    BlockPos.ofFloored(at.maxX,at.minY-.05,at.maxZ))) {
                if (!world.isChunkLoaded(p)) return false;
                var floor = world.getBlockState(p);
                if (!floor.isSideSolidFullSquare(world,p,Direction.UP) || floor.isOf(Blocks.MAGMA_BLOCK)
                        || floor.isOf(Blocks.CACTUS) || !floor.getFluidState().isEmpty()) return false;
                for (int y=1; y<=3; y++) if (!world.isAir(p.up(y)) && !(y==1 && world.getBlockState(p.up()).isOf(Blocks.SNOW))) return false;
            }
            if (!world.isSpaceEmpty(pet,air) || !world.getOtherEntities(pet,air,
                    e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator()).isEmpty()) return false;
        }
        return true;
    }

    static boolean step(TetoEntity pet, Vec3d next, boolean grounded) {
        var world = pet.getEntityWorld();
        var delta = next.subtract(pet.getEntityPos());
        if (delta.lengthSquared() > .12) return false;
        var box = pet.getBoundingBox().stretch(delta).contract(.005);
        if (!world.getWorldBorder().contains(box) || !world.isChunkLoaded(BlockPos.ofFloored(next))
                || !world.isSpaceEmpty(pet,box) || !world.getOtherEntities(pet,box,
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator()).isEmpty()) return false;
        if (grounded) {
            var p = BlockPos.ofFloored(next.add(0,-.05,0));
            var floor = world.getBlockState(p);
            if (!floor.isSideSolidFullSquare(world,p,Direction.UP) || floor.isOf(Blocks.MAGMA_BLOCK)) return false;
        }
        // A walking step only owns horizontal travel. Preserve the downward velocity that
        // vanilla uses to recheck support on the following tick, including on a flat floor.
        double vertical = grounded ? pet.getVelocity().y : 0;
        pet.move(MovementType.SELF, grounded ? delta.add(0,-.002,0) : delta);
        pet.setVelocity(0,vertical,0);
        return pet.getEntityPos().squaredDistanceTo(next) < .0001 && (!grounded || pet.isOnGround());
    }
}
