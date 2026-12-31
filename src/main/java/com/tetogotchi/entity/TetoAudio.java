package com.tetogotchi.entity;

import com.tetogotchi.registry.TetoSound;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;

/** Server-only cue arbitration. Nothing is saved or replayed on load. */
final class TetoAudio {
    private final TetoEntity teto;
    private TetoSound pending;
    private int nextSoft, nextGesture, nextProgress, duckUntil, nextIdle;

    TetoAudio(TetoEntity teto) { this.teto = teto; }

    void progress(TetoSound cue) {
        if (pending == null || cue == TetoSound.UNLOCK || cue == TetoSound.LEVEL && pending == TetoSound.CLAIM) {
            pending = cue;
        }
    }

    void soft(TetoSound cue) {
        if (teto.age < nextSoft || teto.isSilent() || !(teto.getEntityWorld() instanceof ServerWorld)) return;
        float gain = teto.age < duckUntil || pending != null ? 0.75F : 1.0F;
        teto.playSound(cue.event.value(), cue.gain * gain, 0.98F + teto.getRandom().nextFloat() * 0.04F);
        nextSoft = teto.age + 36;
    }

    void cryOut() {
        if (teto.isSilent()) return;
        teto.playSound(TetoSound.SHOUT.event.value(), 1F, 1.04F);
        nextSoft = duckUntil = teto.age + 36;
    }

    void wedding() {
        if (teto.isSilent()) return;
        teto.playSound(TetoSound.VOW.event.value(), TetoSound.VOW.gain, 1);
        duckUntil = nextSoft = teto.age + 50;
    }

    private void send(ServerPlayerEntity owner, TetoSound cue, boolean spatial) {
        var group = spatial ? SoundCategory.NEUTRAL : SoundCategory.PLAYERS;
        float gain = !spatial && teto.age < duckUntil ? 0.75F : 1.0F;
        var source = spatial ? teto.getEyePos() : owner.getEyePos();
        owner.networkHandler.sendPacket(new PlaySoundS2CPacket(cue.event, group,
                source.x, source.y, source.z, cue.gain * gain, 1, teto.getRandom().nextLong()));
    }

    private boolean calm() {
        return !teto.isSleeping() && !teto.isOffended() && !teto.isFrightened() && !teto.isResting()
                && !teto.isOnFire() && !teto.isEscapingFluid() && !teto.isBoosting() && !teto.hasPassengers()
                && teto.getTarget() == null && teto.nearbyHostiles() == 0;
    }

    void tick() {
        if (teto.progression.consumeLevelUp()) {
            teto.attention.celebrate();
            progress(TetoSound.LEVEL);
        }
        if (teto.isSilent() || !(teto.getOwner() instanceof ServerPlayerEntity owner) || !owner.isAlive()
                || owner.isSpectator() || owner.getEntityWorld() != teto.getEntityWorld()) {
            pending = null;
            return;
        }
        TetoAction action = teto.visualAction();
        if (action.contact() > 0 && teto.age >= nextGesture && teto.actionTicks() > 0
                && teto.actionTotalTicks() - teto.actionTicks() == Math.round(action.contact() * teto.actionTotalTicks())
                && calm() && !owner.isSleeping() && (action == TetoAction.HUG ? teto.canHug(owner)
                : teto.squaredDistanceTo(owner) <= 36 && teto.canSee(owner))) {
            TetoSound cue = contact(action, permitsAffection(action), teto.sadness >= 45 || teto.isTired());
            if (cue != null) {
                send(owner, cue, true);
                nextGesture = teto.age + 18;
                nextSoft = duckUntil = teto.age + 26;
            }
        }
        if (pending != null && teto.age >= nextProgress) {
            send(owner, pending, false);
            int gap = pending == TetoSound.UNLOCK ? 32 : pending == TetoSound.LEVEL ? 22 : 10;
            nextProgress = teto.age + gap;
            duckUntil = Math.max(duckUntil, nextProgress);
            pending = null;
        }
        if (teto.age >= nextIdle) {
            nextIdle = teto.age + 650 + teto.getRandom().nextInt(800);
            if (teto.age > 200 && action == TetoAction.IDLE && calm() && teto.getNavigation().isIdle()
                    && !teto.dialogue.busy() && !teto.life.dating() && teto.squaredDistanceTo(owner) < 25
                    && teto.canSee(owner)) soft(teto.isSleepy() || teto.sadness >= 45 ? TetoSound.BREATH
                    : teto.joy >= 80 ? TetoSound.CHUCKLE : TetoSound.NOTICE);
        }
    }

    private boolean permitsAffection(TetoAction action) {
        if (!teto.progression.isRomanceUnlocked() || teto.wantsSpace()) return false;
        return switch (action) {
            case GOODNIGHT_CHEEK -> true;
            case DANCE_KISS -> teto.progression.isMarried();
            default -> teto.dialogue.canKiss();
        };
    }

    static TetoSound contact(TetoAction action, boolean romantic, boolean tired) {
        return switch (action) {
            case KISS, RECEIVE_KISS, GAMES_KISS, FIREWORK_KISS, LONG_KISS, TRIP_KISS, REUNION_KISS, MAKE_UP_KISS, PICNIC_KISS,
                    GOODNIGHT_CHEEK, GOODNIGHT_LIPS, DANCE_KISS -> romantic ? TetoSound.KISS : null;
            case HUG, MAKE_UP_HUG, CONSOLE_HUG, BACK_HUG -> romantic ? TetoSound.SIGH : TetoSound.GIFT;
            case TOUCH_SHOULDER, FIX_HELMET -> TetoSound.BREATH;
            case SHARE_MEAL, PICK_SOUVENIR, TEND_FLOWER -> TetoSound.GIFT;
            case PET -> tired ? TetoSound.BREATH : TetoSound.CHUCKLE;
            default -> null;
        };
    }
}
