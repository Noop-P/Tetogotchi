package com.tetogotchi.entity;

/** Only called at the server's sleep skip before players wake up. */
final class TetoDay {
    long lastSkip = -1;
    private boolean shortSleep;

    boolean advance(int sleepTicks, long before, long after, long gameTick) {
        if (lastSkip == gameTick || !DiaryPrivacy.dawn(sleepTicks, before, after)) return false;
        lastSkip = gameTick;
        shortSleep = after - before <= 2000;
        return true;
    }

    boolean shortSleep() { return shortSleep; }
}
