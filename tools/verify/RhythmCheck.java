package com.tetogotchi.entity;

import com.tetogotchi.entity.RhythmGame.Grade;

public final class RhythmCheck {
    private static void expect(boolean condition, String scenario) {
        if (!condition) throw new AssertionError("Rhythm: " + scenario);
    }

    public static void run() {
        var aligned = RhythmGame.plan(19, 120, 125, 241, 1500);
        expect(aligned != null && aligned.beatMillis(0) == 1575, "track offset after joining mid-song");
        expect(aligned.endMillis() == 17425 && aligned.total() == 16, "full song duration");
        expect(RhythmGame.plan(1, 120, 0, 0, 357).rounds() == 4, "exact fit");
        expect(RhythmGame.plan(1, 120, 0, 0, 356).rounds() == 3, "trim a whole round");
        expect(RhythmGame.plan(1, 120, 0, 0, 197).rounds() == 2, "short song");
        expect(RhythmGame.plan(1, 120, 0, 0, 196) == null, "reserve the latency tail");
        expect(RhythmGame.plan(1, 59, 0, 0, 2000) == null && RhythmGame.plan(1, 201, 0, 0, 2000) == null,
                "tempo bounds");
        expect(RhythmGame.plan(1, 100, 0, -1, 2000) == null && RhythmGame.plan(1, 100, 0, 1, 1) == null
                && RhythmGame.plan(1, 100, 0, 1, Long.MAX_VALUE) == null, "invalid song times");
        for (int bpm = 60; bpm <= 200; bpm++) checkChart(bpm);
        checkWindows();
        checkOutcome();
    }

    private static void checkChart(int bpm) {
        var server = RhythmGame.plan(bpm, bpm, 347, 1037, 3000);
        var client = new RhythmGame(bpm, bpm, server.beatMillis(0), server.rounds());
        expect(server.nearestBeat(0) == -1 && server.beatMillis(0) >= 1500, "lead-in");
        int mask = 0;
        for (int i = 0; i < server.beats(); i++) {
            int time = client.beatMillis(i);
            int lane = client.lane(i);
            double trackBeat = (1037 * 50 + time - 347) * bpm / 60_000.0;
            expect(Math.abs(trackBeat - Math.rint(trackBeat)) * 60_000 <= bpm + 0.001, "grid drift at " + bpm);
            expect(server.nearestBeat(time - RhythmGame.WINDOW_MS) == i
                    && server.nearestBeat(time + RhythmGame.WINDOW_MS) == i, "separate hit windows");
            expect(server.lane(i) == lane && server.beatMillis(i) == time, "different client chart");
            int before = server.score().judged();
            server.press(lane, time);
            if (RhythmGame.playerBeat(i)) {
                expect(client.lane(i - 4) == lane && server.score().judged() == before + 1, "echo");
            } else {
                expect(server.score().judged() == before, "demo input awarded");
                mask |= 1 << lane;
                if (i % 8 == 3) {
                    expect(mask == 15, "missing direction");
                    mask = 0;
                }
            }
        }
        server.advance(server.endMillis());
        var score = server.score();
        expect(score.won(16) && score.hits() == 16 && score.combo() == 16 && score.best() == 16
                && score.accuracy() == 100, "perfect game");
    }

    private static void checkWindows() {
        var game = new RhythmGame(7, 200, 1500, 2);
        int first = game.beatMillis(4);
        game.press(game.lane(4), first - 136);
        game.press(-1, first - 135);
        game.press(4, first - 135);
        expect(game.score().judged() == 0, "early or invalid input");
        game.press(game.lane(4), first - 135);
        expect(game.score().last() == Grade.EARLY, "early boundary");
        game.press(game.lane(4), first);
        expect(game.score().judged() == 1 && game.score().accuracy() == 55, "double press");
        game.press(game.lane(5), game.beatMillis(5) + 135);
        expect(game.score().last() == Grade.LATE && game.score().combo() == 2, "late boundary");
        game.press(game.lane(6), game.beatMillis(6) + 80);
        expect(game.score().last() == Grade.GOOD && game.score().best() == 3, "good timing");
        game.press((game.lane(7) + 1) % 4, game.beatMillis(7));
        for (int i = 0; i < 4; i++) game.press(i, game.beatMillis(7));
        expect(game.score().last() == Grade.WRONG && game.score().combo() == 0 && game.score().hits() == 3,
                "wrong direction consumes window");
        game.press(game.lane(12), game.beatMillis(12) + 136);
        expect(game.score().last() == Grade.MISS && game.score().judged() == 5, "late beyond window");
        game.advance(game.endMillis());
        expect(game.score().best() == 3 && game.score().accuracy() == 23 && !game.score().won(8), "weight misses");
    }

    private static void checkOutcome() {
        var offBeat = new RhythmGame(16, 180, 1500, 2);
        for (int i = 0; i < offBeat.beats(); i++) {
            if (RhythmGame.playerBeat(i)) offBeat.press(offBeat.lane(i), offBeat.beatMillis(i) + 125);
        }
        expect(offBeat.score().hits() == 8 && offBeat.score().accuracy() == 55 && !offBeat.score().won(8),
                "hitting every arrow late cannot win on hit count alone");
        for (int hits : new int[] {0, 11, 12, 16}) {
            var game = new RhythmGame(22, 115, 1700, 4);
            for (int i = 0; i < game.beats() && game.score().hits() < hits; i++) {
                if (RhythmGame.playerBeat(i)) game.press(game.lane(i), game.beatMillis(i));
            }
            if (hits < 16) expect(!game.score().won(16), "incomplete score");
            game.advance(game.endMillis());
            var score = game.score();
            expect(score.judged() == 16 && score.hits() == hits && score.won(16) == (hits >= 12), "win threshold");
            game.press(game.lane(31), game.beatMillis(31));
            expect(game.score().equals(score), "replay after finish");
        }
    }
}
