package com.tetogotchi.client;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.SyncTetoStatePayload;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

import java.util.function.ToIntFunction;

/** Shared scales for the three screens and the optional in-game overlay. */
public enum TetoGauges {
    JOY("joy", 0xFFFFD166, SyncTetoStatePayload::joy),
    SADNESS("sadness", 0xFF6FA8F5, SyncTetoStatePayload::sadness),
    OFFENSE("offense", 0xFFC58AF9, SyncTetoStatePayload::offense),
    ANGER("anger", 0xFFF26A5A, SyncTetoStatePayload::anger),
    SHYNESS("shyness", 0xFFFF9EC7, SyncTetoStatePayload::shyness),
    HUNGER("hunger", 0xFFFFA24A, s -> s.hunger() * 5),
    BOOST("boost", 0xFF8FE8FF, s -> s.maxBoostBudget() > 0 ? (int)(100L * s.boostBudget() / s.maxBoostBudget()) : 0),
    FATIGUE("fatigue", 0xFFB5A0FF, SyncTetoStatePayload::fatigue),
    LOVE("love", 0xFFFF547F, SyncTetoStatePayload::love);

    public static final int WIDTH = 108;
    public static final int STEP = 14;
    private final String label;
    private final int color;
    private final ToIntFunction<SyncTetoStatePayload> value;

    TetoGauges(String key, int color, ToIntFunction<SyncTetoStatePayload> value) {
        this.label = "screen.tetogotchi.emotion." + key;
        this.color = color;
        this.value = value;
    }

    public boolean available(SyncTetoStatePayload state) {
        return this != LOVE || (state != null && state.love() >= 0);
    }

    public boolean visible() { return TetogotchiClientConfig.visible(ordinal()); }
    public Text label() { return Text.translatable(label); }

    public void draw(DrawContext ctx, TextRenderer font, SyncTetoStatePayload state, int x, int y, int width) {
        if (state == null || !available(state)) return;
        int amount = Math.clamp(value.applyAsInt(state), 0, 100);
        int tint = this == FATIGUE && amount >= 80 ? 0xFFFF8A70 : color;
        String number = this == HUNGER ? state.hunger() + "/20" : amount + (this == FATIGUE || this == LOVE ? "/100" : "%");
        int end = x + width;
        int numberX = end - font.getWidth(number);
        ctx.drawTextWithShadow(font, font.trimToWidth(label().getString(), numberX - x - 2), x, y, 0xFFF7EFF8);
        ctx.drawTextWithShadow(font, number, numberX, y, tint);
        ctx.fill(x, y + 9, end, y + 12, 0xFF51465E);
        if (amount > 0) ctx.fill(x, y + 9, x + Math.max(1, width * amount / 100), y + 12, tint);
    }

    public static void fatigue(DrawContext ctx, TextRenderer font, int x, int y, int mx, int my) {
        var state = ClientTetoState.state();
        if (state == null) return;
        FATIGUE.draw(ctx, font, state, x, y, WIDTH);
        if (mx >= x && mx < x + WIDTH && my >= y && my < y + STEP) {
            float scale = ctx.getMatrices().m00();
            ctx.drawOrderedTooltip(font, font.wrapLines(Text.translatable("screen.tetogotchi.fatigue_hint"),
                    Math.min(232, ctx.getScaledWindowWidth() / 2)), Math.round(mx * scale), Math.round(my * scale));
        }
    }

    static void register() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, Tetogotchi.id("gauges"), (draw, ticks) -> {
            var client = MinecraftClient.getInstance();
            var state = ClientTetoState.state();
            if (!TetogotchiClientConfig.showHud() || client.options.hudHidden || client.currentScreen != null || state == null
                    || client.world == null || client.player == null || !ClientTetoState.hasData()
                    || !(client.world.getEntityById(state.entityId()) instanceof TetoEntity pet) || !pet.isAlive()
                    || !pet.isOwner(client.player)) return;
            float scale = TetogotchiClientConfig.menuScale(draw.getScaledWindowWidth(), draw.getScaledWindowHeight());
            draw.getMatrices().pushMatrix();
            draw.getMatrices().scale(scale, scale);
            int x = (int) (draw.getScaledWindowWidth() / scale) - WIDTH - 8;
            int y = client.player.getStatusEffects().isEmpty() ? 8 : (int) Math.ceil(56 / scale);
            for (var gauge : values()) {
                if (!gauge.available(state) || !gauge.visible()) continue;
                draw.fill(x - 4, y - 1, x + WIDTH + 4, y + STEP - 1, 0xC4181122);
                gauge.draw(draw, client.textRenderer, state, x, y, WIDTH);
                y += STEP;
            }
            draw.getMatrices().popMatrix();
        });
    }
}
