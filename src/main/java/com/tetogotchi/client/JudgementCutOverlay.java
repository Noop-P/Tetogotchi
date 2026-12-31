package com.tetogotchi.client;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.JudgementCutPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

/** Two intersecting fans of light. The HUD clock follows game ticks, including pause. */
public final class JudgementCutOverlay {
    private static int entityId = -1, start;

    private JudgementCutOverlay() {}

    static void reset() { entityId = -1; }
    public static boolean active() { return entityId != -1; }

    private static boolean valid(MinecraftClient client, int id) {
        return client.world != null && client.player != null && client.player.isAlive() && !client.player.isSpectator()
                && client.world.getEntityById(id) instanceof TetoEntity pet && pet.isAlive() && pet.isOwner(client.player);
    }

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(JudgementCutPayload.ID, (payload, context) -> {
            var client = context.client();
            if (!valid(client, payload.entityId())) return;
            entityId = payload.entityId();
            start = client.player.age;
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, Tetogotchi.id("judgement_cut"), (draw, ticks) -> {
            if (!active()) return;
            var client = MinecraftClient.getInstance();
            if (!valid(client, entityId)) { reset(); return; }
            float elapsed = client.player.age - start + ticks.getTickProgress(false);
            if (elapsed < 0 || elapsed >= 16) { reset(); return; }
            int w = draw.getScaledWindowWidth(), h = draw.getScaledWindowHeight();
            float strength = client.options.getDistortionEffectScale().getValue().floatValue();
            if (client.options.hudHidden || strength <= 0) return;
            int shade = Math.round(54 * strength * Math.min(1, (16 - elapsed) / 8));
            draw.fill(0, 0, w, h, (shade << 24) | 0x170e30);
            int radius = (int) Math.ceil(Math.hypot(w, h));
            for (int i = 0; i < 24; i++) {
                float age = elapsed - i * 0.37F;
                if (age < 0 || age >= 7) continue;
                float dir = i % 2 == 0 ? 1 : -1;
                float angle = dir * (0.22F + (i * 7 % 13) * 0.068F);
                float x = w * (0.19F + (i * 17 % 23) * 0.028F);
                float y = h * (0.12F + (i * 5 % 19) * 0.042F);
                slash(draw, x, y, angle, radius, age, strength, dir < 0);
            }
        });
    }

    private static void slash(DrawContext draw, float x, float y, float angle, int radius, float age,
                              float strength, boolean reverse) {
        int tip = Math.round(radius * (2 * Math.min(1, age / 2) - 1));
        int tail = Math.round(radius * (2 * Math.max(0, age - 4) / 3 - 1));
        if (tip <= tail) return;
        int alpha = Math.round(212 * strength * Math.min(1, (7 - age) / 4));
        int tint = reverse ? 0x9c78ff : 0xff4069;
        var matrices = draw.getMatrices();
        matrices.pushMatrix();
        matrices.translate(x, y);
        matrices.rotate(reverse ? angle + (float) Math.PI : angle);
        draw.fill(tail, -2, tip, 3, ((alpha / 6) << 24) | tint);
        draw.fill(tail, -1, tip, 2, ((alpha / 2) << 24) | tint);
        draw.fill(tail, 0, tip, 1, (alpha << 24) | 0xfff3df);
        matrices.popMatrix();
    }
}
