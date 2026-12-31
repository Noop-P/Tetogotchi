package com.tetogotchi.client.screen;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.network.DeparturePage;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

public final class DepartureScreen extends Screen {
    private static DeparturePage pending;

    private DepartureScreen(DeparturePage page) { super(Text.translatable(page.key())); }
    public static boolean departed() { return pending != null; }
    public static void reset() { pending = null; }

    public static void accept(MinecraftClient client, DeparturePage page) {
        pending = page;
        ClientTetoState.reset();
        if (client.currentScreen instanceof ProgressTreeScreen || client.currentScreen instanceof RadialSkillScreen)
            client.setScreen(null);
    }

    public static boolean open(MinecraftClient client) {
        if (pending == null) return false;
        if (client.currentScreen != null || !ClientPlayNetworking.canSend(DeparturePage.ID)) return true;
        var page = pending;
        var screen = new DepartureScreen(page);
        client.setScreen(screen);
        if (client.currentScreen == screen) {
            pending = page.next();
            if (!page.equals(pending)) ClientPlayNetworking.send(page);
        }
        return true;
    }

    @Override public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        c.fill(0, 0, width, height, 0xff000000);
        var lines = textRenderer.wrapLines(title, Math.max(24, Math.min(330, width - 40)));
        int step = textRenderer.fontHeight + 5;
        int y = (height - lines.size() * step + 5) / 2;
        for (var line : lines) {
            c.drawText(textRenderer, line, (width - textRenderer.getWidth(line)) / 2, y, 0xfff2f2f2, false);
            y += step;
        }
    }
}
