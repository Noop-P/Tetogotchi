package com.tetogotchi.entity;

import net.minecraft.block.Blocks;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Per-round motion and aim. Only observed positions are used for the next throw. */
final class SnowPlay {
    private Vec3d previous,velocity=Vec3d.ZERO;
    private int side=1,shots;
    private long dodgeAfter,turnAfter;
    SnowPlay(ServerPlayerEntity player) { previous=player.getEntityPos(); }

    void observe(ServerPlayerEntity owner) {
        var pos=owner.getEntityPos();
        var step=pos.subtract(previous);
        velocity=step.lengthSquared()>.64 ? Vec3d.ZERO : velocity.lerp(step,.55);
        previous=pos;
    }

    static Vec3d intercept(Vec3d offset,Vec3d motion) {
        double time=offset.length()/1.36;
        Vec3d aim=offset;
        for(int i=0;i<3;i++) {
            aim=offset.add(motion.multiply(Math.min(time,6),Math.min(time,2),Math.min(time,6)))
                    .add(0,.015*time*(time+1),0);
            time=aim.length()/(1.36*(1-.005*Math.min(8,time)));
        }
        return aim;
    }

    Vec3d aim(TetoEntity pet,ServerPlayerEntity owner) {
        return intercept(owner.getBoundingBox().getCenter().subtract(pet.getEyePos()).add(0,.1,0),velocity);
    }

    void incoming(TetoEntity pet,ServerPlayerEntity owner,SnowballEntity ball,long time) {
        if(time<dodgeAfter || !pet.isOnGround() || pet.squaredDistanceTo(owner)<6.25 || !pet.canSee(owner)) return;
        var direction=ball.getVelocity().normalize();
        var offset=pet.getBoundingBox().getCenter().subtract(ball.getEntityPos());
        if(offset.dotProduct(direction)<0 || offset.crossProduct(direction).lengthSquared()>1.4) return;
        if(pet.visualAction()==TetoAction.SNOW_SCOOP && pet.actionTicks()>13) return;
        var step=new Vec3d(direction.z,0,-direction.x).normalize().multiply(.35);
        if(!clear(pet,step)) return;
        side=1;
        dodgeAfter=time+65;
        turnAfter=time+16;
        pet.setVisualAction(TetoAction.SNOW_DODGE,13);
    }

    int windUp(TetoEntity pet,ServerPlayerEntity owner) {
        var action=switch(shots++%3) {
            case 0 -> TetoAction.SNOW_SCOOP;
            case 1 -> TetoAction.SNOW_RUN_THROW;
            default -> TetoAction.SNOW_THROW;
        };
        int duration=action==TetoAction.SNOW_SCOOP?32:action==TetoAction.SNOW_RUN_THROW?22:24;
        pet.showWork(action,duration,new ItemStack(Items.SNOWBALL));
        return duration+3+pet.getRandom().nextInt(4);
    }

    void move(TetoEntity pet,ServerPlayerEntity owner,long time) {
        var toward=owner.getEntityPos().subtract(pet.getEntityPos()).multiply(1,0,1);
        double distance=toward.length();
        toward=toward.normalize();
        float yaw=(float)Math.toDegrees(Math.atan2(-toward.x,toward.z));
        pet.setYaw(yaw); pet.setBodyYaw(yaw); pet.setHeadYaw(yaw);
        var action=pet.visualAction();
        boolean dodge=action==TetoAction.SNOW_DODGE;
        boolean planted=action==TetoAction.SNOW_SCOOP || action==TetoAction.SNOW_THROW;
        if(action==TetoAction.SNOW_SCOOP && pet.actionTicks()==22) {
            var spot=pet.getEntityPos().add(toward.multiply(.54));
            owner.getEntityWorld().spawnParticles(ParticleTypes.SNOWFLAKE,spot.x,spot.y+.06,spot.z,8,.16,.06,.13,.015);
        }
        if(time>=turnAfter) { side=-side; turnAfter=time+21+pet.getRandom().nextInt(15); }
        var strafe=new Vec3d(-toward.z,0,toward.x).multiply(side);
        double radial=distance<4.4?-.85:distance>6.5?1:0;
        double speed=dodge?.36:action==TetoAction.SNOW_RUN_THROW?.238:.17;
        Vec3d v=Vec3d.ZERO;
        if(pet.isOnGround() && !planted) {
            v=dodge ? strafe.multiply(speed*Math.min(1,pet.actionTicks()/6.0))
                    : strafe.multiply(.72).add(toward.multiply(radial)).normalize().multiply(speed);
            if(!clear(pet,v) || pet.getEntityPos().add(v.multiply(3)).squaredDistanceTo(owner.getEntityPos())>81) {
                side=-side;
                v=toward.multiply(distance>5?.15:-.09);
                if(!clear(pet,v)) v=Vec3d.ZERO;
            }
        }
        pet.setVelocity(v.x,pet.getVelocity().y,v.z);
        pet.velocityDirty=true;
    }

    private static boolean clear(TetoEntity pet,Vec3d step) {
        var world=pet.getEntityWorld();
        var box=pet.getBoundingBox().stretch(step.multiply(3)).contract(.005);
        if(!world.getWorldBorder().contains(box) || !world.isSpaceEmpty(pet,box)) return false;
        for(var p:BlockPos.iterate(BlockPos.ofFloored(box.minX,box.minY-.13,box.minZ),BlockPos.ofFloored(box.maxX,box.minY-.13,box.maxZ))) {
            if(!world.isChunkLoaded(p)) return false;
            var ground=world.getBlockState(p);
            if(!ground.isFullCube(world,p) || ground.isOf(Blocks.MAGMA_BLOCK) || !world.getFluidState(p.up()).isEmpty()
                    || world.getBlockState(p.up()).isOf(Blocks.FIRE) || world.getBlockState(p.up()).isOf(Blocks.SOUL_FIRE)) return false;
        }
        return true;
    }
}
