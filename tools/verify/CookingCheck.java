package com.tetogotchi.entity;

import com.tetogotchi.network.CookingPayload;
import net.minecraft.util.math.BlockPos;

import static com.tetogotchi.network.CookingPayload.*;

/** Run directly or via FabricProbe as entity.CookingCheck. No client or world required. */
public final class CookingCheck {
    private static void expect(boolean pass, String why) {
        if (!pass) throw new AssertionError("Cooking: " + why);
    }

    public static void main(String[] args) { run(); }

    public static void run() {
        for (int step = 1; step <= 2; step++) {
            for (int target = 32; target <= 51; target++) {
                for (Kind kind : Kind.values()) {
                    var turn = new CookingPayload(7, target, BlockPos.ORIGIN, kind, step, target);
                    int hit = switch (kind) {
                        case FIRE -> turn.center();
                        case POT -> spoke(turn, turn.center());
                        case OVEN -> turn.point(INSET + PITCH * turn.vent() + 20, 21);
                    };
                    for (int t = -1; t <= DURATION; t++) {
                        Outcome expected = t >= DURATION ? Outcome.TIMEOUT : t < target - 6 ? Outcome.EARLY
                                : t >= target + 6 ? Outcome.LATE : Outcome.HIT;
                        expect(turn.judge(t, hit) == expected, "timing");
                        if (kind == Kind.FIRE) expect(turn.inside(turn.marker(t)) == (expected == Outcome.HIT), "bar alignment");
                        if (kind == Kind.OVEN) expect(turn.heat(turn.vent(), t) == (step == 1 ? t - target : target - t), "temperature");
                    }
                    for (int bad : new int[]{Integer.MIN_VALUE, INVALID, Input.CANCEL, Input.READY, WIDTH * 90, Integer.MAX_VALUE})
                        expect(!turn.clickable(bad) && !turn.inside(bad), "invalid input");
                    expect(turn.point(-1, 0) == INVALID && turn.point(WIDTH, 0) == INVALID && turn.point(0, -1) == INVALID, "bounds");
                    expect(turn.judge(target, INVALID) == Outcome.OUTSIDE, "invalid position");
                    switch (kind) {
                        case FIRE -> {
                            expect(turn.point(0, TRACK_HEIGHT) == INVALID && !turn.clickable(WIDTH), "bar overflow");
                            for (int x = 0; x < WIDTH; x++)
                                expect(turn.inside(x) == (x >= turn.center() - 24 && x < turn.center() + 24), "bar edge");
                        }
                        case POT -> {
                            expect(turn.point(HUB, HUB) == INVALID && turn.point(HUB - INNER + 1, HUB) == INVALID
                                    && turn.point(HUB, HUB + OUTER + 1) == INVALID, "hollow ring");
                            expect(turn.point(HUB, HUB - INNER) >= 0 && turn.point(HUB + OUTER, HUB) >= 0, "ring edges");
                            expect(turn.judge(target, spoke(turn, turn.center() + 128)) == Outcome.OUTSIDE, "opposite sector");
                            expect(Math.floorMod(turn.marker(1) - turn.marker(0), WIDTH) == (step == 1 ? 4 : WIDTH - 4), "spin direction");
                        }
                        case OVEN -> {
                            for (int i = 0; i < VENTS; i++) {
                                int x = INSET + PITCH * i;
                                expect(turn.judge(target, turn.point(x, 0)) == (i == turn.vent() ? Outcome.HIT : Outcome.OUTSIDE), "wrong damper");
                                expect(turn.point(x + VENT_WIDTH, 0) == INVALID && turn.point(x, VENT_HEIGHT) == INVALID, "gaps");
                                expect(turn.point(x + VENT_WIDTH - 1, VENT_HEIGHT - 1) >= 0, "damper corner");
                            }
                        }
                    }
                }
            }
            for (int rotation = 0; rotation < WIDTH; rotation++) {
                var pot = new CookingPayload(7, rotation, BlockPos.ORIGIN, Kind.POT, step, 40);
                for (int delta = -128; delta < 128; delta++) {
                    if (Math.abs(Math.abs(delta) - RADIUS) <= 1) continue; // Pixel rounding near the two boundary rays.
                    expect(pot.inside(spoke(pot, pot.center() + delta)) == (Math.abs(delta) < RADIUS), "sector wrap");
                }
            }
        }
    }

    private static int spoke(CookingPayload pot, int angle) {
        return pot.point(HUB + (int) Math.round(31 * Math.sin(radians(angle))), HUB - (int) Math.round(31 * Math.cos(radians(angle))));
    }
}
