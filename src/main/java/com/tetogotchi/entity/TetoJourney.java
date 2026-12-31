package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** A destination survives unloads. A chat choice belongs to just one invitation. */
final class TetoJourney {
    private static final int MINUTE = 1200;
    private final TetoEntity teto;
    private int next = 5 * MINUTE, deferred, refusals, refusalWindow, id, left, celebration, recallWait;
    private TetoDestinations search;
    private TetoDestinations.Result destination;
    private boolean accepted, pointPending;

    TetoJourney(TetoEntity teto) { this.teto = teto; }
    boolean underway() { return accepted || pending() || celebrating(); }
    boolean pending() { return id != 0; }
    boolean celebrating() { return celebration > 0; }

    private boolean unlocked() {
        return teto.progression.isRomanceUnlocked() && teto.progression.getLevel(SkillBranch.FRIENDSHIP) >= 10
                && teto.progression.getLevel(SkillBranch.ROMANCE) >= 2;
    }

    private boolean safe(ServerPlayerEntity owner) {
        return owner.getEntityWorld().getRegistryKey() == World.OVERWORLD && unlocked()
                && teto.sharedSafe(owner) && teto.canSee(owner) && !teto.isOnFire() && !owner.isOnFire()
                && !teto.pastimes.busy() && !teto.kitchen.busy() && !teto.kitchen.waiting()
                && !teto.isTired() && !teto.isWeakFromHunger() && !teto.isLeaving();
    }

    private boolean free(ServerPlayerEntity owner) {
        return safe(owner) && !teto.dialogue.occupied() && !teto.isBusyWithAction() && !teto.visualAction().isWork();
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        switch (text) {
            case "в путешествие", "пойдем в путешествие", "хочу в путешествие", "в поход", "пойдем в поход",
                    "путешествие", "куда идем", "куда мы идем", "напомни координаты", "trip", "go on a trip", "where are we going" -> {
                if (recallWait > 0) return true;
                recallWait = 40;
                if (accepted && destination != null) coordinates(owner);
                else if (pending()) prompt(owner);
                else if (accepted) TetoDialogue.tell(owner, "trip_search");
                else if (!unlocked()) TetoDialogue.tell(owner, "trip_locked");
                else if (free(owner)) invite(owner);
                else TetoDialogue.tell(owner, "trip_busy");
                return true;
            }
            default -> { return false; }
        }
    }

    void tick(ServerPlayerEntity owner) {
        if (!teto.progression.isRomanceUnlocked()) { clear(); return; }
        if (refusalWindow > 0 && --refusalWindow == 0) refusals = 0;
        if (recallWait > 0) recallWait--;
        if (next > 0) next--;
        if (pending()) {
            if (--left <= 0 || !safe(owner)) { id = 0; next = 3 * MINUTE; }
            return;
        }
        if (celebrating()) { celebrate(owner); return; }
        if (!accepted) {
            if (next == 0 && teto.age % 40 == 0 && teto.love() >= 20 && !teto.dialogue.busy()
                    && teto.mode() == TetoMode.FOLLOW && !teto.care.worried() && free(owner)
                    && Math.floorMod(owner.getEntityWorld().getTimeOfDay(), 24000) < 11000 && !owner.getEntityWorld().isThundering()) invite(owner);
            return;
        }
        if (owner.getEntityWorld().getRegistryKey() != World.OVERWORLD) return;
        if (destination == null) {
            if (search == null) search = new TetoDestinations(owner.getBlockPos(), teto.getRandom());
            var result = search.step(owner.getEntityWorld());
            if (result != null) {
                destination = result;
                search = null;
                say(owner, "trip_ready");
                coordinates(owner);
                pointPending = true;
            } else if (search.exhausted()) {
                clear();
                next = 8 * MINUTE;
                say(owner, "trip_missing");
            }
        } else if (pointPending && free(owner)) {
            pointPending = false;
            teto.getNavigation().stop();
            teto.setVisualAction(TetoAction.TRIP_POINT, 46);
        } else if (teto.visualAction() == TetoAction.TRIP_POINT && teto.actionTicks() > 0) {
            var pos = destination.pos();
            float yaw = (float)Math.toDegrees(Math.atan2(teto.getX() - pos.getX() - .5, pos.getZ() + .5 - teto.getZ()));
            teto.setYaw(net.minecraft.util.math.MathHelper.stepUnwrappedAngleTowards(teto.getYaw(), yaw, 13));
            teto.setBodyYaw(teto.getYaw());
            teto.getLookControl().lookAt(pos.getX() + .5, teto.getEyeY(), pos.getZ() + .5, 20, 15);
        } else if (teto.age % 10 == 0 && next == 0 && free(owner) && TetoDestinations.arrived(owner.getEntityWorld(), destination, owner.getBlockPos())) {
            celebration = 240;
            teto.getNavigation().stop();
            teto.romance.faceHugPartner(owner);
            teto.setVisualAction(TetoAction.TRIP_CHEER, 40);
            say(owner, "trip_arrival");
        }
    }

    private void invite(ServerPlayerEntity owner) {
        id = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        left = 600;
        teto.getLookControl().lookAt(owner, 30, 20);
        teto.setVisualAction(deferred == 0 ? TetoAction.TRIP_ASK : TetoAction.TRIP_REMIND, 40);
        prompt(owner);
    }

    private void prompt(ServerPlayerEntity owner) {
        String key = deferred >= 2 ? "trip_promised" : deferred == 1 ? "trip_again" : teto.shyness > 50 ? "trip_shy" : "trip_ask";
        owner.sendMessage(TetoDialogue.line(key).append(TetoDialogue.button(id, "trip_yes", teto.getId()))
                .append(TetoDialogue.button(id, "trip_later", teto.getId())).append(TetoDialogue.button(id, "trip_no", teto.getId())), false);
        teto.diary.exchange("trip_invite", "talk.tetogotchi." + key);
    }

    boolean answer(ServerPlayerEntity owner, String answer) { return respond(owner, id, "trip_" + answer); }

    boolean respond(ServerPlayerEntity owner, int token, String choice) {
        if (id == 0 || id != token || !teto.isOwner(owner) || !safe(owner)) return false;
        switch (choice) {
            case "trip_later" -> {
                deferred = Math.min(3, deferred + 1);
                next = 2 * MINUTE;
                say(owner, deferred > 1 ? "trip_counting" : "trip_later_ok");
            }
            case "trip_no" -> {
                next = 6 * MINUTE;
                deferred = 0;
                if (refusalWindow <= 0) refusalWindow = 20 * MINUTE;
                if (++refusals >= 3) {
                    teto.bond.lose(6);
                    teto.addEmotion(-6, 9, 12, 0);
                    teto.offendedTicks = Math.max(teto.offendedTicks, 400);
                    teto.setVisualAction(TetoAction.ANGRY, 64);
                    say(owner, "trip_upset");
                    refusals = refusalWindow = 0;
                } else say(owner, "trip_no_ok");
            }
            case "trip_yes" -> {
                accepted = true;
                next = deferred = refusals = refusalWindow = 0;
                say(owner, "trip_search");
            }
            default -> { return false; }
        }
        id = 0;
        teto.dialogue.pause();
        return true;
    }

    private void coordinates(ServerPlayerEntity owner) {
        var pos = destination.pos();
        owner.sendMessage(Text.translatable("message.tetogotchi.trip_coords", Text.translatable(destination.key()), pos.getX(), pos.getZ())
                .formatted(Formatting.GOLD), false);
    }

    private void celebrate(ServerPlayerEntity owner) {
        if (!safe(owner) || destination == null || celebration <= 1
                || !TetoDestinations.arrived(owner.getEntityWorld(), destination, owner.getBlockPos())) {
            cancelCelebration();
            return;
        }
        celebration--;
        if (teto.visualAction() == TetoAction.TRIP_CHEER && teto.actionTicks() > 0) return;
        if (teto.visualAction() == TetoAction.TRIP_KISS) {
            if (teto.squaredDistanceTo(owner) > 4) { cancelCelebration(); return; }
            teto.romance.faceHugPartner(owner);
            if (teto.actionTotalTicks() - teto.actionTicks() == Math.round(TetoAction.TRIP_KISS.contact() * teto.actionTotalTicks())) {
                teto.romance.creditTrip(owner);
                teto.bond.gain(6);
                teto.remember("trip");
                say(owner, "trip_kiss");
                clear();
                next = 20 * MINUTE;
                teto.dialogue.pause();
                teto.syncToOwner(owner);
            }
            return;
        }
        if (teto.busyPose() || teto.visualAction().isWork()) { cancelCelebration(); return; }
        if (teto.squaredDistanceTo(owner) <= 2.25) {
            teto.getNavigation().stop();
            teto.romance.faceHugPartner(owner);
            teto.setVisualAction(TetoAction.TRIP_KISS, 40);
        } else if (teto.mode() == TetoMode.FOLLOW && celebration % 10 == 0) {
            teto.getNavigation().startMovingTo(owner, 1.04);
        }
    }

    void cancelCelebration() {
        if (celebration > 0) {
            if (teto.visualAction() == TetoAction.TRIP_CHEER || teto.visualAction() == TetoAction.TRIP_KISS) teto.clearVisualAction();
            if (!teto.isFrightened() && !teto.isEscapingFluid()) teto.getNavigation().stop();
            next = 200;
        }
        celebration = id = 0;
    }

    private void clear() {
        celebration = id = 0;
        search = null;
        destination = null;
        pointPending = false;
        accepted = false;
    }

    private void say(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner, key);
        teto.diary.exchange(key, "talk.tetogotchi." + key);
    }

    void write(WriteView out) {
        out.putInt("TripDelay", pending() ? 2 * MINUTE : next);
        out.putInt("TripLater", deferred);
        out.putInt("TripRefusals", refusals);
        out.putInt("TripWindow", refusalWindow);
        out.putBoolean("TripAccepted", accepted);
        if (destination != null) {
            if (pointPending) out.putBoolean("TripShowWay", true);
            out.putLong("TripPoint", destination.pos().asLong());
            out.putString("TripKey", destination.key());
        }
    }

    void read(ReadView in) {
        clear();
        next = Math.clamp(in.getInt("TripDelay", 5 * MINUTE), 0, 20 * MINUTE);
        deferred = Math.clamp(in.getInt("TripLater", 0), 0, 3);
        refusalWindow = Math.clamp(in.getInt("TripWindow", 0), 0, 20 * MINUTE);
        refusals = refusalWindow == 0 ? 0 : Math.clamp(in.getInt("TripRefusals", 0), 0, 2);
        accepted = in.getBoolean("TripAccepted", false);
        String key = in.getString("TripKey", "");
        long point = in.getLong("TripPoint", Long.MIN_VALUE);
        if (accepted && point != Long.MIN_VALUE && TetoDestinations.valid(key)) destination = new TetoDestinations.Result(BlockPos.fromLong(point), key);
        pointPending = destination != null && in.getBoolean("TripShowWay", false);
    }
}
