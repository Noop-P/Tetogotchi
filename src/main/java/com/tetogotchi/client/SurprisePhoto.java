package com.tetogotchi.client;

import com.tetogotchi.entity.LastSurprise;
import com.tetogotchi.entity.TetoEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.block.MapColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;
import java.util.Locale;

/** Local, opt-in picture for the vanilla map. No image files or chat messages are written. */
final class SurprisePhoto {
    private static int ticks;
    private static Perspective view;
    private static boolean hidden;
    private static MinecraftServer session;
    private static int companion;
    private SurprisePhoto() {}
    static void register() {
        ClientSendMessageEvents.ALLOW_CHAT.register(message->{
            String request=message.strip().toLowerCase(Locale.ROOT).replaceFirst("^(?:тето|teto)[, ]+","");
            if(!request.equals("фото на память") && !request.equals("keepsake photo")) return true;
            var client=MinecraftClient.getInstance();
            var server=client.getServer();
            if(server==null || server.isRemote() || client.player==null || client.world==null) return true;
            int id=ClientTetoState.companionEntityId();
            var uuid=client.player.getUuid();
            server.execute(()->{
                var owner=server.getPlayerManager().getPlayer(uuid);
                if(owner==null) return;
                if(!(owner.getEntityWorld().getEntityById(id) instanceof TetoEntity pet) || !LastSurprise.photoReady(owner,pet)) {
                    owner.sendMessage(Text.translatable("message.tetogotchi.surprise_close"),true);
                    return;
                }
                client.execute(()->{ if(client.getServer()==server) begin(client,id); });
            });
            return false;
        });
        ClientTickEvents.END_CLIENT_TICK.register(SurprisePhoto::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->restore(client));
    }
    static void begin(MinecraftClient client,int id) {
        var server=client.getServer();
        if(server==null || server.isRemote() || client.player==null || session!=null || client.currentScreen!=null
                && !(client.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen)) return;
        if(client.currentScreen!=null) client.setScreen(null);
        session=server;
        companion=id;
        view=client.options.getPerspective();
        hidden=client.options.hudHidden;
        client.options.setPerspective(Perspective.THIRD_PERSON_FRONT);
        client.options.hudHidden=true;
        ticks=30;
    }
    private static void restore(MinecraftClient client) {
        if(session==null) return;
        client.options.setPerspective(view);
        client.options.hudHidden=hidden;
        session=null;
        ticks=0;
    }
    private static void tick(MinecraftClient client) {
        if(session==null) return;
        if(client.getServer()!=session || session.isRemote() || client.world==null || client.player==null || client.currentScreen!=null
                || client.options.getPerspective()!=Perspective.THIRD_PERSON_FRONT || !client.options.hudHidden
                || !(client.world.getEntityById(companion) instanceof TetoEntity pet) || !pet.isOwner(client.player)
                || client.player.distanceTo(pet)>3) { restore(client); return; }
        if(--ticks>0) return;
        var camera=client.gameRenderer.getCamera();
        var look=net.minecraft.util.math.Vec3d.fromPolar(camera.getPitch(),camera.getYaw());
        var offset=pet.getBoundingBox().getCenter().subtract(camera.getCameraPos());
        if(offset.normalize().dotProduct(look)<.89 || camera.getCameraPos().distanceTo(client.player.getEyePos())<2.7) {
            restore(client);
            client.player.sendMessage(Text.translatable("message.tetogotchi.surprise_frame"),true);
            return;
        }
        var server=session;
        var uuid=client.player.getUuid();
        int id=companion;
        try {
            ScreenshotRecorder.takeScreenshot(client.getFramebuffer(),image->{
                try(image) {
                    byte[] colors=convert(image);
                    server.execute(()->{
                        var owner=server.getPlayerManager().getPlayer(uuid);
                        if(owner!=null && owner.getEntityWorld().getEntityById(id) instanceof TetoEntity subject)
                            LastSurprise.photo(owner,subject,colors);
                    });
                }
            });
        } finally { restore(client); }
    }
    private static byte[] convert(NativeImage image) {
        int size=Math.min(image.getWidth(),image.getHeight());
        int x0=(image.getWidth()-size)/2,y0=(image.getHeight()-size)/2;
        byte[] colors=new byte[128*128];
        var palette=new int[248];
        for(int i=4;i<palette.length;i++) palette[i]=MapColor.getRenderColor(i);
        for(int i=0;i<colors.length;i++) {
            int rgb=image.getColorArgb(x0+(i%128)*size/128,y0+(i/128)*size/128);
            int best=Integer.MAX_VALUE;
            for(int j=4;j<palette.length;j++) {
                int r=((rgb>>16)&255)-((palette[j]>>16)&255),g=((rgb>>8)&255)-((palette[j]>>8)&255),b=(rgb&255)-(palette[j]&255);
                int cost=2*r*r+3*g*g+b*b;
                if(cost<best) { best=cost; colors[i]=(byte)j; }
            }
        }
        return colors;
    }
}
