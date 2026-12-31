package com.tetogotchi.entity;

import com.tetogotchi.WinterCalendar;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.Uuids;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.UUID;

/** Only observations and decisions survive a reload. A button or a pose is never consent on load. */
final class NewYearJournal {
    enum Event { TREE_ASKED, TREE, DINNER_ASKED, DINNER, GREETING, GIFT_ASKED, GIFT, SHOW_ASKED, SHOW, DANCE_ASKED, DANCE, PLANS_ASKED, PLANS }
    enum Plan { NONE, KITCHEN, MUSIC, QUIET }
    static final int QUIET_TICKS = 72;
    private final EnumSet<Event> events = EnumSet.noneOf(Event.class);
    private int year, day, quietTicks;
    private UUID owner;
    private Plan plan = Plan.NONE;
    private long plannedAt;

    static int yearOf(LocalDate date) {
        return date.getYear() + (date.getMonthValue() == 12 && date.getDayOfMonth() == 31 ? 1 : 0);
    }

    boolean enter(LocalDate date, UUID player) {
        if (player == null || !WinterCalendar.festive(date)) return false;
        int season = yearOf(date);
        int index = date.getMonthValue() == 12 ? 0 : date.getDayOfMonth();
        if (season <= 0 || season < year || season == year && (index < day || owner != null && !owner.equals(player))) return false;
        if (year != season) {
            events.clear();
            plan = Plan.NONE;
            plannedAt = quietTicks = 0;
            year = season;
        }
        owner = player;
        day = index;
        return true;
    }

    int year() { return year; }
    int day() { return day; }
    boolean has(Event event) { return events.contains(event); }
    boolean mark(Event event) { return events.add(event); }
    Plan plan() { return plan; }
    boolean belongsTo(UUID player) { return owner != null && owner.equals(player); }

    boolean choose(Plan choice, long now) {
        if (day != 2 || choice == null || choice == Plan.NONE || !mark(Event.PLANS)) return false;
        plan = choice;
        plannedAt = now;
        return true;
    }

    boolean fulfill(Plan activity, LocalDate date, UUID player, long started) {
        if (plan != activity || activity == Plan.NONE || activity == Plan.QUIET
                || !belongsTo(player) || started < plannedAt || date.getYear() != year || date.getDayOfYear() < 2
                || yearOf(date) != year) return false;
        plan = Plan.NONE;
        return true;
    }

    // Only consecutive, observed ticks count. Reload and interruption break continuity.
    boolean observeQuiet() {
        if (plan != Plan.QUIET || ++quietTicks < QUIET_TICKS) return false;
        plan = Plan.NONE;
        return true;
    }

    void interruptQuiet() { quietTicks = 0; }

    void write(WriteView out) {
        if (year == 0) return;
        out.putInt("NewYearSeason", year);
        out.putInt("NewYearDay", day);
        if (owner != null) out.put("NewYearOwner", Uuids.INT_STREAM_CODEC, owner);
        for (var event : events) out.putBoolean("NewYear_" + event.name(), true);
        out.putString("NewYearPlan", plan.name());
        if (plan != Plan.NONE) out.putLong("NewYearPlannedAt", plannedAt);
    }

    void read(ReadView in, UUID legacyOwner) {
        year = Math.clamp(in.getInt("NewYearSeason", 0), 0, 999999999);
        day = Math.clamp(in.getInt("NewYearDay", 0), 0, 2);
        owner = in.read("NewYearOwner", Uuids.INT_STREAM_CODEC).orElse(year == 0 ? null : legacyOwner);
        quietTicks = 0;
        plannedAt = Math.max(0L, in.getLong("NewYearPlannedAt", 0L));
        events.clear();
        for (var event : Event.values()) if (in.getBoolean("NewYear_" + event.name(), false)) events.add(event);
        plan = Plan.NONE;
        String name = in.getString("NewYearPlan", "");
        if (year != 0 && day == 2 && has(Event.PLANS))
            for (var value : Plan.values()) if (value.name().equals(name)) plan = value;
    }
}
