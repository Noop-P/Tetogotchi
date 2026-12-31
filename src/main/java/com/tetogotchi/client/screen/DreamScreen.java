package com.tetogotchi.client.screen;

import com.tetogotchi.entity.OwnerDream;
import com.tetogotchi.registry.TetoSound;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.SleepingChatScreen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;

/** Pauses singleplayer and drives a local camera. The sleeping player never moves. */
public final class DreamScreen extends Screen {
    private static final String KEY="screen.tetogotchi.dream.";
    private static final int[][] LANES={{-1,1,0},{0,-1,1},{1,0,-1},{0,1,-1},{-1,-1,1}};
    private final DreamPath path;
    private final OwnerDream.Scene scene;
    private final Consumer<Boolean> finish;
    private final long began=Util.getMeasuringTimeMs();
    private final boolean[] keys=new boolean[4];
    private long last=began, footfall, captionUntil;
    private boolean heard, closing, returned;
    private int stage;
    private double x, z, previousX, previousZ, step;
    private Text caption;

    private DreamScreen(OwnerDream.Scene scene, Consumer<Boolean> finish) {
        super(Text.translatable(KEY+scene.story()+".title"));
        this.scene=scene;
        this.finish=finish;
        var mc=MinecraftClient.getInstance();
        path=new DreamPath(mc.world,mc.player.getBlockPos(),scene.story());
        path.build(stage,lane(),length());
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (MinecraftClient.getInstance().currentScreen instanceof DreamScreen dream) dream.path.draw(context);
        });
        OwnerDream.register((server,scene,complete)->{
            var mc=MinecraftClient.getInstance();
            mc.execute(()->{
                if (mc.getServer()!=server || !mc.isInSingleplayer() || server.isRemote() || mc.player==null || mc.world==null
                        || !mc.player.isSleeping() || mc.currentScreen!=null && !(mc.currentScreen instanceof SleepingChatScreen)) {
                    complete.accept(false);
                    return;
                }
                mc.setScreen(new DreamScreen(scene,complete));
            });
        });
    }

    @Override public boolean shouldPause() { return true; }
    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override public void renderBackground(DrawContext ctx,int mx,int my,float delta) {}
    @Override public void removed() {
        if (returned) return;
        returned=true;
        finish.accept(heard);
    }

    private void wake() {
        if (closing) return;
        closing=true;
        client.options.setPerspective(Perspective.FIRST_PERSON);
        close();
    }

    private static int key(int k) {
        return switch(k) {
            case GLFW.GLFW_KEY_W,GLFW.GLFW_KEY_UP -> 0;
            case GLFW.GLFW_KEY_S,GLFW.GLFW_KEY_DOWN -> 1;
            case GLFW.GLFW_KEY_A,GLFW.GLFW_KEY_LEFT -> 2;
            case GLFW.GLFW_KEY_D,GLFW.GLFW_KEY_RIGHT -> 3;
            default -> -1;
        };
    }

    @Override public boolean keyPressed(KeyInput input) {
        int index=key(input.key());
        if (index>=0) keys[index]=true;
        else if (input.key()==GLFW.GLFW_KEY_E || input.key()==GLFW.GLFW_KEY_ENTER) interact();
        return true;
    }

    @Override public boolean keyReleased(KeyInput input) {
        int index=key(input.key());
        if (index>=0) keys[index]=false;
        return true;
    }

    private int lane() { return LANES[scene.story()][Math.min(stage,2)]; }
    private int length() { return scene.story()==1 ? 7+stage*4 : 7; }
    public Vec3d cameraPosition() {
        double t=Math.clamp((Util.getMeasuringTimeMs()-last)/50.0,0,1);
        return path.eye(MathHelper.lerp(t,previousX,x),MathHelper.lerp(t,previousZ,z),Math.sin(step*7)*.026);
    }
    private boolean reachable() { return z>=length()-1 && Math.abs(x-lane())<.45; }
    private void cue(SoundEvent event,float pitch,float volume) {
        client.getSoundManager().play(PositionedSoundInstance.ui(event,pitch,volume));
    }
    private void interact() {
        if (!reachable() || stage>=3) return;
        String line=scene.story()+"."+stage;
        if (scene.story()==3 && stage==1 && scene.married()) line="ring";
        caption=Text.translatable(KEY+line,scene.days());
        captionUntil=Util.getMeasuringTimeMs()+3600;
        cue(stage==2 ? TetoSound.RELIEF.event.value() : SoundEvents.ITEM_BOOK_PAGE_TURN,.85F,.42F);
        stage++;
        if (stage<3) {
            previousX=previousZ=z=x=step=0;
            path.build(stage,lane(),length());
        }
    }

    @Override public void tick() {
        long now=Util.getMeasuringTimeMs();
        double dt=Math.clamp((now-last)/1000.0,0,.12);
        last=now;
        if (client.player==null || !client.player.isSleeping() || !client.isInSingleplayer()
                || client.getServer()==null || client.getServer().isRemote()) { close(); return; }
        long notice=scene.noticeSeconds()*1000L;
        if ((stage==3 && now>=captionUntil) || (heard && now-began>=notice+18000)) { wake(); return; }
        if (!heard && notice>0 && now-began>=notice) {
            heard=true;
            cue(TetoSound.NOTICE.event.value(),.93F,.5F);
        }
        if (stage==3) return;
        previousZ=z;
        previousX=x;
        z=Math.clamp(z+dt*2.25*((keys[0]?1:0)-(keys[1]?1:0)),0,length());
        x=Math.clamp(x+dt*1.8*((keys[3]?1:0)-(keys[2]?1:0)),-1.1,1.1);
        double distance=Math.abs(previousZ-z)+Math.abs(previousX-x);
        step+=distance;
        if (distance>0 && now>footfall) {
            footfall=now+430;
            cue(scene.story()==1 ? SoundEvents.BLOCK_STONE_STEP : SoundEvents.BLOCK_WOOD_STEP,.8F,.25F);
        }
    }

    @Override public void render(DrawContext c,int mx,int my,float delta) {
        long now=Util.getMeasuringTimeMs();
        int mid=width/2;
        if (stage<3 && reachable()) c.drawCenteredTextWithShadow(textRenderer,Text.translatable(KEY+"touch"),mid,height*7/10,0xffffe7bc);
        c.drawCenteredTextWithShadow(textRenderer,title,mid,12,0xffe0dce3);
        if (heard) {
            c.drawCenteredTextWithShadow(textRenderer,Text.translatable(KEY+"voice"),mid,29,0xffffd1ac);
        }
        Text line=caption!=null && now<captionUntil?caption:Text.translatable(KEY+"walk");
        int y=height-26;
        for (var part:textRenderer.wrapLines(line,Math.max(24,width-20))) {
            c.drawCenteredTextWithShadow(textRenderer,part,mid,y,0xfff1e6cf);
            y+=10;
        }
    }
}
