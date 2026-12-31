package com.tetogotchi.entity;

import com.tetogotchi.network.DeparturePage;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import java.util.UUID;

public final class DepartureCheck {
    private static TetoRegistryState read(NbtCompound tag) {
        return TetoRegistryState.TYPE.codec().parse(NbtOps.INSTANCE,tag).getOrThrow();
    }
    private static void check(boolean ok,String why) {
        if (!ok) throw new AssertionError("Departure: "+why);
    }
    public static void run() {
        int count=0;
        for (int i=0;i<256;i++) {
            boolean cruel=(i&1)!=0;
            var owner=new UUID(940,i);
            var other=new UUID(945,i);
            var state=new TetoRegistryState();
            state.setCompanion(owner,new UUID(49,i),World.OVERWORLD,BlockPos.ORIGIN);
            state.setCompanion(other,new UUID(50,i),World.OVERWORLD,BlockPos.ORIGIN);
            var tag=state.toNbt();
            var entry=tag.getListOrEmpty("Records").getCompound(0).orElseThrow();
            var archive=new NbtCompound();
            archive.putInt("TetoLeaveTicks",2399);
            if(cruel) archive.putBoolean("TetoCruelDeparture",true);
            entry.put("Departure",archive);
            state=read(tag);
            check(!state.finishDeparture(owner) && state.record(owner).page()==null,"early screen");
            archive.putInt("TetoLeaveTicks",2400+i);
            state=read(tag);
            check(state.finishDeparture(owner) && !state.finishDeparture(owner),"terminal transition");
            String[] route=(cruel?"good soul game today crime abuse sweet can mod villain last":"game soul mod").split(" ");
            for (int n=0;n<route.length+3;n++) {
                var page=state.record(owner).page();
                check(page.cruelty()==cruel && page.key().equals("screen.tetogotchi.departure."+route[Math.min(n,route.length-1)]),"context "+i+"/"+n);
                state.acknowledgeDeparture(other,page);
                state.acknowledgeDeparture(owner,new DeparturePage(!cruel,n));
                check(page.equals(state.record(owner).page()) && state.record(other).page()==null,"wrong owner or cause");
                state.acknowledgeDeparture(owner,page);
                state.acknowledgeDeparture(owner,page);
                state=read(state.toNbt());
                check(page.next().equals(state.record(owner).page()),"stale open or lost page");
                count++;
            }
            var legacy=state.toNbt();
            entry=legacy.getListOrEmpty("Records").getCompound(0).orElseThrow();
            entry.remove("CruelDeparture");
            entry.remove("DeparturePage");
            entry.remove("Departure");
            check(read(legacy).record(owner).page().equals(new DeparturePage(false,0)),"legacy separation");
        }
        System.out.println("Departure: 256 archives, "+count+" menu openings, both routes, old records and replay checks");
    }
}
