package com.tetogotchi.entity;

import com.tetogotchi.entity.TetoOutfit.Phase;
import com.tetogotchi.entity.TetoOutfit.State;

/** Deterministic server rules; no game bootstrap, clock, test framework or random seed required. */
public final class OutfitCheck {
    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void advance(State state, int ticks) {
        for (int i = 0; i < ticks; i++) state.tick();
    }

    private static void start(State state) {
        advance(state, state.due - 1);
        expect(!state.start(), "early request");
        state.tick();
        expect(state.start() && state.busy() && !state.intrude(), "asking for space is not changing");
        advance(state, 19);
        expect(!state.beginChange(64, true), "no time to step away");
        state.tick();
        expect(!state.beginChange(35, true) && !state.beginChange(15, false), "too close");
        expect(state.beginChange(36, true), "owner stepped away");
    }

    private static void outfits() {
        var state = new State();
        expect(state.due == 48000 && !state.pink && !state.busy(), "initial state");
        for (int i = 0; i < 10; i++) {
            start(state);
            boolean oldSkin = state.pink;
            int days = 2 + i % 3;
            advance(state, 59);
            expect(!state.change(days) && state.pink == oldSkin, "premature skin swap");
            state.tick();
            expect(state.change(days) && !state.change(days) && state.pink != oldSkin, "one swap");
            expect(state.phase == Phase.RETURN && !state.intrude(), "return is safe");
            expect(state.due == (i == 8 ? 7 : days) * 24000, "outfit interval");
            int stale = state.id;
            state.enter(Phase.RATE, 600);
            expect(!state.intrude() && !state.rate(stale, true), "stale rating");
            expect(state.rate(state.id, state.pink) && !state.rate(state.id, true), "single vote");
            expect(state.classicLikes == 0 && state.pinkLikes == Math.min(4, 1 + i / 2), "independent votes");
            if (i == 6) expect(state.due == 168000, "fourth compliment must extend current outfit");
        }
        state.enter(Phase.RATE, 1);
        state.tick();
        expect(!state.rate(state.id, true), "expired vote");
        state.cancel();
        expect(!state.busy() && !state.angry(), "cancelled review");
    }

    private static void privacy() {
        var state = new State();
        start(state);
        state.cancel();
        expect(!state.pink && !state.busy() && !state.angry() && state.due > 0, "ordinary stop");
        advance(state, state.due);
        expect(state.start(), "retry");
        advance(state, 20);
        expect(state.beginChange(16, false), "behind cover");
        expect(state.intrude() && !state.pink && !state.busy() && state.angry(), "interrupted change");
        expect(!state.intrude() && !state.apologize() && !state.promise(state.id), "gold required");
        state.cancel();
        advance(state, 200000);
        expect(state.angry() && !state.start() && !state.change(2), "stop or elapsed time bypassed anger");
        expect(state.pay() && !state.pay(), "only one ingot");
        int old = state.id;
        for (int i = 1; i <= 3; i++) {
            expect(!state.promise(old) && state.apologize(), "separate apology " + i);
            state.cancel();
            expect(state.angry() && !state.apologize(), "spam or stop");
            if (i == 3) break;
            advance(state, 19);
            state.restore(state.phase.name(), state.left);
            expect(!state.apologize() && !state.pay(), "reload bypassed cooldown or lost gold");
            state.tick();
        }
        expect(!state.promise(old) && !state.rate(state.id, true), "wrong question");
        int stale = state.id;
        state.restore("PROMISE", 0);
        expect(!state.promise(stale) && state.promise(state.id) && !state.promise(state.id), "stale or repeated promise");
        expect(state.phase == Phase.HUG && state.busy() && !state.angry(), "reconciliation");
        state.restore("CHANGE", 30);
        expect(!state.busy() && !state.intrude() && !state.change(3), "unverified privacy after reload");
        state.restore("RATE", 200);
        expect(state.phase == Phase.RETURN && !state.rate(state.id, true), "reissue rating in person");
    }

    public static void main(String[] args) { run(); }

    public static void run() {
        outfits();
        privacy();
        System.out.println("OutfitCheck: timers, privacy, votes, stop, reload, apologies and promise OK");
    }
}
