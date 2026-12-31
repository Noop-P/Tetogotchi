package com.tetogotchi.entity;

import java.util.Random;

/** Four beats from Teto, then the same four for the player. Times are relative to opening the duel. */
public final class RhythmGame {
    public static final int LANES = 4;
    public static final int PHRASE = 4;
    public static final int ROUND = PHRASE * 2;
    public static final int TARGET = 75;
    public static final int WINDOW_MS = 135; // Less than half a beat even at 200 BPM.
    public static final int MAX_RTT_MS = 400;
    private static final int LEAD_MS = 1500;
    private static final int MIN_ROUNDS = 2;
    private static final int MAX_ROUNDS = 4;

    public enum Grade {
        NONE(0), PERFECT(100), GOOD(80), EARLY(55), LATE(55), WRONG(0), MISS(0);

        final int points;
        Grade(int points) { this.points = points; }
    }

    public record Score(int judged, int hits, int combo, int best, int points, Grade last) {
        public static final Score EMPTY = new Score(0, 0, 0, 0, 0, Grade.NONE);

        public int accuracy() { return judged == 0 ? 0 : points / judged; }
        public boolean won(int total) { return judged == total && accuracy() >= TARGET; }

        private Score add(Grade grade) {
            int streak = grade.points == 0 ? 0 : combo + 1;
            return new Score(judged + 1, hits + (streak > 0 ? 1 : 0), streak,
                    Math.max(best, streak), points + grade.points, grade);
        }
    }

    private final int bpm;
    private final int firstMillis;
    private final int[] lanes;
    private Score score = Score.EMPTY;

    /** Select the first usable beat on the track's original grid, trimming only whole rounds. */
    public static RhythmGame plan(long seed, int bpm, int offsetMillis, long elapsedTicks, long songTicks) {
        if (bpm < 60 || bpm > 200 || elapsedTicks < 0 || elapsedTicks >= songTicks
                || songTicks > Integer.MAX_VALUE) return null;
        long elapsed = elapsedTicks * 50;
        long index = Math.max(0, Math.ceilDiv((elapsed + LEAD_MS - offsetMillis) * bpm, 60_000L));
        long first = offsetMillis + (index * 60_000 + bpm / 2) / bpm - elapsed;
        if (first > 10_000) return null;
        long remaining = (songTicks - elapsedTicks) * 50;
        for (int rounds = MAX_ROUNDS; rounds >= MIN_ROUNDS; rounds--) {
            RhythmGame game = new RhythmGame(seed, bpm, (int) first, rounds);
            if (game.endMillis() + MAX_RTT_MS + 100 <= remaining) return game;
        }
        return null;
    }

    public RhythmGame(long seed, int bpm, int firstMillis, int rounds) {
        if (bpm < 60 || bpm > 200 || firstMillis < LEAD_MS || firstMillis > 10_000
                || rounds < MIN_ROUNDS || rounds > MAX_ROUNDS) throw new IllegalArgumentException("Rhythm chart");
        this.bpm = bpm;
        this.firstMillis = firstMillis;
        lanes = new int[rounds * PHRASE];
        var random = new Random(seed);
        for (int start = 0; start < lanes.length; start += PHRASE) {
            // Shuffle all four directions and give each new call a different opening.
            for (int i = 0; i < PHRASE; i++) {
                int dest = start + random.nextInt(i + 1);
                lanes[start + i] = lanes[dest];
                lanes[dest] = i;
            }
            if (start > 0 && lanes[start] == lanes[start - PHRASE]) {
                int swap = start + 1 + random.nextInt(PHRASE - 1);
                lanes[start] = lanes[swap];
                lanes[swap] = lanes[start - PHRASE];
            }
        }
    }

    public int bpm() { return bpm; }
    public int total() { return lanes.length; }
    public int rounds() { return total() / PHRASE; }
    public int beats() { return total() * 2; }
    public Score score() { return score; }
    public int endMillis() { return beatMillis(beats() - 1) + 350; }

    // Round each absolute position once; rounding the period would accumulate phase error.
    public int beatMillis(int beat) { return firstMillis + (beat * 60_000 + bpm / 2) / bpm; }
    public int lane(int beat) { return lanes[beat / ROUND * PHRASE + beat % PHRASE]; }
    public static boolean playerBeat(int beat) { return beat >= 0 && beat % ROUND >= PHRASE; }

    public int nearestBeat(long millis) {
        return Math.clamp(Math.round((millis - firstMillis) * (bpm / 60_000.0)), -1, beats() - 1);
    }

    private int nextBeat() {
        return score.judged() / PHRASE * ROUND + PHRASE + score.judged() % PHRASE;
    }

    /** Called even without input, including after a stalled tick. */
    public void advance(long millis) {
        while (score.judged() < total() && millis > beatMillis(nextBeat()) + WINDOW_MS) {
            score = score.add(Grade.MISS);
        }
    }

    /** The first direction inside a response window consumes it, including a wrong direction. */
    public void press(int lane, long millis) {
        if (lane < 0 || lane >= LANES || millis < 0) return;
        advance(millis);
        if (score.judged() == total()) return;
        int beat = nextBeat();
        long delta = millis - beatMillis(beat);
        if (delta < -WINDOW_MS) return;
        Grade grade;
        if (lane != lane(beat)) grade = Grade.WRONG;
        else if (Math.abs(delta) <= 55) grade = Grade.PERFECT;
        else if (Math.abs(delta) <= 100) grade = Grade.GOOD;
        else grade = delta < 0 ? Grade.EARLY : Grade.LATE;
        score = score.add(grade);
    }
}
