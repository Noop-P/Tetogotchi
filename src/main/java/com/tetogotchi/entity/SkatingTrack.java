package com.tetogotchi.entity;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Read-only survey of nearby ice. The saved rink is a preference, never proof of a safe track. */
record SkatingTrack(BlockPos center, double radius) {
    static final double GAP = 1.15;
    private static final int REACH = 12;

    static boolean ice(BlockState state) {
        return state.isOf(Blocks.ICE) || state.isOf(Blocks.PACKED_ICE) || state.isOf(Blocks.BLUE_ICE);
    }

    static SkatingTrack find(ServerWorld world, Vec3d feet, Vec3d partner, BlockPos preferred) {
        var floor = BlockPos.ofFloored(feet.add(0,-.08,0));
        if (!world.isChunkLoaded(floor) || !ice(world.getBlockState(floor))) return null;
        var cursor = new BlockPos.Mutable();
        return find(floor,feet,partner,preferred,(x,z) -> {
            cursor.set(x,floor.getY(),z);
            return world.isChunkLoaded(cursor) && world.getWorldBorder().contains(cursor) && ice(world.getBlockState(cursor))
                    && world.isAir(cursor.move(0,1,0)) && world.isAir(cursor.move(0,1,0));
        });
    }

    interface Surface { boolean clear(int x, int z); }

    static SkatingTrack find(BlockPos floor, Vec3d feet, Vec3d partner, BlockPos preferred, Surface surface) {
        int side = 2*REACH+1;
        // Prefix sums make each candidate a constant-cost clearance check, including the approach.
        var blocked = new int[side+1][side+1];
        for (int i=0;i<side;i++) for (int j=0;j<side;j++) {
            int wall = surface.clear(floor.getX()+i-REACH,floor.getZ()+j-REACH) ? 0 : 1;
            blocked[i+1][j+1] = wall + blocked[i][j+1] + blocked[i+1][j] - blocked[i][j];
        }
        var middle = floor.up().toBottomCenterPos();
        var a=feet.subtract(middle);
        var b=partner==null ? a : partner.subtract(middle);
        if (Math.abs(a.y)>.1 || Math.abs(b.y)>.1) return null;
        double gap=partner==null ? 0 : GAP;
        double best=Double.POSITIVE_INFINITY;
        SkatingTrack result=null;
        for (int dx=-6;dx<=6;dx++) for (int dz=-6;dz<=6;dz++) {
            int x=REACH+dx, z=REACH+dz;
            for (int r=6;r>=(partner==null?3:4);r--) {
                if (blocked[x+r+1][z+r+1]-blocked[x-r][z+r+1]-blocked[x+r+1][z-r]+blocked[x-r][z-r]!=0) continue;
                if (Math.max(Math.abs(a.x-dx),Math.abs(a.z-dz))>r+.15 || Math.max(Math.abs(b.x-dx),Math.abs(b.z-dz))>r+.15) break;
                double distance=Math.hypot(a.x-dx,a.z-dz);
                double lane=Math.clamp(distance,2.6,Math.min(4.25,r-gap));
                double cost=Math.abs(distance-lane)+.12*Math.abs(lane-3.4)-.04*r;
                if (partner!=null) cost+=Math.hypot(b.x-dx-(a.x-dx)*(lane+gap)/Math.max(.01,distance),
                        b.z-dz-(a.z-dz)*(lane+gap)/Math.max(.01,distance));
                var pos=floor.add(dx,0,dz);
                if (pos.equals(preferred) && distance<=4.75 && cost<1) cost-=1;
                if (cost<best) {
                    best=cost;
                    result=new SkatingTrack(pos,lane);
                }
                break;
            }
        }
        return result;
    }
}
