package com.tetogotchi.client;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoAction;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import com.tetogotchi.network.AffectionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

public final class AffectionOverlay {
    private static long start;
    private static int longKissId = -1;
    private AffectionOverlay() { }

    private static long impact;
    private static boolean right;

    static void reset() { start = impact = 0; longKissId = -1; }

    static int painAlpha(long elapsed, float distance) {
        float fade = Math.clamp(1 - elapsed / 540F, 0F, 1F);
        float edge = Math.clamp(1 - distance, 0F, 1F);
        return Math.round(164 * fade * fade * edge * edge);
    }

    static int alpha(long millis) {
        if (millis < 0 || millis >= 1800) return 0;
        double t = millis < 180 ? millis / 180.0 : (1800 - millis) / 1620.0;
        return (int) Math.round(54 * t * t * (3 - 2 * t));
    }

    private static float ease(float v) {
        float t = MathHelper.clamp(v,0,1);
        return t*t*(3-2*t);
    }

    public static float closeness(float u) {
        return ease((u-.12F)/.69F) * (1-ease((u-.81F)/.19F));
    }

    static int kissAlpha(float u) {
        return Math.round(29 * ease((u-.15F)/.09F) * (1-ease((u-.81F)/.19F)) + 76 * closeness(u));
    }

    static float progress(TetoEntity pet, float delta) {
        return pet.actionTotalTicks()<=0 ? 0 : MathHelper.clamp(1-(pet.actionTicks()-delta)/pet.actionTotalTicks(),0,1);
    }

    public static float zoom(MinecraftClient client, float delta) {
        if (client.world==null || client.player==null || longKissId<0 || !TetogotchiClientConfig.pinkEffects()
                || !(client.world.getEntityById(longKissId) instanceof TetoEntity pet) || !pet.isOwner(client.player)
                || !pet.isAlive() || !client.player.isAlive() || pet.visualAction()!=TetoAction.LONG_KISS
                || pet.squaredDistanceTo(client.player)>2.56) return 1;
        var to = pet.getEyePos().subtract(client.player.getEyePos()).normalize();
        float facing = ease(((float)client.player.getRotationVec(delta).dotProduct(to)-.68F)/.26F);
        return 1-.15F*facing*closeness(progress(pet,delta));
    }

    static int healAlpha(float u) {
        return Math.round(64 * ease((u-.42F)/.13F) * (1-ease((u-.55F)/.45F)));
    }

    private static void healing(DrawContext draw, float delta) {
        var client = MinecraftClient.getInstance();
        if (client.player==null || client.world==null || !client.player.isAlive() || !TetogotchiClientConfig.pinkEffects()
                || !(client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet)
                || !pet.isOwner(client.player) || !pet.isAlive() || pet.visualAction()!=TetoAction.BURN_WRAP
                || !pet.burnHand().wrapped() || pet.squaredDistanceTo(client.player)>9) return;
        float u = progress(pet,delta);
        if (u<=.42F || u>=1) return;
        int width=draw.getScaledWindowWidth(), height=draw.getScaledWindowHeight();
        draw.fill(0,0,width,height,(healAlpha(u)<<24)|0x26de72);
        for (int i=0;i<12;i++) {
            float delay=(i*7%12)*.012F;
            float age=(u-.42F-delay)/(.58F-delay);
            if (age<=0 || age>=1) continue;
            int opacity=Math.round(235*ease(age/.21F)*(1-ease((age-.51F)/.49F)));
            int radius=3+i%3, bar=radius>=5 ? 2 : 1;
            float edge=.062F+(i*5%7)*.043F+.017F*MathHelper.sin(5*age+i);
            int x=Math.round(width*(i%2==0 ? edge : 1-edge));
            int y=Math.round(height*(.36F+.095F*(i*7%6)-.26F*age));
            int color=(opacity<<24)|0x61ff84;
            draw.fill(x-radius,y-bar,x+radius+1,y+bar+1,color);
            draw.fill(x-bar,y-radius,x+bar+1,y-bar,color);
            draw.fill(x-bar,y+bar+1,x+bar+1,y+radius+1,color);
            draw.fill(x-bar,y-radius,x+bar+1,y-radius+1,(opacity<<24)|0xdcffdd);
        }
    }

    static void register() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR,Tetogotchi.id("bandage"),
                (draw,ticks) -> healing(draw,ticks.getTickProgress(false)));
        ClientPlayNetworking.registerGlobalReceiver(com.tetogotchi.network.SlapPayload.ID, (payload, context) -> {
            if (context.client().world == null || context.client().player == null) return;
            right = payload.right();
            impact = System.nanoTime();
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, Tetogotchi.id("impact"), (draw, ticks) -> {
            if (impact == 0) return;
            long ms = (System.nanoTime() - impact) / 1_000_000;
            if (ms >= 540) { impact = 0; return; }
            int width = draw.getScaledWindowWidth(), band = Math.max(1, width / 4);
            for (int i = 0; i < 48; i++) {
                int a = i * band / 48, b = (i + 1) * band / 48;
                int opacity = painAlpha(ms, i / 48F);
                if (opacity > 0 && b > a) draw.fill(right ? width - b : a, 0, right ? width - a : b,
                        draw.getScaledWindowHeight(), (opacity << 24) | 0xed1825);
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(AffectionPayload.ID, (payload, context) -> context.client().execute(() -> {
            var world = context.client().world;
            if (!TetogotchiClientConfig.pinkEffects() || world == null
                    || !(world.getEntityById(payload.entityId()) instanceof TetoEntity teto)) return;
            longKissId = teto.visualAction() == com.tetogotchi.entity.TetoAction.LONG_KISS ? teto.getId() : -1;
            start = System.nanoTime();
        }));
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, Tetogotchi.id("pink"), (draw, ticks) -> {
            if (start == 0) return;
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            int opacity;
            if (longKissId >= 0) {
                var world = net.minecraft.client.MinecraftClient.getInstance().world;
                if (world == null || !(world.getEntityById(longKissId) instanceof TetoEntity teto)
                        || !teto.isAlive() || teto.visualAction() != TetoAction.LONG_KISS || teto.actionTicks()<=0) {
                    start = 0; longKissId = -1; return;
                }
                opacity = kissAlpha(progress(teto,ticks.getTickProgress(false)));
            } else {
                if (elapsed >= 1800) { start = 0; return; }
                opacity = alpha(elapsed);
            }
            if (opacity > 0) draw.fill(0, 0, draw.getScaledWindowWidth(), draw.getScaledWindowHeight(), (opacity << 24) | 0xff77ac);
        });
    }
}
