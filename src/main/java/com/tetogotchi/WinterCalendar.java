package com.tetogotchi;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;

/** Civil dates are independent of the world's time, sleep and tick speed. */
public final class WinterCalendar {
    private WinterCalendar() {}
    // A fixed clock is injected only by isolated trials. Do not pin the system zone at startup.
    private static volatile Clock clock;
    public static Clock localClock() {
        Clock override = clock;
        return override == null ? Clock.systemDefaultZone() : override;
    }
    public static LocalDateTime now() { return LocalDateTime.now(localClock()); }
    public static long millis() { return localClock().millis(); }

    public static long midnight(java.time.ZonedDateTime local) {
        return LocalDate.of(local.getYear() + (local.getMonthValue() == 12 ? 1 : 0), 1, 1)
                .atStartOfDay(local.getZone()).toInstant().toEpochMilli();
    }

    public static boolean snowy(LocalDate date) {
        return date.getMonthValue() <= 2 || date.getMonthValue() == 12 && date.getDayOfMonth() == 31;
    }

    public static boolean festive(LocalDate date) {
        return date.getMonthValue() == 12 && date.getDayOfMonth() == 31
                || date.getMonthValue() == 1 && date.getDayOfMonth() <= 2;
    }

    public static boolean winterCap(LocalDate date) {
        return festive(date) || date.getMonthValue() == 1 && date.getDayOfMonth() <= 10;
    }

    public static final class Countdown {
        private int lastSeason, lastSecond;

        /** 10..1 = voice, 0 = midnight, -1 = nothing to play. Never replay missed words. */
        public int sample(LocalDateTime time) {
            int second = time.toLocalTime().toSecondOfDay();
            if (second > 0 && second < 86390) return -1;
            LocalDate target = time.toLocalDate().plusDays(second == 0 ? 0 : 1);
            if (target.getMonthValue() != 1 || target.getDayOfMonth() != 1) return -1;
            int season = target.getYear();
            int left = second == 0 ? 0 : 86400 - second;
            if (season < lastSeason || season == lastSeason && left >= lastSecond) return -1;
            lastSeason = season;
            return lastSecond = left;
        }
    }
}
