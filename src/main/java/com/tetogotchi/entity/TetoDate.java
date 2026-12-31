package com.tetogotchi.entity;

import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.GlobalPos;

final class TetoDate {
    enum Moment { WAIT, SIT, SUNSET, TURN, KISS, END }
    static final int SUNSET_TICKS = 100;
    private GlobalPos first;
    private String offer;
    private GlobalPos meeting;
    private int waiting, still, seated;

    private boolean nearby(GlobalPos here) {
        return first != null && first.dimension().equals(here.dimension())
                && Math.abs(first.pos().getY() - here.pos().getY()) <= 4
                && first.pos().getSquaredDistance(here.pos()) <= 16 * 16;
    }

    String invite(GlobalPos here, boolean suggestReturn) {
        if (offer == null) offer = suggestReturn && nearby(here) ? "date_return" : "date";
        return offer;
    }

    void dismiss() { offer = null; }

    boolean accept(GlobalPos here) {
        if (offer == null || meeting != null) return false;
        boolean returning = offer.equals("date_return");
        dismiss();
        if (returning && !nearby(here)) return false;
        if (first == null) first = here;
        meeting = returning ? first : here;
        return true;
    }

    boolean active() { return meeting != null; }
    boolean sitting() { return seated > 0; }
    boolean kissing() { return seated > SUNSET_TICKS; }

    void cancel() {
        meeting = null;
        waiting = still = seated = 0;
    }

    Moment step(GlobalPos here, double distanceSquared, boolean safe, boolean settled) {
        if (!active()) return Moment.END;
        if (!safe || !meeting.dimension().equals(here.dimension()) || distanceSquared > 100) {
            cancel();
            return Moment.END;
        }
        boolean close = distanceSquared <= 4 && meeting.pos().getSquaredDistance(here.pos()) <= 25;
        if (!sitting()) {
            if (++waiting > 400) {
                cancel();
                return Moment.END;
            }
            still = close && settled ? still + 1 : 0;
            if (still < 12) return Moment.WAIT;
            seated = 1;
            return Moment.SIT;
        }
        if (!close || !settled) {
            cancel();
            return Moment.END;
        }
        if (++seated <= SUNSET_TICKS) return seated > SUNSET_TICKS - 20 ? Moment.TURN : Moment.SUNSET;
        if (seated == SUNSET_TICKS + 1) return Moment.KISS;
        if (seated <= SUNSET_TICKS + TetoEntity.KISS_TICKS) return Moment.TURN;
        cancel();
        return Moment.END;
    }

    void write(WriteView view) {
        if (first != null) view.put("TetoFirstDate", GlobalPos.CODEC, first);
        if (offer != null) view.putString("TetoDateOffer", offer);
    }

    void read(ReadView view) {
        cancel(); // Never resume a kiss after unloading or respawning.
        first = view.read("TetoFirstDate", GlobalPos.CODEC).orElse(null);
        String key = view.getString("TetoDateOffer", "");
        offer = key.equals("date") || key.equals("date_return") && first != null ? key : null;
    }
}
