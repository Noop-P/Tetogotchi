package com.tetogotchi.client.screen;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.CookingPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Arm;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.tetogotchi.network.CookingPayload.*;

/** The world remains visible. Only a left click on the active play area submits an attempt. */
public final class CookingScreen extends TetoMenuScreen {
    public static final int TRACK_Y = 34, TRACK_HEIGHT = CookingPayload.TRACK_HEIGHT;
    private static final int FEEDBACK_TICKS = 18;
    private static final int INK = 0xFF1B1117, CREAM = 0xFFFFF1DB, GOLD = 0xFFFFCF73;
    private static final int MINT = 0xFF82FFCD, ROSE = 0xFFFF93A0;
    private static final String KEY = "screen.tetogotchi.cooking.";
    private final CookingPayload prompt;
    private final ItemStack stove, tool;
    private int ticks, feedbackTicks;
    private int pressed = -1;
    private float pressedAt;
    private Outcome result;
    private record Span(int x, int y, int end) {}
    private final List<Span> sector = new ArrayList<>();

    private CookingScreen(CookingPayload prompt, ItemStack stove) {
        super(Text.translatable(KEY + prompt.action()));
        this.prompt = prompt;
        this.stove = stove;
        tool = new ItemStack(switch (prompt.kind()) {
            case FIRE -> prompt.step() == 2 ? Items.BOWL : Items.STICK;
            case POT -> prompt.step() == 2 ? Items.BOWL : Items.WOODEN_SHOVEL;
            case OVEN -> prompt.step() == 2 ? Items.HEAVY_WEIGHTED_PRESSURE_PLATE : Items.LEVER;
        });
        // Rasterize once with the same pixel predicate the server uses, including across twelve o'clock.
        if (prompt.pot()) for (int y = HUB - OUTER; y <= HUB + OUTER; y++) {
            int from = -1;
            for (int x = HUB - OUTER; x <= HUB + OUTER + 1; x++) {
                if (prompt.inside(y * WIDTH + x)) {
                    if (from < 0) from = x;
                } else if (from >= 0) {
                    sector.add(new Span(from, y, x));
                    from = -1;
                }
            }
        }
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(CookingPayload.ID, (prompt, context) -> {
            var client = context.client();
            if (!ClientPlayNetworking.canSend(Input.ID)) return;
            if (client.currentScreen instanceof CookingScreen current) {
                if (current.prompt.turnId() == prompt.turnId()) return;
                if (current.result != null) current.close();
            }
            if (client.player == null || !client.player.isAlive() || client.world == null
                    || !(client.world.getEntityById(prompt.entityId()) instanceof TetoEntity)
                    || client.currentScreen != null && !(client.currentScreen instanceof ChatScreen)) {
                send(prompt, Input.CANCEL);
                return;
            }
            var block = client.world.getBlockState(prompt.station()).getBlock();
            client.setScreen(new CookingScreen(prompt, new ItemStack(block)));
            send(prompt, Input.READY);
        });
        ClientPlayNetworking.registerGlobalReceiver(CookingPayload.Result.ID, (update, context) -> {
            if (context.client().currentScreen instanceof CookingScreen screen && screen.result == null && screen.prompt.turnId() == update.turnId()) {
                screen.result = update.outcome();
                if (screen.result == Outcome.CANCELLED) screen.close();
            }
        });
    }

    private static void send(CookingPayload prompt, int position) {
        ClientPlayNetworking.send(new Input(prompt.entityId(), prompt.turnId(), prompt.station(), position));
    }

    @Override public boolean shouldPause() { return false; }

    @Override public void tick() {
        if (client.player == null || !client.player.isAlive() || client.world == null
                || !(client.world.getEntityById(prompt.entityId()) instanceof TetoEntity)) {
            close();
        } else if (result != null) {
            if (++feedbackTicks >= FEEDBACK_TICKS) close();
        } else if (++ticks > CookingPayload.DURATION + 100) close();
    }

    @Override public void removed() {
        if (result == null && client.getNetworkHandler() != null && ClientPlayNetworking.canSend(Input.ID))
            send(prompt, Input.CANCEL);
        super.removed();
    }

    public int trackLeft() { return width / 2 - 98; }
    public int boardTop() { return prompt.pot() ? 16 : TRACK_Y; }

    @Override public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT || result != null || pressed >= 0 || ticks >= DURATION) return false;
        var point = local(click);
        if (!Double.isFinite(point.x()) || !Double.isFinite(point.y())) return false;
        int position = prompt.point((int) Math.floor(point.x() - trackLeft()), (int) Math.floor(point.y() - boardTop()));
        if (position == INVALID) return false;
        if (!ClientPlayNetworking.canSend(Input.ID)) { close(); return true; }
        pressed = position;
        pressedAt = age();
        send(prompt, position);
        return true;
    }

    private float age() { return ticks + client.getRenderTickCounter().getTickProgress(false); }

    @Override protected void drawPanel(DrawContext draw, int mx, int my, float delta) {
        int left = trackLeft() - 70, right = trackLeft() + WIDTH + 10;
        int bottom = prompt.kind() == Kind.FIRE ? 85 : 111;
        draw.fill(left, 9, right, bottom, INK);
        draw.fill(left - 2, 12, right + 2, bottom - 3, INK);
        draw.fill(left + 1, 12, right - 1, bottom - 3, 0xFF38232A);
        draw.fill(left + 2, 11, right - 2, 13, GOLD);
        draw.fill(left + 62, 19, left + 63, bottom - 9, 0xFF76504A);
    }

    @Override protected void drawControls(DrawContext draw, int mx, int my, float delta) {
        int x = trackLeft(), y = boardTop(), end = x + WIDTH;
        float fraction = client.getRenderTickCounter().getTickProgress(false);
        float age = pressed >= 0 ? pressedAt : Math.min(DURATION, ticks + fraction);
        boolean now = prompt.onTime(age) && pressed < 0 && result == null;
        int color = result == null ? now ? MINT : GOLD : result == Outcome.HIT ? MINT : ROSE;
        int textX = x + (prompt.pot() ? 96 : 0);
        draw.drawTextWithShadow(textRenderer, Text.literal(prompt.step() + "/2  ").append(title), textX, prompt.pot() ? 25 : 19, CREAM);
        if (result == null) {
            Text cancel = Text.translatable(KEY + "cancel");
            draw.drawTextWithShadow(textRenderer, cancel, end - textRenderer.getWidth(cancel), prompt.pot() ? 88 : 19, 0xFFE4C4BC);
        }
        switch (prompt.kind()) {
            case FIRE -> drawBar(draw, x, y, prompt.marker(age), now, color);
            case POT -> drawPot(draw, x, y, prompt.marker(age), now, color);
            case OVEN -> drawVents(draw, x, y, age, mx, my, now, color);
        }
        if (pressed >= 0 && prompt.kind() != Kind.FIRE) {
            int px = x + pressed % WIDTH, py = y + pressed / WIDTH;
            draw.drawStrokedRectangle(px - 3, py - 3, 7, 7, INK);
            draw.drawStrokedRectangle(px - 2, py - 2, 5, 5, color);
        }
        String message = result != null ? result.name().toLowerCase(Locale.ROOT)
                : pressed >= 0 ? "sent" : now ? prompt.pot() ? "now_pot" : prompt.kind() == Kind.OVEN ? "now_oven" : "now"
                : prompt.kind() == Kind.FIRE ? "hint" : "hint_" + prompt.action();
        var hint = Text.translatable(KEY + message);
        if (prompt.kind() == Kind.FIRE) draw.drawCenteredTextWithShadow(textRenderer, hint, (x + end) / 2, 68, color);
        else draw.drawWrappedTextWithShadow(textRenderer, hint, textX, prompt.pot() ? 43 : 84, end - textX, color);
        drawCook(draw, x - 62, age, feedbackTicks + fraction);
    }

    private void drawBar(DrawContext draw, int x, int y, int marker, boolean now, int color) {
        int end = x + WIDTH, bottom = y + TRACK_HEIGHT;
        int from = x + prompt.center() - RADIUS, to = from + 2 * RADIUS;
        draw.fill(x - 2, y - 2, end + 2, bottom + 2, INK);
        draw.fill(x, y, end, bottom, 0xFF663737);
        for (int i = x + 8; i < end; i += 8) draw.fill(i, bottom - ((i - x) % 32 == 0 ? 7 : 3), i + 1, bottom, 0xFFB36D56);
        draw.fill(from, y, to, bottom, now ? 0xFF28866B : 0xFF1E514F);
        draw.fill(from, y - 2, from + 2, bottom + 2, color);
        draw.fill(to - 2, y - 2, to, bottom + 2, color);
        draw.fill(from, y, to, y + 2, color);
        draw.fill(from, bottom - 2, to, bottom, color);
        int cursor = x + marker;
        draw.fill(cursor - 2, y - 3, cursor + 3, bottom + 3, INK);
        draw.fill(cursor - 1, y - 2, cursor + 2, bottom + 2, CREAM);
        for (int row = 0; row < 5; row++) draw.fill(cursor - 5 + row, y + row, cursor + 6 - row, y + row + 1, CREAM);
        if (pressed >= 0) draw.fill(x + pressed - 2, bottom - 5, x + pressed + 3, bottom, color);
    }

    private static void disk(DrawContext draw, int x, int y, int radius, int color) {
        for (int row = -radius; row <= radius; row++) {
            int half = (int) Math.sqrt(radius * radius - row * row);
            draw.fill(x - half, y + row, x + half + 1, y + row + 1, color);
        }
    }

    private void drawPot(DrawContext draw, int x, int y, int marker, boolean now, int color) {
        int cx = x + HUB, cy = y + HUB;
        disk(draw, cx, cy, OUTER + 3, INK);
        disk(draw, cx, cy, OUTER + 2, 0xFFA67556);
        disk(draw, cx, cy, OUTER, 0xFF763F30);
        disk(draw, cx, cy, INNER - 1, 0xFF4C2724);
        for (Span row : sector) draw.fill(x + row.x, y + row.y, x + row.end, y + row.y + 1, now ? MINT : 0xFF379F8A);
        var matrices = draw.getMatrices();
        matrices.pushMatrix();
        matrices.translate(cx + .5F, cy + .5F);
        matrices.rotate((float) radians(marker));
        draw.fill(-2, -29, 2, 9, INK);
        draw.fill(-1, -29, 1, 8, CREAM);
        disk(draw, 0, -29, 6, INK);
        disk(draw, 0, -29, 5, CREAM);
        disk(draw, 0, -29, 3, color);
        matrices.popMatrix();
    }

    private void drawVents(DrawContext draw, int x, int y, float age, int mx, int my, boolean now, int color) {
        for (int i = 0; i < VENTS; i++) {
            int left = x + INSET + i * PITCH, right = left + VENT_WIDTH, bottom = y + VENT_HEIGHT;
            boolean selected = i == prompt.vent();
            boolean hover = mx >= left && mx < right && my >= y && my < bottom;
            int mid = y + VENT_HEIGHT / 2;
            int level = mid - Math.clamp(Math.round(prompt.heat(i, age)), -19, 19);
            draw.fill(left, y, right, bottom, INK);
            draw.fill(left + 3, level, right - 3, bottom - 3, selected ? 0xFFD65B2E : 0xFF743932);
            for (int bar = y + 5; bar < bottom - 3; bar += 6) draw.fill(left + 4, bar, right - 4, bar + 2, 0xFF39262A);
            if (selected) {
                draw.fill(left + 3, mid - 6, right - 3, mid + 6, now ? 0xFF28866B : 0xFF1E514F);
                draw.fill(left + 3, mid - 6, right - 3, mid - 5, MINT);
                draw.fill(left + 3, mid + 5, right - 3, mid + 6, MINT);
                draw.drawStrokedRectangle(left + 1, y + 1, VENT_WIDTH - 2, VENT_HEIGHT - 2, color);
            }
            draw.fill(left + 4, level - 1, right - 4, level + 1, selected ? CREAM : 0xFFAC7562);
            draw.drawStrokedRectangle(left, y, VENT_WIDTH, VENT_HEIGHT, selected ? color : 0xFF875853);
            if (hover && pressed < 0) draw.drawStrokedRectangle(left - 2, y - 2, VENT_WIDTH + 4, VENT_HEIGHT + 4, CREAM);
        }
    }

    /** A small cutout from the player's skin: stir, flip, or raise the bowl on the server's cue. */
    private void drawCook(DrawContext draw, int x, float age, float feedback) {
        var skin = client.player.getSkin();
        var texture = skin.body().texturePath();
        boolean right = client.player.getMainArm() == Arm.RIGHT;
        int arm = skin.model() == PlayerSkinType.SLIM ? 3 : 4;
        float phase = (float) Math.PI * Math.min(1, feedback / FEEDBACK_TICKS);
        float reach = result == Outcome.HIT ? (float) Math.sin(phase) : 0;
        float recoil = result != null && result != Outcome.HIT ? (float) Math.sin(phase) : 0;
        float stir = reach * (float) Math.sin(phase * 4);
        boolean tray = prompt.kind() == Kind.OVEN && prompt.step() == 2;
        float angle = switch (prompt.kind()) {
            case FIRE -> (prompt.step() == 2 ? -1.32F : -0.94F) * reach;
            case POT -> prompt.step() == 1 ? 0.46F * stir : -0.85F * reach + 0.25F * stir;
            case OVEN -> tray ? -0.24F * reach : 0.82F * reach;
        };
        int bob = (int) Math.round(Math.sin(age * 0.2) + 3 * reach - 4 * recoil);
        var matrices = draw.getMatrices();
        matrices.pushMatrix();
        matrices.translate(x + 28, 49);
        matrices.scale(1.5F, 1.5F);
        draw.drawItem(stove, 0, 0);
        matrices.popMatrix();
        draw.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x + 1, 44, 20, 20, 16, 24, 8, 12, 64, 64);
        draw.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x + 1, 44, 20, 36, 16, 24, 8, 12, 64, 64);
        draw.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x + bob, 26 + bob, 8, 8, 18, 18, 8, 8, 64, 64);
        draw.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x + bob - 1, 25 + bob, 40, 8, 20, 20, 8, 8, 64, 64);
        matrices.pushMatrix();
        matrices.translate(x + 15 + (tray ? -7 : 3) * reach, 47 + bob - (tray ? 6 : 0) * reach);
        matrices.rotate(-1.13F + angle + 0.72F * recoil);
        draw.drawTexture(RenderPipelines.GUI_TEXTURED, texture, -arm, -2, right ? 44 : 36, right ? 20 : 52,
                arm * 2, 24, arm, 12, 64, 64);
        draw.drawTexture(RenderPipelines.GUI_TEXTURED, texture, -arm, -2, right ? 44 : 52, right ? 36 : 52,
                arm * 2, 24, arm, 12, 64, 64);
        matrices.translate(0, 19);
        matrices.rotate(prompt.step() == 2 ? 1.13F - angle : 2.32F + stir);
        draw.drawItem(tool, -3, -12);
        matrices.popMatrix();
    }
}
