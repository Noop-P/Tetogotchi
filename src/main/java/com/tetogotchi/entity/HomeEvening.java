package com.tetogotchi.entity;

import java.util.UUID;

/** One invitation and its uninterrupted, server-observed poses. Never resumed after a reload. */
final class HomeEvening {
    enum Stage {
        WAIT(TetoAction.IDLE, 0), DRAW(TetoAction.SKETCH, 120), HIDE(TetoAction.BASHFUL, 48),
        SHOW(TetoAction.OFFER, 48), WRITE(TetoAction.WRITE_DIARY, 72), DONE(null, 0), CANCELLED(null, 0);

        final TetoAction action;
        final int ticks;

        Stage(TetoAction action, int ticks) {
            this.action = action;
            this.ticks = ticks;
        }
    }

    static final int ANSWER_TICKS = 600;
    private static final int DURATION = Stage.DRAW.ticks + Stage.SHOW.ticks + Stage.WRITE.ticks;
    private final UUID owner;
    private final long day;
    private final boolean married;
    private long lastTick;
    private Stage stage = Stage.WAIT;
    private int remaining;

    HomeEvening(UUID owner, long day, boolean married, long now) {
        this.owner = owner;
        this.day = day;
        this.married = married;
        lastTick = now;
    }

    static boolean canOffer(int time) {
        return time >= 9400 && time + ANSWER_TICKS + DURATION <= 11500;
    }

    boolean current(UUID player, long date, boolean paired, int time, long now) {
        return owner.equals(player) && day == date && married == paired && time >= 9400 && time < 11500
                && (now == lastTick || now == lastTick + 1);
    }

    Stage stage() { return stage; }

    boolean accept() {
        if (stage != Stage.WAIT) return false;
        stage = Stage.DRAW;
        remaining = stage.ticks;
        return true;
    }

    boolean owns(TetoAction action, int total) {
        return stage.ticks > 0 && stage.action == action && stage.ticks == total;
    }

    Stage observe(long now, TetoAction action, int total, int left) {
        if (now != lastTick + 1 || action != stage.action || total != stage.ticks || stage.action == null)
            return stage = Stage.CANCELLED;
        lastTick = now;
        if (stage == Stage.WAIT) return stage;
        if (left != --remaining) return stage = Stage.CANCELLED;
        if (remaining == 0) {
            stage = switch (stage) {
                case DRAW -> married ? Stage.SHOW : Stage.HIDE;
                case HIDE, SHOW -> Stage.WRITE;
                case WRITE -> Stage.DONE;
                default -> throw new IllegalStateException("No pose in " + stage);
            };
            remaining = stage.ticks;
        }
        return stage;
    }
}
