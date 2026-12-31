package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;

import java.util.concurrent.ThreadLocalRandom;

/** Server-side outfit changes. Only the two fully dressed skins ever reach the tracker. */
final class TetoOutfit {
    private static final int DAY = TetoEntity.DAY_TICKS;
    private static final int CHANGE_TICKS = 60;
    private static final int RETRY = 1200;
    private static final int FAVORITE = 4;
    private final TetoEntity teto;
    private final TetoPrivacy privacy;
    private net.minecraft.util.math.Vec3d waitingEye;
    private final State state = new State();
    private int hintDelay;
    private boolean resumePromise;

    TetoOutfit(TetoEntity teto) {
        this.teto = teto;
        privacy = new TetoPrivacy(teto);
    }

    enum Phase { IDLE, SEEK, CHANGE, RETURN, RATE, GOLD, FIRST, SECOND, THIRD, PROMISE, HUG }

    /** No wall clock or world time: sleep and /time cannot skip a delay or an apology. */
    static final class State {
        Phase phase = Phase.IDLE;
        int due = 2 * DAY, left, pinkLikes, classicLikes;
        int id = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        boolean pink;

        boolean angry() {
            return switch (phase) {
                case GOLD, FIRST, SECOND, THIRD, PROMISE -> true;
                default -> false;
            };
        }

        boolean busy() { return phase != Phase.IDLE && !angry(); }

        void tick() {
            if (due > 0) due--;
            if (left > 0) left--;
        }

        void enter(Phase next, int ticks) {
            phase = next;
            left = ticks;
            if (next == Phase.RATE || next == Phase.PROMISE) id = id == Integer.MAX_VALUE ? 1 : id + 1;
        }

        boolean start() {
            if (phase != Phase.IDLE || due != 0) return false;
            enter(Phase.SEEK, 400);
            return true;
        }

        // This timer only enforces spacing. The live world must also pass TetoPrivacy's checks.
        boolean beginChange(double distanceSquared, boolean extraSpace) {
            if (phase != Phase.SEEK || left == 0 || left > 380 || distanceSquared < (extraSpace ? 36 : 16)) return false;
            enter(Phase.CHANGE, CHANGE_TICKS);
            return true;
        }

        void cancel() {
            if (!busy()) return;
            if (phase == Phase.SEEK || phase == Phase.CHANGE) due = RETRY;
            enter(Phase.IDLE, 0);
        }

        boolean intrude() { return intrude(false); }

        boolean intrude(boolean followedBehindCover) {
            if (phase != Phase.CHANGE && !(followedBehindCover && phase == Phase.SEEK && left <= 380)) return false;
            due = 2 * DAY;
            enter(Phase.GOLD, 0);
            return true;
        }

        boolean pay() {
            if (phase != Phase.GOLD) return false;
            enter(Phase.FIRST, 0);
            return true;
        }

        boolean apologize() {
            if (left > 0) return false;
            switch (phase) {
                case FIRST -> enter(Phase.SECOND, 20);
                case SECOND -> enter(Phase.THIRD, 20);
                case THIRD -> enter(Phase.PROMISE, 0);
                default -> { return false; }
            }
            return true;
        }

        boolean promise(int request) {
            if (phase != Phase.PROMISE || request != id) return false;
            enter(Phase.HUG, 300);
            return true;
        }

        int likes() { return pink ? pinkLikes : classicLikes; }

        boolean change(int days) {
            if (phase != Phase.CHANGE || left > 0 || days < 2 || days > 4) return false;
            pink = !pink;
            due = (likes() == FAVORITE ? 7 : days) * DAY;
            enter(Phase.RETURN, 600);
            return true;
        }

        boolean rate(int request, boolean like) {
            if (phase != Phase.RATE || request != id || left == 0) return false;
            if (like && likes() < FAVORITE) {
                if (pink) pinkLikes++;
                else classicLikes++;
                if (likes() == FAVORITE) due = 7 * DAY;
            }
            enter(Phase.IDLE, 0);
            return true;
        }

        // Positions and lines of sight cannot be trusted after loading. Ask again before changing.
        void restore(String saved, int ticks) {
            switch (saved) {
                case "GOLD", "FIRST", "SECOND", "THIRD", "PROMISE" -> enter(Phase.valueOf(saved), Math.clamp(ticks, 0, 20));
                case "RETURN", "RATE" -> enter(Phase.RETURN, 600);
                case "HUG" -> enter(Phase.HUG, Math.clamp(ticks, 1, 300));
                default -> enter(Phase.IDLE, 0);
            }
        }
    }

    boolean busy() { return state.busy(); }
    boolean angry() { return state.angry(); }

    private boolean ownerHere(ServerPlayerEntity owner) {
        return owner != null && teto.isAlive() && owner.isAlive() && !owner.isSpectator() && teto.isOwner(owner)
                && owner.getEntityWorld() == teto.getEntityWorld();
    }

    private boolean nearby(ServerPlayerEntity owner, double rangeSquared) {
        return ownerHere(owner) && !owner.isSleeping() && !teto.isSleeping() && !owner.hasVehicle()
                && teto.squaredDistanceTo(owner) <= rangeSquared && teto.canSee(owner);
    }

    private boolean safe(ServerPlayerEntity owner) {
        return ownerHere(owner) && !owner.isSleeping() && !owner.hasVehicle() && !owner.isOnFire()
                && !owner.isInLava() && owner.hurtTime == 0 && teto.squaredDistanceTo(owner) <= 24 * 24
                && !teto.isSleeping() && !teto.isHeadingToBed() && !teto.isBedLocked() && !teto.rest.greeting()
                && !teto.isResting() && !teto.isCalled() && !teto.isTired() && !teto.isBoosting() && !teto.isFlightMode()
                && !teto.hasVehicle() && !teto.hasPassengers() && !teto.isFrightened() && !teto.isRegrouping()
                && !teto.isEscapingFluid() && !teto.isTouchingWater() && !TetoFluidEscapeGoal.needsRescue(teto)
                && teto.hurtTime == 0 && teto.getTarget() == null && teto.nearbyHostiles() == 0
                && !teto.life.dating() && !teto.isWeddingPending() && teto.kissAskTicks == 0 && !teto.dialogue.occupied()
                && !teto.buildingPen() && !teto.visualAction().isWork()
                && !teto.guard.busy() && !teto.longKiss.busy() && !teto.romance.celebrating()
                && !teto.kitchen.busy() && !teto.pastimes.busy() && !teto.pastimes.finishingDay()
                && (!teto.busyPose() || outfitPose()
                || angry() && teto.visualAction() == TetoAction.ANGRY);
    }

    private boolean outfitPose() {
        return switch (teto.visualAction()) {
            case CHANGE, LOOK_AROUND, SHUT_DOOR -> true;
            default -> false;
        };
    }

    void tick(ServerPlayerEntity owner) {
        state.tick();
        if (hintDelay > 0) hintDelay--;
        if (angry()) {
            // Do not let the ordinary dispute expire and start another slap every 600 ticks.
            teto.offendedTicks = Math.max(2, teto.offendedTicks);
            teto.anger = Math.max(90, teto.anger);
            if (resumePromise && state.phase == Phase.PROMISE && nearby(owner, 36)) hint(owner);
            return;
        }
        if (!busy() && state.due > 0) return;
        if (checkIntrusion(owner)) return;
        if (!safe(owner) || teto.isOffended() || teto.mode() == TetoMode.STAY && state.phase != Phase.HUG) {
            cancel();
            return;
        }
        switch (state.phase) {
            case IDLE -> {
                if (teto.dialogue.busy() || teto.isBusyWithAction() || teto.squaredDistanceTo(owner) > 64
                        || !teto.isOnGround() || !teto.getNavigation().isIdle()
                        || !state.start()) return;
                waitingEye = owner.getEyePos();
                privacy.start();
                speak(owner, "outfit_space", "outfit_space");
            }
            case SEEK -> {
                if (state.left > 380) return;
                var result = state.left == 0 ? TetoPrivacy.Result.BLOCKED : privacy.seek(owner);
                if (result == TetoPrivacy.Result.BLOCKED) { postpone(owner); return; }
                if (result == TetoPrivacy.Result.READY && state.beginChange(teto.squaredDistanceTo(owner), false)) {
                    teto.setVisualAction(TetoAction.CHANGE, CHANGE_TICKS + 1);
                }
            }
            case CHANGE -> {
                if (!teto.isOnGround() || teto.visualAction() != TetoAction.CHANGE) { cancel(); return; }
                if (!privacy.privateHere(owner)) { postpone(owner); return; }
                if (state.left > 0 || !state.change(2 + teto.getRandom().nextInt(3))) return;
                teto.clearVisualAction();
                teto.setPink(state.pink);
                record("outfit_change", state.pink ? "outfit_pink" : "outfit_classic");
            }
            case RETURN, HUG -> approach(owner);
            case RATE -> { if (state.left == 0 || teto.squaredDistanceTo(owner) > 144) cancel(); }
            default -> { /* Disputes have no navigation of their own. */ }
        }
    }

    private void postpone(ServerPlayerEntity owner) {
        privacy.leaveOpenIfSafe(owner);
        stopRoute();
        state.cancel();
        speak(owner, "outfit_cancel", "outfit_no_privacy");
    }

    private void approach(ServerPlayerEntity owner) {
        if (state.left == 0) { cancel(); return; }
        if (state.phase == Phase.RETURN && privacy.walkOut(owner)) return;
        if (state.phase == Phase.RETURN && nearby(owner, 12.25)) {
            teto.getNavigation().stop();
            teto.getLookControl().lookAt(owner, 28, 18);
            state.enter(Phase.RATE, 600);
            owner.sendMessage(TetoDialogue.line("outfit_rate").append(TetoDialogue.button(state.id, "outfit_like", teto.getId()))
                    .append(TetoDialogue.button(state.id, "outfit_dislike", teto.getId())), false);
            record("outfit_rate", "outfit_rate");
        } else if (state.phase == Phase.HUG && teto.canHug(owner)) {
            if (teto.hugCooldown > 0) return;
            state.enter(Phase.IDLE, 0);
            teto.romance.greetAfterSleep(owner);
            if (teto.visualAction() == TetoAction.HUG) record("outfit_hug", "outfit_hug");
        } else if (teto.mode() != TetoMode.STAY && state.left % 10 == 0) {
            teto.getNavigation().startMovingTo(owner, 1.05);
        }
    }

    private void stopRoute() {
        privacy.reset();
        if (outfitPose()) teto.clearVisualAction();
        if (!teto.isFrightened() && !teto.isEscapingFluid() && !TetoFluidEscapeGoal.needsRescue(teto)
                && teto.getTarget() == null && !teto.isHeadingToBed() && !teto.isCalled()) teto.getNavigation().stop();
    }

    void cancel() {
        if (!busy()) return;
        // A stop packet can arrive after the player steps in, before the next entity tick.
        if (state.phase == Phase.CHANGE && teto.getOwner() instanceof ServerPlayerEntity owner && checkIntrusion(owner)) return;
        stopRoute();
        if (state.phase != Phase.HUG) record("outfit_cancel", "outfit_later");
        state.cancel();
    }

    private boolean checkIntrusion(ServerPlayerEntity owner) {
        boolean seeking = state.phase == Phase.SEEK && state.left <= 380;
        if ((!seeking && state.phase != Phase.CHANGE) || !ownerHere(owner) || waitingEye == null) return false;
        var eye = owner.getEyePos();
        var travel = eye.subtract(waitingEye);
        var towards = teto.getEyePos().subtract(waitingEye);
        // Only blame the owner for leaving the waiting spot and following into cover.
        if (travel.horizontalLengthSquared() < 1 || teto.squaredDistanceTo(owner) > 64
                || travel.x * towards.x + travel.z * towards.z <= 0
                || !privacy.screenedFrom(waitingEye) || !privacy.visibleTo(owner)) return false;
        intrude(owner, seeking);
        return true;
    }

    private void intrude(ServerPlayerEntity owner, boolean seeking) {
        if (!state.intrude(seeking)) return;
        stopRoute();
        teto.breadWhileOffended = false;
        teto.addEmotion(-35, 25, 80, 100);
        teto.setVisualAction(TetoAction.ANGRY, 60);
        speak(owner, "outfit_intrusion", "outfit_intrusion");
    }

    boolean interact(ServerPlayerEntity owner, ItemStack held) {
        if (!ownerHere(owner) || held == null || !busy() && !angry()) return false;
        if (state.phase == Phase.CHANGE && teto.squaredDistanceTo(owner) <= 36 && privacy.visibleTo(owner)) { intrude(owner, false); return true; }
        if (teto.diary.owns(held) || teto.diary.offended() && held.isOf(Items.WRITABLE_BOOK)) return false;
        if (!angry() || !nearby(owner, 25)) return true;
        if (!held.isEmpty() && held.isOf(Items.GOLD_INGOT) && state.pay()) {
            held.decrementUnlessCreative(1, owner);
            speak(owner, "outfit_gold", "outfit_gold");
        } else if (hintDelay == 0) hint(owner);
        return true;
    }

    boolean apologize(ServerPlayerEntity owner) {
        if (!angry() || !ownerHere(owner)) return false;
        if (!nearby(owner, 36)) { TetoDialogue.tell(owner, "unsafe"); return true; }
        if (teto.diary.offended()) {
            if (teto.diary.apologize()) speak(owner, "outfit_diary", "outfit_diary");
            else TetoDialogue.tell(owner, "return");
        } else if (state.apologize()) {
            if (state.phase == Phase.PROMISE) {
                hint(owner);
                record("outfit_sorry", "outfit_sorry_three");
            } else speak(owner, "outfit_sorry", state.phase == Phase.SECOND ? "outfit_sorry_one" : "outfit_sorry_two");
        } else if (state.left == 0 && hintDelay == 0) hint(owner);
        return true;
    }

    private void hint(ServerPlayerEntity owner) {
        hintDelay = 60;
        if (state.phase == Phase.PROMISE) {
            owner.sendMessage(TetoDialogue.line("outfit_sorry_three").append(TetoDialogue.button(state.id, "outfit_promise", teto.getId())), false);
            resumePromise = false;
        } else TetoDialogue.tell(owner, state.phase == Phase.GOLD ? "outfit_need_gold" : "outfit_need_sorry");
    }

    boolean chat(ServerPlayerEntity owner, String normalized) {
        if (normalized == null || normalized.length() > 96) return false;
        return switch (normalized) {
            case "да", "нравится", "мне нравится", "очень нравится", "красиво", "тебе идет", "тебе очень идет",
                    "yes", "i like it", "i love it", "looks great", "it suits you" -> reply(owner, state.id, "outfit_like");
            case "нет", "не нравится", "мне не нравится", "не очень", "тебе не идет", "no", "i don't like it",
                    "not really", "it doesn't suit you" -> reply(owner, state.id, "outfit_dislike");
            case "прости", "прости меня", "извини", "извини меня", "прошу прощения", "sorry", "i'm sorry" -> apologize(owner);
            case "обещаю", "я обещаю", "обещаю больше так не делать", "обещаю так больше не делать", "больше так не буду",
                    "больше не буду", "i promise", "i won't do it again", "i promise i won't do it again" -> reply(owner, state.id, "outfit_promise");
            default -> false;
        };
    }

    boolean reply(ServerPlayerEntity owner, int id, String choice) {
        if (id != state.id || state.phase != Phase.RATE && state.phase != Phase.PROMISE || !nearby(owner, 36)) return false;
        if ("outfit_promise".equals(choice)) {
            if (state.phase != Phase.PROMISE) return false;
            if (teto.diary.offended()) { TetoDialogue.tell(owner, "return"); return true; }
            if (!safe(owner)) { TetoDialogue.tell(owner, "unsafe"); return true; }
            if (!state.promise(id)) return false;
            teto.clearDispute();
            teto.addEmotion(8, -10, 18, 0);
            speak(owner, "outfit_promise", "outfit_forgive");
            approach(owner);
            return true;
        }
        boolean like = "outfit_like".equals(choice);
        if (!like && !"outfit_dislike".equals(choice) || state.phase != Phase.RATE || !safe(owner)
                || teto.isOffended() || teto.isPink() != state.pink || !state.rate(id, like)) return false;
        teto.addEmotion(like ? 14 : -3, like ? -4 : 4, 0, 0);
        speak(owner, like ? "outfit_like" : "outfit_dislike", !like ? "outfit_thanks"
                : state.likes() == FAVORITE ? "outfit_favorite" : "outfit_happy");
        teto.dialogue.pause();
        return true;
    }

    private void speak(ServerPlayerEntity owner, String intent, String key) {
        TetoDialogue.tell(owner, key);
        record(intent, key);
    }

    private void record(String intent, String key) { teto.diary.exchange(intent, "talk.tetogotchi." + key); }

    void write(WriteView view) {
        view.putBoolean("OutfitPink", state.pink);
        view.putInt("OutfitDue", state.due);
        view.putInt("OutfitPinkLikes", state.pinkLikes);
        view.putInt("OutfitClassicLikes", state.classicLikes);
        view.putString("OutfitPhase", state.phase.name());
        view.putInt("OutfitLeft", state.left);
    }

    void read(ReadView view) {
        privacy.reset();
        state.pink = view.getBoolean("OutfitPink", false);
        teto.setPink(state.pink);
        state.due = Math.clamp(view.getInt("OutfitDue", 2 * DAY), 0, 7 * DAY);
        state.pinkLikes = Math.clamp(view.getInt("OutfitPinkLikes", 0), 0, FAVORITE);
        state.classicLikes = Math.clamp(view.getInt("OutfitClassicLikes", 0), 0, FAVORITE);
        state.restore(view.getString("OutfitPhase", "IDLE"), view.getInt("OutfitLeft", 0));
        hintDelay = 0;
        resumePromise = state.phase == Phase.PROMISE;
    }
}
