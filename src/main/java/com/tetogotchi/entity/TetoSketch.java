package com.tetogotchi.entity;

import net.minecraft.block.MapColor;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.map.MapState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

/** A locked vanilla map can be placed in an ordinary item frame. */
final class TetoSketch {
    private final MapState page;
    private final int skill;
    private final byte ink = shade(MapColor.BROWN);
    private final byte accent;
    private static byte shade(MapColor color) { return color.getRenderColorByte(MapColor.Brightness.NORMAL); }

    private TetoSketch(ServerWorld world, int practice, boolean red) {
        page = MapState.of((byte)0,true,world.getRegistryKey());
        skill = Math.min(3,practice/3);
        accent = red ? shade(MapColor.RED) : ink;
    }

    private void line(int x,int y,int u,int v,byte color) {
        int steps=Math.max(1,Math.max(Math.abs(u-x),Math.abs(v-y)));
        for (int i=0;i<=steps;i++) {
            int dx=x+(u-x)*i/steps, dy=y+(v-y)*i/steps;
            int wobble=(int)Math.round((3-skill)*.46*Math.sin(i*.34));
            if (Math.abs(u-x)>Math.abs(v-y)) dy+=wobble; else dx+=wobble;
            page.setColor(dx,dy,color);
        }
    }
    private void box(int x,int y,int u,int v) {
        line(x,y,u,y,ink); line(u,y,u,v,ink); line(u,v,x,v,ink); line(x,v,x,y,ink);
    }
    private void fish() {
        int[][] path={{24,64},{42,46},{69,43},{88,57},{106,44},{103,79},{88,67},{68,82},{42,78},{24,64}};
        for (int i=1;i<path.length;i++) {
            int[] a=path[i-1], b=path[i];
            line(a[0],a[1],b[0],b[1],ink);
        }
        box(37,57,40,60);
        line(50,45,62,32,accent); line(62,32,76,47,accent);
        if (skill>=1) {
            line(49,50,53,64,ink); line(53,64,47,77,ink);
            line(61,62,71,75,accent); line(71,75,73,63,accent);
        }
        if (skill>=2) for(int x=56;x<80;x+=6) {
            line(x,52,x+3,55,accent); line(x+3,55,x,58,accent);
        }
        if (skill>=3) for(int x=30;x<97;x+=9) line(x,91,x+5,88,ink);
    }

    private void paint(boolean fishing) {
        byte paper=shade(MapColor.PALE_YELLOW);
        for (int y=0;y<128;y++) for (int x=0;x<128;x++) page.setColor(x,y,paper);
        box(5,5,122,122);
        if (fishing) { fish(); return; }
        line(14,96,113,96,ink);
        box(33,59,94,95);
        for (int i=0;i<3;i++) {
            line(24,60+i,63,28+i,accent);
            line(63,28+i,103,60+i,accent);
        }
        box(56,73,70,95);
        box(39,68,50,81);
        box(76,68,87,81);
        if (skill>=1) {
            for (int x:new int[]{39,76}) {
                line(x+5,68,x+5,81,ink);
                line(x,74,x+11,74,ink);
            }
            line(66,85,68,85,ink);
            line(79,40,79,28,ink); line(79,28,87,28,ink); line(87,28,87,46,ink);
        }
        if (skill>=2) {
            for (int x=36;x<91;x+=4) line(x,62,x+3,65,ink);
            for (int y=97;y<113;y+=3) line(55-(y-97),y,70+(y-97),y,ink);
        }
        if (skill>=3) {
            for (int x:new int[]{19,107}) {
                line(x,95,x,78,ink);
                for(int i=0;i<4;i++) {
                    line(x,71+i*4,x-6,78+i*4,accent);
                    line(x,71+i*4,x+6,78+i*4,accent);
                }
            }
        }
        line(100,106,104,110,accent); line(104,110,111,103,accent);
    }

    static boolean draw(TetoEntity pet,int practice,boolean fishing) {
        if (!(pet.getEntityWorld() instanceof ServerWorld world)) return false;
        var bag=pet.tetoInventory();
        int slot=-1;
        for (int i=TetoInventory.BACKPACK_START;i<TetoInventory.SIZE;i++) {
            if (bag.getStack(i).isEmpty()) { slot=i; break; }
        }
        var paper=bag.findBackpack(stack -> stack.isOf(Items.PAPER) && !stack.contains(DataComponentTypes.CUSTOM_DATA)
                && !stack.contains(DataComponentTypes.CUSTOM_NAME) && stack.getOrDefault(DataComponentTypes.LORE,
                        net.minecraft.component.type.LoreComponent.DEFAULT).lines().isEmpty());
        if (paper.isEmpty()) return false;
        if (slot<0 && paper.getCount()==1) {
            for (int i=TetoInventory.BACKPACK_START;i<TetoInventory.SIZE;i++) if (bag.getStack(i)==paper) slot=i;
        }
        if (slot<0) return false;
        var dye=bag.findBackpack(stack -> stack.isOf(Items.RED_DYE) && !stack.contains(DataComponentTypes.CUSTOM_NAME)
                && !stack.contains(DataComponentTypes.CUSTOM_DATA) && stack.getOrDefault(DataComponentTypes.LORE,
                        net.minecraft.component.type.LoreComponent.DEFAULT).lines().isEmpty());
        var sketch=new TetoSketch(world,practice,!dye.isEmpty());
        sketch.paint(fishing);
        var item=new ItemStack(Items.FILLED_MAP);
        var id=world.increaseAndGetMapId();
        item.set(DataComponentTypes.MAP_ID,id);
        item.set(DataComponentTypes.CUSTOM_NAME,Text.translatable(fishing ? "item.tetogotchi.fish_sketch" : "item.tetogotchi.home_sketch",practice+1));
        world.putMapState(id,sketch.page);
        paper.decrement(1);
        if (!dye.isEmpty()) dye.decrement(1);
        bag.setStack(slot,item);
        bag.markDirty();
        return true;
    }
}
