package com.tetogotchi.entity;

/** Times are server ticks. Only an observed night skip may advance recovery in bulk. */
final class ColdProgress {
    static final int LIMIT = 3600;
    private int exposure, elapsed, duration, care;

    int exposure() { return exposure; }
    int elapsed() { return elapsed; }
    int duration() { return duration; }
    int care() { return care; }
    boolean sick() { return duration > 0; }

    int stage() {
        if (!sick()) return 0;
        int percent = elapsed * 100 / duration;
        if (percent < 15) return 1;
        if (percent < 35) return 2;
        if (percent < 70) return 3;
        return 4;
    }

    void restore(int cold, int age, int length, int treatments) {
        exposure = Math.clamp(cold, 0, LIMIT - 1);
        duration = length >= 24000 && length <= 72000 ? length : 0;
        elapsed = Math.clamp(age, 0, duration);
        care = sick() ? treatments & 15 : 0;
        if (sick()) exposure = 0;
        if (sick() && elapsed == duration) recover(duration);
    }

    void sample(int rate, int days) {
        if (sick()) {
            recover(20);
            return;
        }
        exposure = Math.clamp(exposure + 20 * Math.clamp(rate, -8, 6), 0, LIMIT);
        if (exposure == LIMIT) {
            exposure = 0;
            duration = Math.clamp(days, 2, 3) * 24000;
        }
    }

    boolean treat(int kind) {
        if (!sick() || kind < 0 || kind > 3 || (care & (1 << kind)) != 0) return false;
        care |= 1 << kind;
        int target = Integer.bitCount(care) >= 3 ? 24000 : Math.max(24000, duration - 12000);
        duration = Math.min(duration, Math.max(elapsed + 1200, target));
        return true;
    }

    void recover(int ticks) {
        if (!sick() || ticks <= 0) return;
        elapsed += Math.min(ticks, duration - elapsed);
        if (elapsed == duration) elapsed = duration = care = 0;
    }
}
