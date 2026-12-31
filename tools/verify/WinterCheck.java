package com.tetogotchi;

import java.time.LocalDate;

public final class WinterCheck {
    public static void run() {
        int cycles = 0;
        for (int year = 1996; year < 2124; year++) {
            LocalDate start = LocalDate.of(year, 12, 31);
            LocalDate march = LocalDate.of(year + 1, 3, 1);
            for (LocalDate d=start.minusDays(1); !d.isAfter(march); d=d.plusDays(1)) {
                if (WinterCalendar.snowy(d) != (!d.isBefore(start) && d.isBefore(march))
                        || WinterCalendar.winterCap(d) != (!d.isBefore(start) && d.isBefore(start.plusDays(11)))
                        || WinterCalendar.festive(d) != (!d.isBefore(start) && d.isBefore(start.plusDays(3))))
                    throw new AssertionError("Winter boundary " + d);
            }
            for (String zone : new String[]{"Pacific/Kiritimati", "Asia/Kathmandu", "Europe/Moscow", "UTC", "America/Adak"}) {
                var clock = new WinterCalendar.Countdown();
                var midnight = start.plusDays(1).atStartOfDay();
                var target = midnight.atZone(java.time.ZoneId.of(zone));
                if (WinterCalendar.midnight(target.minusSeconds(10)) != target.toInstant().toEpochMilli()
                        || WinterCalendar.midnight(target) != target.toInstant().toEpochMilli()) throw new AssertionError(zone);
                for (int sec = 11; sec >= -1; sec--) {
                    var time = midnight.minusSeconds(sec);
                    int expected = sec<=10 && sec>=0 ? sec : -1;
                    if (clock.sample(time.minusDays(1))!=-1 || clock.sample(time)!=expected || clock.sample(time.plusNanos(30000000))!=-1)
                        throw new AssertionError("Countdown " + time);
                }
                if (clock.sample(midnight.minusSeconds(1))!=-1 || clock.sample(midnight.plusDays(1))!=-1)
                    throw new AssertionError("Repeated fireworks");
                var delayed = new WinterCalendar.Countdown();
                for (int left : new int[]{10, 8, 4, 1, 0}) {
                    if (delayed.sample(midnight.minusSeconds(left).plusNanos(980000000))!=left
                            || delayed.sample(midnight.minusSeconds(left+1))!=-1)
                        throw new AssertionError("Missed word replayed " + midnight);
                }
                cycles++;
            }
        }
        System.out.println("Winter calendar: " + cycles + " local countdowns, five zones, early/duplicate samples and rollbacks");
    }
}
