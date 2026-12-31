package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Difficulty;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Owner-inflicted damage only. A closed door has no permanent block data or world-wide lock. */
final class TetoSolitude {
    static final int WINDOW = 100;
    private static final int DAY = TetoEntity.DAY_TICKS, LOCKOUT = DAY * 2, COLD = DAY * 3;
    private enum Phase { QUIET, HURT, LOCKED, DISTRUST, WORDS, COLD, FLOWER, ADMISSION, PROMISE, TEARS, HUG, KISS }
    private static final int STRONG = 70, CALM = 55, SOB_COOLDOWN = 1200, REFUSAL_WAIT = 200;
    private final TetoEntity teto;
    private final TetoPrivacy path;
    final TetoWords words;
    final TetoRoom room;
    private final HitWindow hits = new HitWindow();
    private int remaining, notes, seekIn, seeking, sobIn, hint;
    private int moodCooldown, refusalWait;
    private boolean cried, lastSobWasRefusal;
    private Phase phase = Phase.QUIET;
    private long lastDay;
    private int initial, strikes, pushIn, choiceId, brokenPromises;
    private boolean promised, secured, intruding, shelterOnly, startled;
    private TetoAction gesture = TetoAction.IDLE;
    private int left;

    TetoSolitude(TetoEntity teto) {
        this.teto = teto;
        path = new TetoPrivacy(teto);
        room = new TetoRoom(teto);
        words = new TetoWords(teto);
    }

    static void register() { TetoRoom.register(); }

    boolean active() { return phase != Phase.QUIET && !celebrating(); }
    boolean cold() { return remaining > 0 && (phase == Phase.COLD || invited()); }
    boolean promisedPeace() { return promised && !active(); }
    boolean celebrating() { return phase == Phase.TEARS || phase == Phase.HUG || phase == Phase.KISS; }
    private boolean invited() { return phase == Phase.FLOWER || phase == Phase.ADMISSION || phase == Phase.PROMISE; }
    private boolean secluded() { return phase == Phase.HURT || phase == Phase.LOCKED || phase == Phase.DISTRUST || phase == Phase.WORDS; }

    private long now() {
        var world = teto.getEntityWorld();
        return world == null ? teto.age : world.getTime();
    }

    boolean blocks(ServerPlayerEntity player, BlockPos clicked) {
        if (!secured || !secluded() || !validOwner(player)) return false;
        if (!safe() || player.isOnFire()) {
            room.sync(false);
            return false;
        }
        return room.blocks(player, clicked);
    }

    private String choice() {
        return switch (phase) {
            case DISTRUST, COLD -> "room_sorry";
            case ADMISSION -> "room_admit";
            case PROMISE -> "room_promise";
            default -> "";
        };
    }

    private void prompt(ServerPlayerEntity owner, String key) {
        var text = TetoDialogue.line(key);
        var answer = choice();
        if (!answer.isEmpty()) {
            if (choiceId == 0) choiceId = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
            text.append(TetoDialogue.button(choiceId, answer, teto.getId()));
        }
        owner.sendMessage(text, false);
        hint = 60;
    }

    void askForSpace(ServerPlayerEntity owner) {
        if (!validOwner(owner) || !active() || hint > 0) return;
        prompt(owner, switch (phase) {
            case LOCKED -> "room_wait_two";
            case DISTRUST -> room.hidden() ? "room_space" : "room_outside";
            case WORDS -> "room_listen";
            case COLD -> "room_cold";
            case FLOWER -> "room_flower";
            case ADMISSION -> "room_fault";
            case PROMISE -> "room_word";
            default -> "hurt_wait";
        });
    }

    /** Remaining lifetimes of the four preceding hits, measured at the most recent hit. */
    static final class HitWindow {
        private final int[] ttl = new int[4];
        private long clock = -1;
        private UUID owner;

        boolean record(UUID player, long now) {
            int elapsed = !player.equals(owner) || now < clock ? WINDOW : (int)Math.min(WINDOW, now - clock);
            if (ttl[0] > elapsed) { // Ages 0..99 are in the window; age 100 has expired.
                clear();
                return true;
            }
            for (int i = 1; i < ttl.length; i++) ttl[i - 1] = Math.max(0, ttl[i] - elapsed);
            ttl[ttl.length - 1] = WINDOW;
            clock = now;
            owner = player;
            return false;
        }

        private void clear() {
            Arrays.fill(ttl, 0);
            clock = -1;
            owner = null;
        }

        void write(WriteView view, long now) {
            if (owner == null || now < clock || now - clock >= WINDOW) return;
            view.put("HurtHitOwner", Uuids.INT_STREAM_CODEC, owner);
            view.putLong("HurtHitClock", clock);
            for (int i = 0; i < ttl.length; i++) if (ttl[i] > now - clock) view.putInt("HurtHit" + i, ttl[i]);
        }

        void read(ReadView view, long now) {
            clear();
            long saved = view.getLong("HurtHitClock", -1L);
            // Never turn an old 600-tick save into four fresh hits by clamping its timers.
            if (saved < 0 || saved > now || now - saved >= WINDOW || view.getInt("HurtHit3", 0) != WINDOW) return;
            owner = view.read("HurtHitOwner", Uuids.INT_STREAM_CODEC).orElse(null);
            if (owner == null) return;
            clock = saved;
            int limit = WINDOW;
            for (int i = ttl.length - 1; i >= 0; i--) {
                int value = view.getInt("HurtHit" + i, 0);
                if (value <= now - clock || value > limit) break;
                ttl[i] = limit = value;
            }
        }
    }

    private boolean validOwner(ServerPlayerEntity owner) {
        return owner != null && owner.isAlive() && !owner.isSpectator() && teto.isAlive()
                && owner.getEntityWorld() == teto.getEntityWorld() && teto.isOwner(owner);
    }

    /** Called by TetoEntity.damage only after a successful direct melee hit. */
    boolean hit(ServerPlayerEntity owner) {
        if (!validOwner(owner)) return false;
        if (celebrating()) {
            transition(Phase.QUIET);
            stopGesture();
        }
        if (active()) {
            if (phase == Phase.WORDS) cancelWords();
            if (invited()) {
                stopGesture();
                transition(cold() ? Phase.COLD : Phase.DISTRUST);
                if (secluded()) seekIn = 1;
                return true;
            }
            if (!secluded() || !secured || !room.contains(teto.getEntityPos()) || !room.inside(owner) || strikes >= 3) return true;
            if (++strikes == 3) {
                teto.bond.repeatedViolence();
                if (phase != Phase.LOCKED) {
                    remaining = 0;
                    transition(Phase.DISTRUST);
                }
                intruding = true;
                teto.getNavigation().stop();
                teto.remember("breakdown");
                teto.diary.exchange("hit", "diary.tetogotchi.room_breakdown");
                TetoDialogue.tell(owner, "room_breakdown");
                play(TetoAction.BREAKDOWN);
                sound(TetoSound.BREAKDOWN);
            }
            return true;
        }
        if (!hits.record(owner.getUuid(), now())) return false;
        teto.bond.repeatedViolence();
        resetRoute();
        transition(promised ? Phase.LOCKED : Phase.HURT);
        room.observe(owner.getEntityWorld(), true);
        if (promised && brokenPromises < Integer.MAX_VALUE) brokenPromises++;
        lastDay = owner.getEntityWorld().getTimeOfDay();
        remaining = initial = promised ? LOCKOUT : DAY - Math.floorMod(lastDay, DAY);
        notes = strikes = sobIn = refusalWait = moodCooldown = 0;
        cried = lastSobWasRefusal = startled = shelterOnly = false;
        teto.bond.lose(10);
        teto.addEmotion(-65, 85, 85, 12);
        teto.getNavigation().stop();
        teto.rest.cancelRoute();
        teto.superSetTarget(null);
        teto.calledTicks = teto.restTicks = 0;
        teto.disputeStarted = true;
        teto.breadWhileOffended = false;
        teto.offendedTicks = teto.avoidTicks = 0;
        var key = promised ? "room_broken" : "room_shout";
        TetoDialogue.tell(owner, key);
        teto.diary.exchange("hit", "talk.tetogotchi." + key);
        note("tear_first");
        teto.romance.faceHugPartner(owner);
        play(TetoAction.OUTBURST);
        sound(TetoSound.SHOUT);
        teto.syncToOwner(owner);
        return true;
    }

    private void transition(Phase next) {
        phase = next;
        choiceId = hint = 0;
    }

    private boolean available(ServerPlayerEntity owner) {
        return validOwner(owner) && !owner.isDisconnected() && safe() && !owner.isOnFire() && !owner.isSleeping() && !owner.hasVehicle()
                && teto.squaredDistanceTo(owner) <= 100;
    }

    private boolean close(ServerPlayerEntity owner) {
        return available(owner) && teto.squaredDistanceTo(owner) <= 6.25 && teto.canSee(owner);
    }

    boolean offer(ServerPlayerEntity owner, ItemStack stack) {
        if (phase != Phase.FLOWER || !close(owner) || stack.isEmpty() || !stack.isIn(ItemTags.FLOWERS)
                || stack != owner.getMainHandStack() && stack != owner.getOffHandStack()) return false;
        teto.diary.exchange("room_flower", "diary.tetogotchi.room_flower", stack.getItem());
        stack.decrementUnlessCreative(1, owner);
        transition(Phase.ADMISSION);
        teto.romance.faceHugPartner(owner);
        play(TetoAction.TAKE_FLOWERS);
        return true;
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if (text == null || text.length() > 128 || !active()) return false;
        String answer = switch (text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s,!?…:.]+", " ").strip()) {
            case "прости", "прости меня", "извини", "извини меня", "прости пожалуйста", "прости меня пожалуйста",
                    "прошу прощения", "я прошу прощения", "sorry", "i am sorry", "i'm sorry", "please forgive me", "forgive me" -> "room_sorry";
            case "я виноват", "я виновата", "моя вина", "это моя вина", "я был неправ", "я была неправа",
                    "я был не прав", "я была не права", "я признаю свою вину", "i was wrong", "it's my fault", "it was my fault" -> "room_admit";
            case "обещаю", "я обещаю", "обещаю больше так не делать", "обещаю больше не бить тебя", "обещаю больше тебя не бить",
                    "я больше не буду тебя бить", "обещаю больше не буду", "i promise", "i promise i won't hit you again",
                    "i promise never to hit you again" -> "room_promise";
            default -> "";
        };
        return !answer.isEmpty() && answer.equals(choice()) && respond(owner);
    }

    boolean reply(ServerPlayerEntity owner, int id, String answer) {
        return id > 0 && id == choiceId && !choice().isEmpty() && choice().equals(answer) && respond(owner);
    }

    private boolean respond(ServerPlayerEntity owner) {
        if (!available(owner)) return false;
        switch (phase) {
            case DISTRUST -> {
                if (!secured || !room.outside(owner) || gesture == TetoAction.BREAKDOWN) return false;
                stopDefense();
                stopGesture();
                transition(Phase.WORDS);
                TetoDialogue.tell(owner, "room_doubt");
                words.begin(owner);
            }
            case COLD -> {
                if (!close(owner)) return false;
                transition(Phase.FLOWER);
                prompt(owner, "room_flower");
            }
            case ADMISSION -> {
                if (gesture == TetoAction.TAKE_FLOWERS || !close(owner)) return false;
                transition(Phase.PROMISE);
                prompt(owner, "room_word");
            }
            case PROMISE -> {
                if (!close(owner)) return false;
                makeUp(owner);
            }
            default -> { return false; }
        }
        return true;
    }

    boolean playingWords(ServerPlayerEntity owner) {
        return phase == Phase.WORDS && secured && available(owner) && room.outside(owner);
    }

    private void cancelWords() {
        transition(Phase.DISTRUST);
        words.reset();
    }

    void wordsResult(ServerPlayerEntity owner, boolean success) {
        if (!playingWords(owner)) return;
        resetRoute();
        transition(success ? Phase.FLOWER : Phase.COLD);
        if (!success) {
            remaining = initial = COLD;
            lastDay = owner.getEntityWorld().getTimeOfDay();
            teto.diary.exchange("hurt_alone", "diary.tetogotchi.room_cold");
        }
        prompt(owner, success ? "room_invite" : "room_cold");
        teto.syncToOwner(owner);
    }

    private void makeUp(ServerPlayerEntity owner) {
        promised = true;
        remaining = 0;
        resetRoute();
        transition(Phase.TEARS);
        teto.clearDispute();
        teto.sadness = 0;
        teto.addEmotion(45, 0, 0, 0);
        teto.dream.stress(200);
        teto.remember("make_up");
        teto.diary.exchange("room_promise", "diary.tetogotchi.room_peace");
        TetoDialogue.tell(owner, "room_peace");
        if (teto.progression.deepenBond()) {
            owner.sendMessage(Text.translatable("message.tetogotchi.room_deeper").formatted(Formatting.GOLD), false);
        }
        teto.romance.faceHugPartner(owner);
        play(TetoAction.HAPPY_TEARS);
        sound(TetoSound.RELIEF);
        teto.syncToOwner(owner);
    }

    private void note(String key) {
        teto.diary.exchange("hurt_alone", "diary.tetogotchi." + key);
        notes++;
    }

    private void sound(TetoSound cue) {
        if (!teto.isSilent()) teto.playSound(cue.event.value(), cue.gain, .97F + .06F * teto.getRandom().nextFloat());
    }

    private void sob() {
        if (active()) play(TetoAction.CRY);
        else teto.setVisualAction(TetoAction.CRY, 46);
        sound(TetoSound.SOB);
        if (!active() || notes == 1) { teto.dream.stress(150); teto.remember("tears"); }
        if (active()) sobIn = remaining > initial - 1200 ? 180 + teto.getRandom().nextInt(140) : 800 + teto.getRandom().nextInt(700);
    }

    private void tears(ServerWorld world) {
        if (teto.visualAction() != TetoAction.CRY && teto.visualAction() != TetoAction.BREAKDOWN
                && teto.visualAction() != TetoAction.HAPPY_TEARS || teto.actionTicks() <= 0 || teto.actionTicks() % 7 != 0) return;
        var cheek = teto.getEyePos().add(teto.getRotationVector().multiply(.24));
        world.spawnParticles(ParticleTypes.FALLING_WATER, cheek.x, cheek.y - .05, cheek.z, 2, .08, .015, .08, .008);
    }

    void heartbreak(ServerPlayerEntity owner) {
        if (active() || !validOwner(owner) || moodCooldown > 0 && lastSobWasRefusal) return;
        // The answer can arrive while the proposal gesture is still playing.
        refusalWait = REFUSAL_WAIT;
        tryMoodSob(owner);
    }

    private void tryMoodSob(ServerPlayerEntity owner) {
        if (teto.actionTicks() > 0 || teto.isBusyWithAction() || teto.hurtTime > 0 || owner.hurtTime > 0
                || owner.isSleeping() || owner.isOnFire() || !safe() || teto.getTarget() != null || teto.isRegrouping()
                || teto.isCalled() || teto.isResting() || teto.isHeadingToBed() || teto.isBedLocked()
                || teto.buildingPen() || teto.life.dating() || teto.dialogue.occupied() || teto.kissAskTicks > 0
                || teto.weddingPending || !teto.getNavigation().isIdle()) return;
        lastSobWasRefusal = refusalWait > 0;
        refusalWait = 0;
        moodCooldown = SOB_COOLDOWN;
        cried = true;
        String key = lastSobWasRefusal ? "tear_refusal" : teto.offense > teto.sadness ? "tear_offense" : "tear_sadness";
        teto.diary.exchange("sob", "diary.tetogotchi." + key);
        sob();
    }

    private void tickMood(ServerWorld world) {
        if (moodCooldown > 0) moodCooldown--;
        int feeling = Math.max(teto.sadness, teto.offense);
        if (feeling < CALM) cried = false;
        boolean crying = teto.visualAction() == TetoAction.CRY;
        if (!crying && refusalWait == 0 && (cried || moodCooldown > 0 || feeling < STRONG)) return;
        var owner = teto.getOwner() instanceof ServerPlayerEntity p && validOwner(p) ? p : null;
        if (crying) {
            if (owner == null || !safe() || teto.hurtTime > 0 || teto.getTarget() != null) teto.clearVisualAction();
            else tears(world);
        } else if (owner != null) tryMoodSob(owner);
        if (refusalWait > 0) refusalWait--;
    }

    private boolean safe() {
        return !teto.isFrightened() && !teto.isOnFire() && !teto.isSleeping() && !teto.isEscapingFluid()
                && !teto.isBoosting() && !teto.isFlightMode() && !teto.isTouchingWater()
                && !teto.hasPassengers() && !teto.hasVehicle() && teto.nearbyHostiles() == 0
                && !TetoFluidEscapeGoal.needsRescue(teto);
    }

    private void resetRoute() {
        if (seeking > 0) teto.getNavigation().stop();
        path.reset();
        room.reset();
        stopDefense();
        secured = false;
        seekIn = seeking = 0;
    }

    private static int duration(TetoAction action) {
        return switch (action) {
            case OUTBURST -> 38;
            case CRY -> 46;
            case SCARED -> 48;
            case DOOR_WARNING -> 32;
            case PUSH_BACK -> 22;
            case BREAKDOWN -> 64;
            case PANIC_PUSH -> 18;
            case TAKE_FLOWERS -> 42;
            case HAPPY_TEARS -> 70;
            case MAKE_UP_HUG -> 110;
            case MAKE_UP_KISS -> 100;
            case WRITE_DIARY -> 80;
            default -> 0;
        };
    }

    private void play(TetoAction action) {
        gesture = action;
        left = duration(action);
        showGesture();
    }

    private void showGesture() {
        if (gesture == TetoAction.WRITE_DIARY) teto.showWork(gesture, duration(gesture), new ItemStack(Items.FEATHER));
        else teto.setVisualAction(gesture, duration(gesture));
        teto.getDataTracker().set(TetoEntity.ACTION_TICKS, left);
    }

    private void stopGesture() {
        if (gesture != TetoAction.IDLE && teto.visualAction() == gesture) teto.clearVisualAction();
        gesture = TetoAction.IDLE;
        left = 0;
    }

    private void stopDefense() {
        intruding = false;
        pushIn = 0;
        if (gesture == TetoAction.DOOR_WARNING || gesture == TetoAction.PUSH_BACK || gesture == TetoAction.PANIC_PUSH) stopGesture();
    }

    private boolean inReach(ServerPlayerEntity owner) {
        return secluded() && secured && room.inside(owner) && room.contains(teto.getEntityPos()) && close(owner)
                && !owner.isTouchingWater() && !owner.isGliding() && teto.squaredDistanceTo(owner) <= 4;
    }

    private void contact(ServerWorld world, ServerPlayerEntity owner) {
        if (!intruding || !inReach(owner)) return;
        if (!teto.isSilent()) teto.playSound(SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, .52F, 1.25F);
        if (owner.isInCreativeMode() || world.getDifficulty() == Difficulty.PEACEFUL || owner.getHealth() <= 2) return;
        // Vanilla scales mob damage by 1.5 on Hard, before armour and absorption.
        float budget = (owner.getHealth() - 2) / (world.getDifficulty() == Difficulty.HARD ? 1.5F : 1F);
        float amount = Math.min(gesture == TetoAction.PANIC_PUSH ? 1F : .5F, budget);
        if (amount > 0) owner.damage(world, world.getDamageSources().mobAttack(teto), amount);
    }

    private void animate(ServerWorld world, ServerPlayerEntity owner) {
        if (left == 0) return;
        if (celebrating() || intruding || gesture == TetoAction.OUTBURST || gesture == TetoAction.TAKE_FLOWERS
                || gesture == TetoAction.CRY && phase == Phase.LOCKED && !secured) teto.romance.faceHugPartner(owner);
        if (teto.visualAction() != gesture) {
            if (gesture == TetoAction.PUSH_BACK || gesture == TetoAction.PANIC_PUSH) {
                stopGesture();
                return;
            }
            showGesture();
        }
        left--;
        if (teto.actionTicks() != left) teto.getDataTracker().set(TetoEntity.ACTION_TICKS, left);
        tears(world);
        int elapsed = duration(gesture) - left;
        if (gesture == TetoAction.PUSH_BACK && elapsed == 8 || gesture == TetoAction.PANIC_PUSH && elapsed == 7) contact(world, owner);
        if (left > 0) return;
        var finished = gesture;
        stopGesture();
        switch (finished) {
            case OUTBURST -> sob();
            case BREAKDOWN -> {
                pushIn = 0;
                if (!intruding && phase == Phase.DISTRUST) askForSpace(owner);
            }
            case TAKE_FLOWERS -> prompt(owner, "room_fault");
            case HAPPY_TEARS -> {
                transition(Phase.HUG);
                play(TetoAction.MAKE_UP_HUG);
            }
            case MAKE_UP_HUG -> {
                transition(Phase.KISS);
                play(TetoAction.MAKE_UP_KISS);
            }
            case MAKE_UP_KISS -> transition(Phase.QUIET);
            default -> { }
        }
    }

    private void defend(ServerPlayerEntity owner) {
        if (gesture == TetoAction.BREAKDOWN) return;
        if (!intruding) {
            intruding = true;
            teto.getNavigation().stop();
            teto.remember("room_intrusion");
            teto.diary.exchange("room_enter", "diary.tetogotchi.room_enter");
            TetoDialogue.tell(owner, "room_leave");
            play(TetoAction.DOOR_WARNING);
            sound(TetoSound.SHOUT);
        }
        if (pushIn > 0) pushIn--;
        if (left > 0 || pushIn > 0 || !inReach(owner)) return;
        play(strikes >= 3 ? TetoAction.PANIC_PUSH : TetoAction.PUSH_BACK);
        pushIn = strikes >= 3 ? 38 : 64;
    }

    private void missingDoor(ServerPlayerEntity owner) {
        if (startled || room.missing() == null) return;
        startled = true;
        var key = switch (room.missing()) {
            case NEVER -> "room_none";
            case OWNER -> "room_broke_door";
            case BLAST -> "room_blast";
            case UNKNOWN -> "room_gone";
        };
        TetoDialogue.tell(owner, key);
        teto.diary.exchange("hurt_alone", "diary.tetogotchi." + key);
        teto.addEmotion(-8, 10, 8, 12);
        play(TetoAction.SCARED);
        sound(TetoSound.SOB);
    }

    private void seek(ServerWorld world, ServerPlayerEntity owner) {
        if (seekIn > 0) { seekIn--; return; }
        if (seeking == 0) {
            if (teto.actionTicks() > 0) return;
            if (!shelterOnly) room.observe(world, true);
            if (room.entrance() == null) {
                shelterOnly = true;
                missingDoor(owner);
                if (left > 0) return;
            }
            path.start();
            seeking = 420;
            return;
        }
        if (--seeking > 400) return;
        var result = seeking == 0 ? TetoPrivacy.Result.BLOCKED : path.seekRoom(owner, room);
        // The first half of SHUT_DOOR pulls the panel closed. Do not wait for its follow-through.
        if (path.closedEntry() && room.valid()) {
            secured = true;
            room.sync(true);
            path.reset();
            seeking = 0;
        } else if (result != TetoPrivacy.Result.MOVING) {
            teto.getNavigation().stop();
            resetRoute();
            if (!shelterOnly) {
                shelterOnly = true;
                missingDoor(owner);
                return;
            }
            room.hideHere();
            secured = true;
            TetoDialogue.tell(owner, "room_hide");
        }
    }

    private void advanceDay(ServerWorld world, ServerPlayerEntity owner) {
        if (remaining == 0) return;
        long today = world.getTimeOfDay();
        long elapsed = Math.max(0, today - lastDay);
        lastDay = today;
        // A broken promise costs two full days in the room or shelter, excluding the walk there.
        if (phase == Phase.LOCKED && remaining == LOCKOUT && !secured) return;
        remaining -= (int)Math.min(remaining, elapsed);
        if (remaining > 0) return;
        if (phase == Phase.HURT) {
            resetRoute();
            stopGesture();
            transition(Phase.QUIET);
            teto.offense = Math.min(teto.offense, 30);
            teto.anger = Math.min(teto.anger, 25);
            teto.sadness = Math.min(teto.sadness, 40);
            teto.disputeStarted = teto.outfit.angry() || teto.diary.offended();
            teto.diary.exchange("hurt_alone", "talk.tetogotchi.hurt_end");
            if (owner != null) TetoDialogue.tell(owner, "hurt_end");
        } else if (phase == Phase.LOCKED) {
            transition(Phase.DISTRUST);
            if (owner != null) askForSpace(owner);
        } else {
            stopGesture();
            transition(Phase.PROMISE);
            if (owner != null) prompt(owner, "room_thaw");
        }
        if (owner != null) teto.syncToOwner(owner);
    }

    void tick(ServerWorld world) {
        room.observe(world, false);
        if (phase == Phase.QUIET) { tickMood(world); return; }
        var owner = teto.getOwner() instanceof ServerPlayerEntity p && validOwner(p) ? p : null;
        advanceDay(world, owner);
        if (phase == Phase.QUIET) return;
        if (hint > 0) hint--;
        if (active()) {
            teto.offense = Math.max(70, teto.offense);
            teto.sadness = Math.max(55, teto.sadness);
        }
        if (owner == null || !safe() || owner.isOnFire() || owner.isSleeping()) {
            room.sync(false);
            stopDefense();
            if (seeking > 0) resetRoute();
            if (phase == Phase.WORDS) words.tick(owner);
            if (left > 0 && teto.visualAction() == gesture) teto.clearVisualAction();
            return;
        }
        if (celebrating()) {
            if (!close(owner)) { stopGesture(); transition(Phase.QUIET); return; }
            teto.getNavigation().stop();
            animate(world, owner);
            return;
        }
        if (!secluded()) { animate(world, owner); return; }
        boolean open = secured && room.open();
        boolean exiting = open && room.inside(owner);
        if (secured && !exiting && !(room.hidden() ? room.contains(teto.getEntityPos()) : room.valid())) {
            if (phase == Phase.WORDS) cancelWords();
            resetRoute();
            if (open) seekIn = 20;
            shelterOnly = room.missing() != null;
            missingDoor(owner);
        }
        room.sync(secured && !room.hidden() && !open);
        boolean entered = secured && room.inside(owner);
        if (!entered && intruding) {
            stopDefense();
            if (phase == Phase.DISTRUST && gesture != TetoAction.BREAKDOWN) {
                hint = 0;
                askForSpace(owner);
            }
        }
        // Moving out of earshot pauses a question without refunding the one retry.
        if (phase == Phase.WORDS && !secured) cancelWords();
        if (phase == Phase.WORDS) {
            words.tick(owner);
            if (!entered) return;
        }
        if (sobIn > 0) sobIn--;
        animate(world, owner);
        if (entered) { defend(owner); return; }
        if (left > 0) return;
        if (!secured) { seek(world, owner); return; }
        if (teto.actionTicks() > 0) return;
        if (notes == 1 || remaining > 0 && (notes == 2 && remaining <= initial / 2 || notes == 3 && remaining <= 1200)) {
            note(notes == 1 ? "tear_room" : notes == 2 ? "tear_middle" : "tear_last");
            play(TetoAction.WRITE_DIARY);
        } else if (sobIn == 0 && (remaining > 1200 || phase == Phase.DISTRUST)) sob();
    }

    void write(WriteView view) {
        room.write(view);
        words.write(view);
        if (promised) view.putBoolean("HurtPromised", true);
        if (brokenPromises > 0) view.putInt("HurtBroken", brokenPromises);
        if (phase == Phase.QUIET) {
            hits.write(view, now());
            if (moodCooldown > 0) view.putInt("SobCooldown", moodCooldown);
            if (cried) view.putBoolean("SobCried", true);
            if (lastSobWasRefusal && moodCooldown > 0) view.putBoolean("SobRefusal", true);
            if (refusalWait > 0) view.putInt("SobPending", refusalWait);
            return;
        }
        view.putString("HurtPhase", phase.name());
        view.putInt("HurtInitial", initial);
        view.putInt("HurtRemaining", remaining);
        view.putLong("HurtLastDay", lastDay);
        view.putInt("HurtNotes", notes);
        view.putInt("HurtSobIn", sobIn);
        view.putInt("HurtStrikes", strikes);
        view.putInt("HurtHint", hint);
        view.putInt("HurtPushIn", pushIn);
        view.putInt("HurtChoice", choiceId);
        view.putInt("HurtSeekIn", seekIn);
        view.putInt("HurtSeeking", seeking);
        view.putBoolean("HurtSecured", secured);
        view.putBoolean("HurtEntered", intruding);
        view.putBoolean("HurtHide", shelterOnly);
        view.putBoolean("HurtStartled", startled);
        if (left > 0) {
            view.putString("HurtGesture", gesture.name());
            view.putInt("HurtGestureLeft", left);
        }
        if (seeking > 0 || teto.visualAction() == TetoAction.SHUT_DOOR) path.writeRoute(view);
    }

    void read(ReadView view) {
        stopGesture();
        resetRoute();
        room.read(view);
        words.read(view);
        promised = view.getBoolean("HurtPromised", false);
        brokenPromises = Math.max(0, view.getInt("HurtBroken", 0));
        long today = teto.getEntityWorld() == null ? 0 : teto.getEntityWorld().getTimeOfDay();
        remaining = Math.clamp(view.getInt("HurtRemaining", 0), 0, COLD);
        String saved = view.getString("HurtPhase", "");
        transition(Phase.QUIET);
        for (var state : Phase.values()) if (state.name().equals(saved)) phase = state;
        if (saved.isEmpty() && remaining > 0) {
            phase = Phase.HURT;
            remaining = DAY - Math.floorMod(today, DAY);
        }
        moodCooldown = Math.clamp(view.getInt("SobCooldown", 0), 0, SOB_COOLDOWN);
        cried = view.getBoolean("SobCried", false);
        lastSobWasRefusal = view.getBoolean("SobRefusal", false);
        refusalWait = Math.clamp(view.getInt("SobPending", 0), 0, REFUSAL_WAIT);
        if (phase == Phase.QUIET) {
            hits.read(view, now());
            return;
        }
        hits.clear();
        lastDay = view.getLong("HurtLastDay", today);
        initial = Math.clamp(view.getInt("HurtInitial", remaining), 1, COLD);
        if (phase == Phase.HURT || phase == Phase.LOCKED || phase == Phase.COLD) remaining = Math.max(1, Math.min(remaining, initial));
        else if (!invited()) remaining = 0;
        notes = Math.clamp(view.getInt("HurtNotes", 1), 1, 4);
        sobIn = Math.clamp(view.getInt("HurtSobIn", 0), 0, 1500);
        strikes = Math.clamp(view.getInt("HurtStrikes", 0), 0, 3);
        hint = Math.clamp(view.getInt("HurtHint", 0), 0, 100);
        pushIn = Math.clamp(view.getInt("HurtPushIn", 0), 0, 64);
        choiceId = Math.max(0, view.getInt("HurtChoice", 0));
        secured = secluded() && room.settled() && view.getBoolean("HurtSecured", false);
        intruding = secured && view.getBoolean("HurtEntered", false);
        shelterOnly = view.getBoolean("HurtHide", false);
        startled = view.getBoolean("HurtStartled", false);
        seekIn = Math.clamp(view.getInt("HurtSeekIn", 0), 0, 260);
        seeking = secured || !secluded() ? 0 : Math.clamp(view.getInt("HurtSeeking", 0), 0, 420);
        path.readRoute(view, room, seeking > 0);
        String clip = view.getString("HurtGesture", "");
        for (var action : TetoAction.values()) {
            if (!action.name().equals(clip)) continue;
            left = Math.clamp(view.getInt("HurtGestureLeft", 0), 0, duration(action));
            if (left > 0) { gesture = action; showGesture(); }
            break;
        }
        if (celebrating() && left == 0) transition(Phase.QUIET);
        room.sync(secured && room.valid() && safe());
    }
}
