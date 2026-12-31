package com.tetogotchi.entity;

import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

public final class WinterGamesCheck {
    private static void check(boolean ok, String error) { if (!ok) throw new AssertionError(error); }

    public static void run() {
        int burns = 0;
        for (int roll = 0; roll < 100; roll++) if (FireworkAid.burns(0,roll)) burns++;
        check(burns == 25 && !FireworkAid.burns(0,-1) && !FireworkAid.burns(3,100) && !FireworkAid.burns(4,0), "burn distribution");
        check(FireworkAid.refusalTrust(FireworkAid.Answer.DISMISS) < FireworkAid.refusalTrust(FireworkAid.Answer.KIND), "compound refusal");
        int cells = 0;
        for (int i = 0; i < 256; i++) {
            var d = Direction.fromHorizontalQuarterTurns(i % 4);
            var p = new BlockPos(i*3-300, i-60, 121-i);
            var feet=p.up().toBottomCenterPos();
            float hp = i / 8F;
            float after = FireworkAid.healthAfter(hp);
            check(after <= hp && after >= Math.min(2F,hp) && (hp < 4 || hp-after == 2F), "nonlethal burn " + hp);
            var path = new RinkSurface.Tile(p,0,java.util.List.of());
            for (int step=0;step<128;step++) {
                int line = RinkSurface.stroke(p,feet.add(-.5 + (step%32)/32D,0,-.5), feet.add(.45,0,((i+step)%128)/128D-.5),step%5==0);
                path=path.add(line,step%5==0 ? 4 : 1);
            }
            var encoded=RinkSurface.Tile.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE,path).getOrThrow();
            check(RinkSurface.Tile.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE,encoded).getOrThrow().equals(path)
                    && path.wear()==RinkSurface.BREAK && path.strokes().size()==64,"mark codec "+i);
            var partner=feet.add(d.getOffsetX()*1.1,0,d.getOffsetZ()*1.1);
            int half=3+i%4;
            SkatingTrack.Surface surface=(x,z)-> Math.abs(x-p.getX())<=half && Math.abs(z-p.getZ())<=half;
            var solo=SkatingTrack.find(p,feet,null,null,surface);
            var pair=SkatingTrack.find(p,feet,partner,p.east(40),surface);
            check(solo!=null && (pair!=null)==(half>=4),"handmade rink width "+half);
            check(SkatingTrack.find(p,feet,partner,p,(x,z)->surface.clear(x,z) && x!=p.getX()+1)==null,"broken ice");
            check(SkatingTrack.find(p,feet,partner.add(0,1,0),null,surface)==null,"different levels");
            var track=pair==null?solo:pair;
            double radius=track.radius()+(pair==null?0:SkatingTrack.GAP);
            for(int step=0;step<128;step++) {
                double a=step*Math.PI/64;
                var floor=BlockPos.ofFloored(track.center().toCenterPos().add(radius*Math.cos(a),0,radius*Math.sin(a)));
                check(surface.clear(floor.getX(),floor.getZ()),"off the edge "+step);
            }
            var site = IceRink.fromEdge(p, d);
            check(site.edge().equals(p.up()), "wrong near edge");
            var blocks = new java.util.HashSet<BlockPos>();
            for (var pos : IceRink.BASIN) blocks.add(site.cell(pos));
            check(blocks.size()==349 && !blocks.contains(site.first()) && !blocks.contains(site.last()),"circular basin");
            var wall=new java.util.HashSet<BlockPos>();
            for (var pos:IceRink.RIM) check(wall.add(site.cell(pos)) && !blocks.contains(site.cell(pos)),"duplicate rim");
            check(wall.size()==60 && wall.contains(site.edge()) && IceRink.WALLS==117 && IceRink.RIM.stream().filter(IceRink::entrance).count()==3,"rim and entrance");
            for(var pos:blocks) for(var side:Direction.Type.HORIZONTAL)
                check(blocks.contains(pos.offset(side)) || wall.contains(pos.offset(side)),"open water at "+pos);
            cells += blocks.size();
            long now = 8765L * i;
            long nearLimit = Long.MAX_VALUE - i;
            var oldWorld = new SnowRound(nearLimit);
            check(!oldWorld.down(0,nearLimit) && !oldWorld.hit(0,nearLimit) && oldWorld.score(1) == 1
                    && !oldWorld.hit(0,nearLimit) && oldWorld.score(1) == 1, "start near clock limit " + i);
            var round = new SnowRound(now);
            check(!round.active(now-1) && round.active(now+11999) && !round.active(now+12000), "ten minute limit");
            int gap = 9 + i%36;
            for (int who = 0; who <= 1; who++) {
                check(!round.hit(who, now) && !round.hit(who, now+gap) && round.hit(who, now+gap*2), "three hits");
                check(!round.hit(who, now+gap*2+4) && round.down(who, now+gap*2+33)
                        && !round.down(who, now+gap*2+34) && round.score(1-who)==3, "recovery");
                check(!round.hit(who, now+200) && !round.hit(who, now+297) && !round.hit(who,now+307), "expired series");
            }
            int start = (1000 + i * 83) % 24000;
            var habit = new HomeHabits();
            for (int day=1; day<=3; day++) {
                habit.departing(day, Math.floorMod(start+day*20, 24000));
                habit.confirm(); habit.confirm();
                check(!habit.due(day, Math.floorMod(start-400,24000)), "early habitual meal");
            }
            var out = NbtWriteView.create(ErrorReporter.EMPTY);
            habit.write(out);
            habit = new HomeHabits();
            habit.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, out.getNbt()));
            check(habit.due(4, Math.floorMod(start-400, 24000)) && !habit.due(12, Math.floorMod(start-400, 24000)), "habit retention");
            habit.departing(4, Math.floorMod(start+6400,24000)); habit.confirm();
            check(!habit.due(5, start-400), "changed departure");
        }
        System.out.println("Wear: 256 NBT round trips, 32768 strokes; 256 extreme snow clocks; burn 15/100, 256 health boundaries");
        System.out.println("Winter games: 256 ten-minute boundaries, both falls, habit reloads, " + cells + " rink cells, 32768 handmade track positions");
    }
}
