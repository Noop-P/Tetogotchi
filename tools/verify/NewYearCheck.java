package com.tetogotchi.entity;

import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;

import java.time.LocalDate;
import java.util.UUID;

import static com.tetogotchi.entity.NewYearJournal.Event.*;
import static com.tetogotchi.entity.NewYearJournal.Plan;

public final class NewYearCheck {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private static NewYearJournal reload(NewYearJournal previous) {
        var out = NbtWriteView.create(ErrorReporter.EMPTY);
        previous.write(out);
        var result = new NewYearJournal();
        result.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, out.getNbt()), null);
        return result;
    }

    public static void run() {
        int cycles = 0;
        for (int year = 1996; year < 2124; year++) for (int first = 0; first < 3; first++) {
            var start = LocalDate.of(year, 12, 31);
            var owner = new UUID(year, first);
            var other = new UUID(year, first + 1);
            var j = reload(new NewYearJournal());
            check(!j.enter(start.minusDays(1), owner) && !j.enter(start, null), "too early or missing owner");
            for (int day = first; day < 3; day++) {
                var date = start.plusDays(day);
                check(j.enter(date, owner) && j.day() == day && j.year() == year + 1, "late entry " + date);
                if (day < 2) check(!j.choose(Plan.MUSIC, 1), "early plan");
                if (day == 0) check(j.mark(TREE), "initial tree");
                else {
                    boolean fresh = day == Math.max(first, 1);
                    check(j.mark(GREETING) == fresh && j.mark(GIFT) == fresh, "duplicate greeting or gift");
                }
                j = reload(j);
                check(!j.enter(date, other) && j.enter(date, owner) && (!j.has(GIFT) || !j.mark(GIFT)), "owner or repeat after save");
                check(!j.enter(date.minusDays(1), owner) && !j.enter(date.minusYears(1), owner), "clock rollback");
                check(j.has(TREE) == (first == 0), "invented or lost decoration");
            }
            var plan = Plan.values()[first + 1];
            long chosen = year * 100L + first;
            check(!j.choose(Plan.NONE, chosen) && j.choose(plan, chosen), "invalid or missing choice");
            j = reload(j);
            check(!j.choose(Plan.MUSIC, chosen + 1) && j.plan() == plan && !j.enter(start.plusDays(3), owner), "plan or end boundary");
            check(!j.fulfill(plan, start.plusDays(1), owner, chosen + 1)
                    && !j.fulfill(plan, start.plusDays(2), owner, chosen - 1), "retroactive credit");
            check(!j.fulfill(plan, start.plusDays(7), other, chosen + 1), "another owner's plan");
            check(!j.fulfill(plan, start.plusYears(1), owner, chosen + 1), "last year's plan after rollover");
            check(!j.fulfill(plan == Plan.MUSIC ? Plan.KITCHEN : Plan.MUSIC, start.plusDays(7), owner, chosen + 2), "wrong activity");
            check(j.fulfill(plan, start.plusDays(7), owner, chosen + 3) == (plan != Plan.QUIET), "actual follow-up");
            if (plan == Plan.QUIET) {
                for (int tick = 1; tick < NewYearJournal.QUIET_TICKS; tick++) check(!j.observeQuiet(), "early quiet credit");
                j = reload(j);
                for (int tick = 1; tick <= NewYearJournal.QUIET_TICKS; tick++)
                    check(j.observeQuiet() == (tick == NewYearJournal.QUIET_TICKS), "quiet continuity after reload");
                check(!j.observeQuiet(), "duplicate quiet credit");
            }
            j = reload(j);
            check(!j.fulfill(plan, start.plusDays(8), owner, chosen + 4), "second follow-up");
            check(j.enter(start.plusYears(1), owner) && !j.has(GIFT) && !j.has(GREETING) && !j.has(PLANS)
                    && j.plan() == Plan.NONE && !j.has(TREE), "season rollover");
            for (var offered : new NewYearJournal.Event[]{TREE_ASKED, DINNER_ASKED, GIFT_ASKED, SHOW_ASKED, DANCE_ASKED, PLANS_ASKED}) {
                check(j.mark(offered), "first offer " + offered);
                j = reload(j);
                check(!j.mark(offered), "reissued declined/cancelled offer " + offered);
            }
            check(!j.has(TREE) && !j.has(DINNER) && !j.has(GIFT) && !j.has(SHOW) && !j.has(DANCE) && !j.has(PLANS), "offer counted as action");
            cycles++;
        }
        var old = new net.minecraft.nbt.NbtCompound();
        old.putInt("NewYearSeason", 2028);
        old.putInt("NewYearDay", 2);
        old.putBoolean("NewYear_PLANS", true);
        old.putString("NewYearPlan", "MUSIC");
        var migrated = new NewYearJournal();
        var host = new UUID(2028, 1);
        migrated.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, old), host);
        check(reload(migrated).fulfill(Plan.MUSIC, LocalDate.of(2028, 12, 30), host, 1), "legacy annual plan lost");
        old.putString("NewYearPlan", "private_year_sentinel");
        migrated.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, old), host);
        var clean = NbtWriteView.create(ErrorReporter.EMPTY);
        migrated.write(clean);
        check(migrated.plan() == Plan.NONE && !clean.getNbt().toString().contains("private_year_sentinel"), "arbitrary plan text stored");
        System.out.println("New Year: " + cycles + " calendar/save/owner/plan schedules, legacy migration and invalid plan text");
    }
}
