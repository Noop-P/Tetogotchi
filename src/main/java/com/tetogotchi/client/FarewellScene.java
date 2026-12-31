package com.tetogotchi.client;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.SceneCue;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.DefaultFramebufferSet;
import net.minecraft.client.util.memory.ObjectPool;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public final class FarewellScene {
    private static int entity=-1,grief,thought;
    private static final int[] BEATS={0,7,15,28,38,49,56,69,82,94,101,117,126,143,157,165,181};
    private static final int[] NOTES={-5,2,10,5,2,-9,-2,5,3,-7,0,7,2,-5,2,-2,-5};
    private FarewellScene() {}
    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(SceneCue.ID,(cue,context)->context.client().execute(()->{
            var c=context.client();
            if(c.player==null || c.world==null || !(c.world.getEntityById(cue.entityId()) instanceof TetoEntity pet) || !pet.isOwner(c.player)) return;
            if(cue.kind()==SceneCue.PHOTO) { SurprisePhoto.begin(c,cue.entityId()); return; }
            entity=cue.entityId();
            if(cue.kind()==SceneCue.GRIEF) grief=200;
            if(cue.kind()==SceneCue.THOUGHT) thought=Math.clamp(cue.ticks(),0,100);
            if(cue.kind()==SceneCue.CLEAR) reset();
        }));
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            if(entity<0 || client.isPaused()) return;
            if(client.player==null || !client.player.isAlive() || client.world==null
                    || !(client.world.getEntityById(entity) instanceof TetoEntity pet) || !pet.isOwner(client.player) || !pet.isAlive()) { reset(); return; }
            if(thought>0) thought--;
            if(grief>0) {
                int elapsed=200-grief--;
                for(int i=0;i<BEATS.length;i++) if(elapsed==BEATS[i]) {
                    boolean low=i==0 || i==5 || i==9 || i==13;
                    var sound=low?SoundEvents.BLOCK_NOTE_BLOCK_BASS:SoundEvents.BLOCK_NOTE_BLOCK_HARP;
                    var player=client.player;
                    client.world.playSoundClient(player.getX(),player.getEyeY(),player.getZ(),sound.value(),SoundCategory.MUSIC,
                            (low?.32F:.24F)*(1-elapsed*.0025F),(float)Math.pow(2,NOTES[i]/12.0),false);
                }
            }
            if(grief==0 && thought==0) reset();
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR,Tetogotchi.id("reunion_thought"),(draw,ticks)->{
            if(thought<=0) return;
            var font=MinecraftClient.getInstance().textRenderer;
            var lines=font.wrapLines(Text.translatable("message.tetogotchi.reunion_thought").formatted(Formatting.ITALIC),draw.getScaledWindowWidth()-40);
            int y=draw.getScaledWindowHeight()/8,mid=draw.getScaledWindowWidth()/2;
            for(var line:lines) {
                int half=font.getWidth(line)/2+6;
                draw.fill(mid-half,y-2,mid+half,y+10,0x881f1924);
                draw.drawCenteredTextWithShadow(font,line,mid,y,0xfffff2de);
                y+=12;
            }
        });
    }
    public static void shade(ObjectPool pool) {
        if(grief<=0) return;
        int level=Math.clamp(Math.min((200-grief)/5,grief/6),0,6);
        if(level==0) return;
        var client=MinecraftClient.getInstance();
        var filter=client.getShaderLoader().loadPostEffect(Tetogotchi.id("farewell_"+level),DefaultFramebufferSet.MAIN_ONLY);
        if(filter!=null) filter.render(client.getFramebuffer(),pool);
    }
    static void reset() { grief=thought=0; entity=-1; }
}
