package com.tetogotchi.client.screen;

import com.tetogotchi.entity.RhythmGame;
import com.tetogotchi.entity.RhythmGame.Grade;
import com.tetogotchi.entity.RhythmGame.Score;
import com.tetogotchi.network.RhythmPayload.Input;
import com.tetogotchi.network.RhythmPayload.Open;
import com.tetogotchi.network.RhythmPayload.Status;
import com.tetogotchi.network.RhythmPayload.Update;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

/** A narrow playfield on the right leaves the companion and the jukebox in view. */
public final class RhythmScreen extends TetoMenuScreen {
    private static final int TETO = 0xFFFF89A6;
    private static final int PLAYER = 0xFF79F2CE;
    private static final int GOLD = 0xFFFFD37D;
    private static final int INK = 0xFF130E1E;
    private static final int TEXT = 0xFFFFF2FB;
    private static final int DIM = 0xFFCDBCD9;
    private static final int[] LANE_COLOR = {0xFFED90FF, 0xFF69D9FF, 0xFF8DF782, 0xFFFF896D};
    private static final int TARGET_Y = 140;

    private final long session;
    private final RhythmGame game;
    private final long openedAt;

    public RhythmGame chart() { return game; }
    public long elapsedMillis() { return Util.getMeasuringTimeMs() - openedAt; }
    private final boolean[] held = new boolean[RhythmGame.LANES];
    private final long[] litUntil = new long[RhythmGame.LANES];
    private Score score = Score.EMPTY;
    private long gradeUntil;
    private boolean finished;

    private RhythmScreen(Open open) {
        super(Text.translatable("screen.tetogotchi.rhythm.title"));
        session = open.session();
        game = new RhythmGame(session, open.bpm(), open.firstMillis(), open.rounds());
        openedAt = Util.getMeasuringTimeMs();
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(Open.ID, (open, context) -> {
            var client = context.client();
            if (!ClientPlayNetworking.canSend(Input.ID)) return;
            var current = client.currentScreen;
            if (client.world == null || client.player == null || !client.player.isAlive()
                    || (current != null && !(current instanceof ChatScreen) && !(current instanceof TetoMenuScreen))) {
                ClientPlayNetworking.send(new Input(open.session(), Input.CANCEL));
                return;
            }
            var screen = new RhythmScreen(open);
            ClientPlayNetworking.send(new Input(open.session(), Input.READY));
            client.setScreen(screen);
        });
        ClientPlayNetworking.registerGlobalReceiver(Update.ID, (update, context) -> {
            if (context.client().currentScreen instanceof RhythmScreen screen && screen.session == update.session()) {
                screen.score = update.score();
                screen.gradeUntil = Util.getMeasuringTimeMs() + 550;
                screen.finished = update.status() != Status.PLAYING;
                if (update.status() == Status.CANCELLED) screen.close();
            }
        });
    }

    @Override public boolean shouldPause() { return false; }

    @Override public void removed() {
        if (!finished && client.getNetworkHandler() != null && ClientPlayNetworking.canSend(Input.ID)) {
            ClientPlayNetworking.send(new Input(session, Input.CANCEL));
        }
        super.removed();
    }

    private static int lane(KeyInput key) {
        return switch (key.key()) {
            case GLFW.GLFW_KEY_LEFT -> 0;
            case GLFW.GLFW_KEY_DOWN -> 1;
            case GLFW.GLFW_KEY_UP -> 2;
            case GLFW.GLFW_KEY_RIGHT -> 3;
            default -> -1;
        };
    }

    @Override public boolean keyPressed(KeyInput key) {
        if (finished && (key.key() == GLFW.GLFW_KEY_ENTER || key.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            close();
            return true;
        }
        int lane = lane(key);
        if (lane < 0) return super.keyPressed(key); // Escape also runs removed().
        if (!finished && !held[lane]) {
            held[lane] = true;
            long now = Util.getMeasuringTimeMs();
            litUntil[lane] = now + 100;
            if (RhythmGame.playerBeat(game.nearestBeat(now - openedAt)) && ClientPlayNetworking.canSend(Input.ID)) {
                ClientPlayNetworking.send(new Input(session, lane));
            }
        }
        return true;
    }

    @Override public boolean keyReleased(KeyInput key) {
        int lane = lane(key);
        if (lane < 0) return super.keyReleased(key);
        held[lane] = false;
        return true;
    }

    @Override protected void drawPanel(DrawContext context, int mx, int my, float delta) {
        int x = width - 90;
        int h = finished ? 122 : 222;
        int y = (height - h) / 2;
        context.fill(x - 76, y, x + 76, y + h, INK);
        context.fill(x - 78, y + 2, x + 78, y + h - 2, INK);
        context.fill(x - 75, y + 3, x + 75, y + h - 3, 0xFF2A1F37);
        context.fill(x - 75, y + 1, x, y + 3, TETO);
        context.fill(x, y + 1, x + 75, y + 3, PLAYER);
        if (!finished) {
            for (int lane = 0; lane < RhythmGame.LANES; lane++) {
                int cx = laneX(x, lane);
                context.fill(cx - 15, y + 48, cx + 15, y + 155, INK);
            }
        }
    }

    @Override protected void drawControls(DrawContext context, int mx, int my, float delta) {
        int x = width - 90;
        if (finished) {
            drawResult(context, x, (height - 122) / 2);
            return;
        }
        long now = Util.getMeasuringTimeMs();
        long elapsed = now - openedAt;
        int beat = game.nearestBeat(elapsed);
        int y = (height - 222) / 2;
        int round = Math.max(beat, 0) / RhythmGame.ROUND + 1;
        context.drawTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.round", round, game.rounds()), x - 66, y + 10, DIM);
        right(context, Text.translatable("screen.tetogotchi.rhythm.tempo", game.bpm()), x + 66, y + 10, DIM);
        boolean player = RhythmGame.playerBeat(beat);
        Text turn = beat < 0 ? Text.translatable("screen.tetogotchi.rhythm.ready", (game.beatMillis(0) - elapsed + 999) / 1000)
                : player ? Text.translatable("screen.tetogotchi.rhythm.player") : Text.translatable("screen.tetogotchi.rhythm.teto");
        context.drawCenteredTextWithShadow(textRenderer, turn, x, y + 24, player ? PLAYER : TETO);
        for (int i = 0; i < RhythmGame.ROUND; i++) {
            int left = x - 66 + i * 16 + (i >= RhythmGame.PHRASE ? 6 : 0);
            boolean active = i == beat % RhythmGame.ROUND;
            int color = RhythmGame.playerBeat(i) ? PLAYER : TETO;
            context.fill(left, y + (active ? 36 : 38), left + 14, y + 42, active ? TEXT : color);
        }
        drawNotes(context, x, y, now, elapsed, beat);
        drawScore(context, x, y, now, player);
    }

    private static int laneX(int x, int lane) { return x - 48 + lane * 32; }

    private void drawNotes(DrawContext context, int x, int y, long now, long elapsed, int beat) {
        int line = y + TARGET_Y;
        long sinceBeat = beat < 0 ? -1 : elapsed - game.beatMillis(beat);
        boolean pulse = sinceBeat >= 0 && sinceBeat < 110;
        int turn = RhythmGame.playerBeat(beat) ? PLAYER : TETO;
        context.fill(x - 66, line - 1, x + 66, line + 1, pulse ? turn : 0xFF786688);
        for (int lane = 0; lane < RhythmGame.LANES; lane++) {
            int cx = laneX(x, lane);
            boolean demo = pulse && !RhythmGame.playerBeat(beat) && game.lane(beat) == lane;
            int color = demo || held[lane] || now < litUntil[lane] ? TEXT : LANE_COLOR[lane];
            context.fill(cx - 12, line - 12, cx + 12, line + 12, color);
            context.fill(cx - 10, line - 10, cx + 10, line + 10, INK);
            arrow(context, cx, line, lane, color);
        }
        int travel = Math.clamp(180_000 / game.bpm(), 980, 1500);
        for (int i = 0; i < game.beats(); i++) {
            long until = game.beatMillis(i) - elapsed;
            if (until > travel) break;
            if (until < -110) continue;
            int lane = game.lane(i);
            int cy = line - (int) (Math.max(0, until) * 82 / travel);
            int cx = laneX(x, lane);
            int turnColor = RhythmGame.playerBeat(i) ? PLAYER : TETO;
            context.fill(cx - 8, cy + 8, cx + 8, cy + 10, turnColor);
            arrow(context, cx, cy + 2, lane, INK);
            arrow(context, cx, cy, lane, until <= 0 ? TEXT : LANE_COLOR[lane]);
        }
    }

    // Draw the same seven-pixel silhouette along either axis, independent of the resource pack's font.
    private static void arrow(DrawContext context, int x, int y, int lane, int color) {
        for (int row = 0; row < 7; row++) {
            int half = row < 4 ? 1 + row * 2 : 3;
            int d = (lane == 0 || lane == 2 ? row : 6 - row) * 2 - 7;
            if (lane == 0 || lane == 3) context.fill(x + d, y - half, x + d + 2, y + half, color);
            else context.fill(x - half, y + d, x + half, y + d + 2, color);
        }
    }

    private void drawScore(DrawContext context, int x, int y, long now, boolean player) {
        if (now < gradeUntil) {
            Grade grade = score.last();
            int color = switch (grade) {
                case PERFECT, GOOD -> PLAYER;
                case EARLY, LATE -> GOLD;
                default -> TETO;
            };
            context.drawCenteredTextWithShadow(textRenderer, gradeText(grade), x, y + 161, color);
        } else {
            Text hint = player ? Text.translatable("screen.tetogotchi.rhythm.tap") : Text.translatable("screen.tetogotchi.rhythm.watch");
            context.drawCenteredTextWithShadow(textRenderer, hint, x, y + 161, TEXT);
        }
        context.drawTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.combo", score.combo()), x - 66, y + 178, TEXT);
        right(context, Text.literal(score.judged() == 0 ? "–" : score.accuracy() + "%"), x + 66, y + 178, TEXT);
        accuracyBar(context, x, y + 191);
        context.drawTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.target", RhythmGame.TARGET + "%"), x - 66, y + 204, GOLD);
        right(context, Text.translatable("screen.tetogotchi.rhythm.cancel"), x + 66, y + 204, DIM);
    }

    private static Text gradeText(Grade grade) {
        return switch (grade) {
            case PERFECT -> Text.translatable("screen.tetogotchi.rhythm.perfect");
            case GOOD -> Text.translatable("screen.tetogotchi.rhythm.good");
            case EARLY -> Text.translatable("screen.tetogotchi.rhythm.early");
            case LATE -> Text.translatable("screen.tetogotchi.rhythm.late");
            case WRONG -> Text.translatable("screen.tetogotchi.rhythm.wrong");
            case MISS -> Text.translatable("screen.tetogotchi.rhythm.miss");
            case NONE -> Text.empty();
        };
    }

    private void accuracyBar(DrawContext context, int x, int y) {
        int left = x - 66;
        int marker = left + 132 * RhythmGame.TARGET / 100;
        context.fill(left, y, x + 66, y + 5, INK);
        context.fill(left, y, left + 132 * score.accuracy() / 100, y + 5, score.accuracy() >= RhythmGame.TARGET ? PLAYER : TETO);
        context.fill(marker - 1, y - 2, marker + 1, y + 7, GOLD);
    }

    private void drawResult(DrawContext context, int x, int y) {
        boolean won = score.won(game.total());
        Text result = won ? Text.translatable("screen.tetogotchi.rhythm.win") : Text.translatable("screen.tetogotchi.rhythm.loss");
        context.drawCenteredTextWithShadow(textRenderer, result, x, y + 13, won ? PLAYER : TETO);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.accuracy", score.accuracy() + "%"), x, y + 31, TEXT);
        accuracyBar(context, x, y + 45);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.hits", score.hits(), game.total()), x, y + 61, TEXT);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.best", score.best()), x, y + 77, GOLD);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("screen.tetogotchi.rhythm.close"), x, y + 101, DIM);
    }

    private void right(DrawContext context, Text label, int x, int y, int color) {
        context.drawTextWithShadow(textRenderer, label, x - textRenderer.getWidth(label), y, color);
    }
}
