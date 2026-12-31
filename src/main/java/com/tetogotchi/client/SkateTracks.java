package com.tetogotchi.client;

import com.tetogotchi.entity.RinkSurface;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

final class SkateTracks {
    private SkateTracks() {}

    static void draw(WorldRenderContext context) {
        var world = MinecraftClient.getInstance().world;
        if (world == null || world.getRegistryKey() != World.OVERWORLD) return;
        var camera = context.worldState().cameraRenderState.pos;
        int cx = (int)Math.floor(camera.x) >> 4, cz = (int)Math.floor(camera.z) >> 4;
        var matrices = context.matrices();
        VertexConsumer buffer = null;
        for (int x=cx-2; x<=cx+2; x++) for (int z=cz-2; z<=cz+2; z++) {
            if (!(world.getChunk(x,z,ChunkStatus.FULL,false) instanceof WorldChunk chunk)) continue;
            for (var tile : RinkSurface.tiles(chunk)) {
                var pos = tile.pos();
                if (!pos.isWithinDistance(camera,30) || !world.isAir(pos.up())) continue;
                var state = world.getBlockState(pos);
                if (!state.isOf(Blocks.BLUE_ICE) && !state.isOf(Blocks.ICE) && !state.isOf(Blocks.PACKED_ICE)) continue;
                if (buffer == null) buffer = context.consumers().getBuffer(RenderLayers.debugQuads());
                matrices.push();
                matrices.translate(pos.getX()-camera.x,pos.getY()+1.004-camera.y,pos.getZ()-camera.z);
                var entry = matrices.peek();
                for (int v : tile.strokes()) line(buffer,entry,(v&127)/127F,((v>>7)&127)/127F,
                        ((v>>14)&127)/127F,((v>>21)&127)/127F,v>>28 == 0 ? .009F : .027F,0xdff4fcff);
                if (tile.wear()>=RinkSurface.CRACK) {
                    line(buffer,entry,.06F,.15F,.52F,.55F,.018F,0xff39699c);
                    line(buffer,entry,.52F,.55F,.44F,.7F,.018F,0xff39699c);
                    line(buffer,entry,.44F,.7F,.74F,.99F,.014F,0xff39699c);
                    line(buffer,entry,.52F,.55F,.91F,.44F,.012F,0xff39699c);
                }
                matrices.pop();
            }
        }
    }

    private static void line(VertexConsumer out, MatrixStack.Entry m,float x,float z,float u,float v,float width,int color) {
        float dx=u-x,dz=v-z,len=(float)Math.sqrt(dx*dx+dz*dz);
        if (len<.002F) return;
        float a=-dz*width/len, b=dx*width/len;
        out.vertex(m,x-a,0,z-b).color(color);
        out.vertex(m,x+a,0,z+b).color(color);
        out.vertex(m,u+a,0,v+b).color(color);
        out.vertex(m,u-a,0,v-b).color(color);
    }
}
