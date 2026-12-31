package com.tetogotchi.entity;

final class DiaryPrivacy {
    enum Result { NONE, LOST, CAUGHT, TIMEOUT }
    private int ticks;
    private boolean carried, resolved, offended, attempted;

    static boolean saw(boolean awake, boolean visible, double distanceSquared) {
        return awake && visible && distanceSquared <= 64;
    }

    static boolean dawn(int sleepTicks, long before, long after) {
        return sleepTicks >= 100 && after > before && after - before <= 24000
                && Math.floorMod(after, 24000) == 0 && Math.floorMod(before, 24000) >= 12000;
    }

    boolean waiting() { return ticks > 0; }
    boolean resolved() { return resolved; }
    boolean offended() { return offended; }
    void missing(boolean present) {
        if (!waiting() && !resolved) {
            ticks = 1200;
            carried = present;
        }
    }
    void returned() { ticks = 0; resolved = false; carried = attempted = false; }
    Result attempt() {
        if (!waiting() || attempted) return Result.NONE;
        attempted = offended = true;
        return Result.CAUGHT;
    }
    boolean apologize(boolean returned) {
        if (!returned) return false;
        offended = false;
        return true;
    }
    private Result finish(Result result) {
        ticks = 0;
        resolved = true;
        if (result != Result.LOST) offended = true;
        return attempted && result == Result.CAUGHT ? Result.NONE : result;
    }
    Result inspect(boolean owner, boolean present) {
        if (!owner || !waiting()) return Result.NONE;
        return finish(present || carried || attempted ? Result.CAUGHT : Result.LOST);
    }
    Result tick(boolean seenInHand, boolean present, boolean returned) {
        if (returned) {
            returned();
            return Result.NONE;
        }
        if (seenInHand && !offended) return waiting() ? attempt() : finish(Result.CAUGHT);
        if (!waiting()) return Result.NONE;
        if (carried && !present && !attempted) return finish(Result.CAUGHT);
        carried |= present;
        return --ticks == 0 ? finish(Result.TIMEOUT) : Result.NONE;
    }
    int snapshot() { return ticks | (carried ? 2048 : 0) | (resolved ? 4096 : 0) | (offended ? 8192 : 0) | (attempted ? 16384 : 0); }
    void restore(int bits) {
        ticks = Math.min(1200, bits & 2047);
        carried = (bits & 2048) != 0;
        resolved = (bits & 4096) != 0;
        offended = (bits & 8192) != 0;
        attempted = (bits & 16384) != 0;
    }
}
