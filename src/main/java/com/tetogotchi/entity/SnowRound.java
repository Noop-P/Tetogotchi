package com.tetogotchi.entity;

/** Tick time pauses with the integrated server. Each player has a separate streak and recovery. */
final class SnowRound {
    static final int LENGTH = 10 * 60 * 20, WINDOW = 90, FALL = 34, RECOVER = 60;
    private final long start;
    // All event times are offsets inside this round, independent of the age of the world.
    private final int[][] hits = new int[2][2];
    private final int[] count = new int[2];
    private final int[] fell = new int[2];
    private final boolean[] recovering = new boolean[2];
    private final int[] score = new int[2];

    SnowRound(long start) {
        this.start = start;
    }

    boolean active(long time) { return time >= start && time - start >= 0 && time - start < LENGTH; }
    int score(int player) { return score[player]; }
    boolean down(int player, long time) {
        return active(time) && recovering[player] && time - start >= fell[player] && time - start - fell[player] < FALL;
    }
    boolean hit(int target, long time) {
        if (!active(time)) return false;
        int tick = (int)(time - start);
        if (recovering[target] && tick - fell[target] < RECOVER) return false;
        int[] times = hits[target];
        if (count[target] > 0 && tick <= times[1]) return false;
        score[1 - target]++;
        if (count[target] == 2 && tick - times[0] <= WINDOW) {
            fell[target] = tick;
            recovering[target] = true;
            count[target] = 0;
            return true;
        }
        times[0] = times[1];
        times[1] = tick;
        count[target] = Math.min(2, count[target] + 1);
        return false;
    }
}
