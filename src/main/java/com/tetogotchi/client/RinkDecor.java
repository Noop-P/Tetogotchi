package com.tetogotchi.client;

import com.tetogotchi.entity.IceRink;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.WinterGames;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

/** Reversible winter dressing on top of a player-funded, solid rim. */
final class RinkDecor {
    private static final BlockState HANGING=Blocks.LANTERN.getDefaultState().with(Properties.HANGING,true);
    private RinkDecor() {}

    static void draw(WorldRenderContext context) {
        var world=MinecraftClient.getInstance().world;
        if (!WinterEffects.snowy() || world==null || world.getRegistryKey()!=World.OVERWORLD
                || !(world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet)) return;
        var center=WinterGames.decorated(pet).orElse(null);
        if (center==null || !center.isWithinDistance(context.worldState().cameraRenderState.pos,64)
                || !world.isChunkLoaded(center) || !world.getBlockState(center).isOf(Blocks.BLUE_ICE)) return;
        var rink=new IceRink(center,Direction.fromHorizontalQuarterTurns(WinterGames.facing(pet)));
        int anchors=0;
        for (int i=0;i<IceRink.RIM.size();i++) {
            var local=IceRink.RIM.get(i);
            if (IceRink.entrance(local)) continue;
            var wall=rink.cell(local).up();
            if (!world.isChunkLoaded(wall) || !world.getBlockState(wall).isFullCube(world,wall) || !world.isAir(wall.up())) continue;
            int light=WorldRenderer.getLightmapCoordinates(world,wall.up());
            block(context,wall,(i%3==0 ? Blocks.RED_WOOL : Blocks.SNOW_BLOCK).getDefaultState(),1.012F,1.012F,light);
            boolean post=Math.abs(local.getX())==8 && local.getZ()==7;
            if (post || i%5==0) {
                int height=post?5:2;
                int y=1;
                for (;y<=height && world.isAir(wall.up(y));y++)
                    block(context,wall.up(y),Blocks.STRIPPED_SPRUCE_LOG.getDefaultState(),post?.48F:.34F,1F,light);
                if (y<=height || !world.isAir(wall.up(y))) continue;
                if (post) anchors++;
                else block(context,wall.up(y),Blocks.LANTERN.getDefaultState(),1.2F,1.2F,0xf000f0);
            }
        }
        if (anchors!=2) return;
        for(int x=-8;x<=8;x++) {
            var pos=rink.at(x,7).up(5+Math.abs(x)/3);
            if (!world.isAir(pos)) continue;
            block(context,pos,Blocks.DARK_OAK_SLAB.getDefaultState(),1F,.6F,WorldRenderer.getLightmapCoordinates(world,pos));
            if (x%2==0 && Math.abs(x)<8 && world.isAir(pos.down())) block(context,pos.down(),HANGING,1F,1F,0xf000f0);
        }
    }

    private static void block(WorldRenderContext context,BlockPos pos,BlockState state,float width,float height,int light) {
        var matrices=context.matrices();
        var camera=context.worldState().cameraRenderState.pos;
        matrices.push();
        matrices.translate(pos.getX()+.5-width*.5-camera.x,pos.getY()-(height>1 && height<1.1?.006:0)-camera.y,pos.getZ()+.5-width*.5-camera.z);
        matrices.scale(width,height,width);
        MinecraftClient.getInstance().getBlockRenderManager().renderBlockAsEntity(state,matrices,context.consumers(),light,OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }
}
