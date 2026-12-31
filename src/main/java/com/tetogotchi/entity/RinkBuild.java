package com.tetogotchi.entity;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.MovementType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.rule.GameRules;
import java.util.ArrayList;
import java.util.List;

/** Only completed placements cost materials. The next step never replaces a foreign block. */
final class RinkBuild {
    static final int START=24, FIRST=START+18, WALK=FIRST+IceRink.RIM.size(), POUR=WALK+28;
    static final int RETURN=POUR+180, FILLED=RETURN+27, FREEZE=FILLED+44, DONE=FREEZE+60;
    private static final int FLAGS=Block.FORCE_STATE_AND_SKIP_CALLBACKS_AND_DROPS | Block.NOTIFY_LISTENERS;
    private final List<BlockPos> wall = new ArrayList<>(IceRink.WALLS);
    private final List<BlockPos> basin, waterOrder;
    private final RinkSurface.Construction surface=new RinkSurface.Construction();
    private final IceRink site;
    private final IceRink.Supplies supplies;
    private int placed, sections, poured, frozen;

    RinkBuild(IceRink site, IceRink.Supplies supplies) {
        this.site=site;
        this.supplies=supplies;
        int start=IceRink.RIM.indexOf(new BlockPos(0,0,-IceRink.RADIUS));
        for(int i=0;i<IceRink.RIM.size();i++) {
            var p=IceRink.RIM.get((i+start)%IceRink.RIM.size());
            wall.add(site.cell(p));
            if (!IceRink.entrance(p)) wall.add(site.cell(p).up());
        }
        basin=IceRink.BASIN.stream().map(site::cell).toList();
        // Water spreads from the bucket. Leave one dry lane until the builder has backed out.
        waterOrder=IceRink.BASIN.stream().sorted(java.util.Comparator.comparingInt(p ->
                p.getX()==0 && p.getZ()<0 ? 200-p.getZ() : p.getX()*p.getX()+p.getZ()*p.getZ())).map(site::cell).toList();
    }

    void discard() { surface.discard(); }

    private boolean intact(ServerPlayerEntity owner,TetoEntity pet) {
        var world=owner.getEntityWorld();
        if (!owner.canModifyBlocks() || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING) || !site.unoccupied(world,pet)) return false;
        for (int i=0;i<wall.size();i++) {
            var p=wall.get(i);
            if (!IceRink.allowed(owner,pet,p) || (i<placed ? world.getBlockState(p)!=supplies.walls().get(i).block() : !world.isAir(p))) return false;
            if (p.getY()==site.center().getY() && (!world.getBlockState(p.down()).isFullCube(world,p.down()) || world.getBlockEntity(p.down())!=null)) return false;
        }
        for (int i=0;i<basin.size();i++) {
            var p=basin.get(i);
            if (!IceRink.allowed(owner,pet,p) || !world.isAir(p.up()) || !world.isAir(p.up(2))
                    || !world.getBlockState(p.down()).isFullCube(world,p.down()) || world.getBlockEntity(p.down())!=null) return false;
            var state=world.getBlockState(p);
            if (surface.poured(p)) {
                if (!surface.intact(world,p) || (i<frozen ? !state.isOf(Blocks.BLUE_ICE) : state!=Blocks.WATER.getDefaultState())) return false;
            } else if (!state.isAir()) return false;
        }
        return true;
    }

    private void move(TetoEntity pet,Vec3d destination,Vec3d aim,double speed) {
        var delta=destination.subtract(pet.getEntityPos()).multiply(1,0,1);
        var step=delta.multiply(Math.min(1,speed/Math.max(.001,delta.length())));
        pet.setVelocity(0,pet.getVelocity().y,0);
        pet.move(MovementType.SELF,step);
        var gaze=aim.subtract(pet.getEyePos());
        float yaw=(float)Math.toDegrees(Math.atan2(-gaze.x,gaze.z));
        pet.setYaw(yaw);
        pet.setHeadYaw(yaw);
        pet.setBodyYaw(yaw);
        pet.getLookControl().lookAt(aim.x,aim.y,aim.z,55,36);
    }

    private Vec3d lane(BlockPos block) {
        var middle=site.center().toBottomCenterPos();
        return middle.add(block.toBottomCenterPos().subtract(middle).multiply(1,0,1).normalize().multiply(9.48));
    }

    private boolean spread(ServerPlayerEntity owner,TetoEntity pet,int end) {
        var world=owner.getEntityWorld();
        while(poured<end) {
            var p=waterOrder.get(poured);
            if (!IceRink.allowed(owner,pet,p) || !world.isAir(p) || pet.getBoundingBox().intersects(new net.minecraft.util.math.Box(p))
                    || !surface.place(world,p,false,FLAGS)) return false;
            poured++;
        }
        return true;
    }

    boolean step(ServerPlayerEntity owner,TetoEntity pet,int t) {
        var world=owner.getEntityWorld();
        var bag=pet.tetoInventory();
        pet.getNavigation().stop();
        if (!intact(owner,pet)) return false;
        if (t<START) {
            var aim=site.edge().toCenterPos();
            pet.getLookControl().lookAt(aim.x,aim.y,aim.z,32,22);
            return pet.visualAction()==TetoAction.RINK_SHOVEL;
        }
        if (t<FIRST) {
            move(pet,lane(site.edge()),site.center().toCenterPos(),.49);
            return true;
        }
        if (t<WALK) {
            if(sections!=t-FIRST || placed>=wall.size()) return false;
            var base=wall.get(placed);
            var foot=lane(base);
            move(pet,foot,base.toCenterPos().add(0,.45,0),1.32);
            if (pet.getEntityPos().squaredDistanceTo(foot)>.04) return false;
            do {
                var p=wall.get(placed);
                var plan=supplies.walls().get(placed);
                var stack=bag.getStack(plan.slot());
                if (pet.getEyePos().squaredDistanceTo(p.toCenterPos())>6.25 || IceRink.material(stack)!=plan.block()
                        || !IceRink.allowed(owner,pet,p) || !world.isAir(p) || !world.isSpaceEmpty(null,new net.minecraft.util.math.Box(p))
                        || !world.setBlockState(p,plan.block(),Block.NOTIFY_ALL)) return false;
                if (p.equals(base) && sections%8==0 || placed>0 && supplies.walls().get(placed-1).block()!=plan.block())
                    pet.showWork(TetoAction.RINK_BUILD,8,stack);
                stack.decrement(1);
                bag.markDirty();
                placed++;
            } while(placed<wall.size() && wall.get(placed).equals(base.up()));
            var sound=world.getBlockState(base).getSoundGroup();
            world.playSound(null,base,sound.getPlaceSound(),SoundCategory.BLOCKS,.38F,1.18F);
            world.spawnParticles(ParticleTypes.CLOUD,pet.getX(),pet.getY()+.12,pet.getZ(),2,.11,.05,.11,.015);
            sections++;
            return true;
        }
        var center=site.center().toCenterPos();
        var stance=site.at(0,-1).toBottomCenterPos();
        if (t<RETURN) {
            move(pet,stance,center,.36);
            if(t<POUR) return true;
            if(pet.getEntityPos().squaredDistanceTo(stance)>.04) return false;
            int phase=(t-POUR)%36, index=(t-POUR)/36;
            if (phase==0) pet.showWork(TetoAction.RINK_POUR,36,new ItemStack(Items.WATER_BUCKET));
            if (phase>20) return spread(owner,pet,(index*15+phase-20)*(basin.size()-10)/75);
            if (phase!=20) return true;
            int slot=supplies.buckets().get(index);
            var shovel=supplies.shovel();
            if (placed!=IceRink.WALLS || pet.visualAction()!=TetoAction.RINK_POUR
                    || bag.findBackpack(s->s==shovel).isEmpty() || shovel.isDamageable() && shovel.getMaxDamage()-shovel.getDamage()<5-index
                    || bag.getStack(slot).getCount()!=1 || !ItemStack.areItemsAndComponentsEqual(bag.getStack(slot),Items.WATER_BUCKET.getDefaultStack())) return false;
            if(!spread(owner,pet,poured+1)) return false;
            bag.setStack(slot,new ItemStack(Items.BUCKET));
            shovel.damage(1,world,null,item->pet.playSound(SoundEvents.ENTITY_ITEM_BREAK.value(),.8F,1));
            bag.markDirty();
            pet.playSound(SoundEvents.ITEM_BUCKET_EMPTY,.8F,.96F);
            world.spawnParticles(ParticleTypes.SPLASH,center.x,center.y+.5,center.z,36,.42,.13,.42,.06);
        } else if(t<=FILLED) {
            int back=t-RETURN;
            if(back==0) pet.setVisualAction(TetoAction.INSPECT,FREEZE-t);
            if(back==18) pet.setVelocity(0,.42,0);
            move(pet,(back<22 ? site.at(0,-10) : site.edge()).toBottomCenterPos(),center,back<18?.5:.26);
            if(back%2==1 && back<18 || back==26) return spread(owner,pet,poured+1);
            if(t==FILLED && (poured!=basin.size() || pet.getY()<site.center().getY()+.99)) return false;
        }
        if (t>=FREEZE && (t-FREEZE)%3==0) {
            if (poured!=basin.size()) return false;
            int row=(t-FREEZE)/3-10;
            while (frozen<basin.size() && IceRink.BASIN.get(frozen).getZ()<=row) {
                var p=basin.get(frozen);
                if (!surface.place(world,p,true,FLAGS)) return false;
                frozen++;
            }
            var where=site.at(0,row);
            world.spawnParticles(ParticleTypes.SNOWFLAKE,where.getX()+.5,where.getY()+1.05,where.getZ()+.5,24,3,.07,.15,.012);
            if (row%4==0) world.playSound(null,where,SoundEvents.BLOCK_GLASS_PLACE,SoundCategory.BLOCKS,.64F,1+row*.02F);
        }
        return t<DONE || frozen==basin.size() && surface.commit(owner,site);
    }
}
