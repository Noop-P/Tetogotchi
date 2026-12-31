package com.tetogotchi.entity;

import java.util.UUID;

import static com.tetogotchi.entity.HomeEvening.Stage;

public final class HomeEveningCheck {
    private static final UUID OWNER = new UUID(2, 3);

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void scene(boolean married, int delay, int interrupt) {
        var evening = new HomeEvening(OWNER, 4, married, 0);
        check(!evening.current(new UUID(3, 2), 4, married, 10660, 0), "different owner");
        check(!evening.current(OWNER, 5, married, 10660, 0), "different day");
        check(!evening.current(OWNER, 4, !married, 10660, 0), "marriage changed");
        check(!evening.current(OWNER, 4, married, 11500, 0), "bedtime");
        for (int tick = 1; tick <= delay; tick++) {
            check(evening.observe(tick, TetoAction.IDLE, 0, 0) == Stage.WAIT, "started without consent");
        }
        check(evening.accept() && !evening.accept(), "accept once");
        for (int tick = 1; tick <= 240; tick++) {
            var pose = tick <= 120 ? TetoAction.SKETCH : tick > 168 ? TetoAction.WRITE_DIARY
                    : married ? TetoAction.OFFER : TetoAction.BASHFUL;
            int total = tick <= 120 ? 120 : tick <= 168 ? 48 : 72;
            int left = (tick <= 120 ? 120 : tick <= 168 ? 168 : 240) - tick;
            int now = delay + tick;
            check(evening.current(OWNER, 4, married, 10660 + now, now), "lost eligible participant");
            check(evening.owns(pose, total) && !evening.owns(pose, total + 1), "wrong pose or duration");
            if (tick == interrupt) {
                var stage = switch (tick % 3) {
                    case 0 -> evening.observe(now, TetoAction.FLINCH, total, left);
                    case 1 -> evening.observe(now + 1, pose, total, left);
                    default -> evening.observe(now, pose, total, left + 1);
                };
                check(stage == Stage.CANCELLED && !evening.accept(), "interrupted pose credited");
                return;
            }
            var stage = evening.observe(now, pose, total, left);
            check((stage == Stage.DONE) == (tick == 240), "wrong completion tick");
        }
        check(evening.observe(delay + 241, TetoAction.WRITE_DIARY, 72, 0) != Stage.DONE, "double credit");
    }

    public static void run() {
        check(!HomeEvening.canOffer(9399) && HomeEvening.canOffer(9400)
                && HomeEvening.canOffer(10660) && !HomeEvening.canOffer(10661), "invitation window");
        for (boolean married : new boolean[]{false, true}) {
            for (int delay = 0; delay < HomeEvening.ANSWER_TICKS; delay++) scene(married, delay, 0);
            for (int tick = 1; tick <= 240; tick++) scene(married, 0, tick);
        }
        System.out.println("HomeEveningCheck: 1200 completions, 480 interruptions");
    }

    public static void main(String[] args) { run(); }
}
