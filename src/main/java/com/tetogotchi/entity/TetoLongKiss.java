package com.tetogotchi.entity;

import com.tetogotchi.network.AffectionPayload;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;

/** A request may wait for the player to come closer. Only a completed gesture earns rewards. */
final class TetoLongKiss {
    static final int DURATION = 100, COOLDOWN = 3600, AFTER = 6000;
    private final TetoEntity teto;
    private int cooldown, after, lines, wait, spam, spamWindow, fallbackDelay;
    private boolean active, shortOnly;

    TetoLongKiss(TetoEntity teto) { this.teto = teto; }
    boolean busy() { return active || wait > 0; }
    boolean ready() { return cooldown == 0 && !busy(); }

    boolean chat(ServerPlayerEntity owner, String text) {
        switch (text) {
            case "долгий поцелуй", "хочу долгий поцелуй", "поцелуй подольше", "поцелуй меня подольше",
                    "поцелуй меня надолго", "поцелуемся подольше", "можно долгий поцелуй", "долго целоваться",
                    "долго поцелуемся", "целоваться подольше", "long kiss", "kiss me longer", "kiss me for longer" -> teto.requestLongKiss(owner);
            default -> { return false; }
        }
        return true;
    }

    private void say(ServerPlayerEntity owner, String line) {
        TetoDialogue.tell(owner, line);
        teto.diary.exchange("long_kiss", "talk.tetogotchi." + line);
        teto.chatCooldown = Math.max(teto.chatCooldown, 360);
    }

    private boolean safe(ServerPlayerEntity owner) {
        return teto.sharedSafe(owner) && teto.dialogue.canKiss() && !teto.dialogue.occupied()
                && !teto.kitchen.busy() && !teto.romance.celebrating() && !teto.pastimes.busy()
                && !teto.pastimes.finishingDay() && !teto.isOnFire() && !owner.isOnFire()
                && owner.hurtTime == 0 && teto.hurtTime == 0 && teto.canSee(owner);
    }

    void request(ServerPlayerEntity owner) {
        if (!teto.isOwner(owner) || !teto.isAlive() || !owner.isAlive() || owner.isSpectator()
                || owner.getEntityWorld() != teto.getEntityWorld() || teto.squaredDistanceTo(owner) > 144) return;
        if (!teto.dialogue.canKiss()) { teto.romance.requestKiss(owner); return; }
        if (active || teto.isOffended()) return;
        if (cooldown > 0 && safe(owner)) {
            spamWindow = 600;
            if (++spam >= 5) {
                cancel();
                spam = 0;
                teto.offendedTicks = TetoEntity.OFFENDED_TICKS;
                teto.addEmotion(-10, 8, 25, 25);
                teto.setVisualAction(TetoAction.ANGRY, 90);
                say(owner, "kiss_push");
                teto.syncToOwner(owner);
                return;
            }
            if (spam == 3) { say(owner, "kiss_wait"); return; }
            if (fallbackDelay > 0 || wait > 0) return;
        }
        if (busy()) return;
        if (!safe(owner) || teto.isBusyWithAction() || teto.visualAction().isWork()) {
            say(owner, "unsafe");
            return;
        }
        shortOnly = cooldown > 0;
        wait = TetoEntity.KISS_ASK_TICKS;
        teto.getNavigation().stop();
        if (teto.squaredDistanceTo(owner) > 2.25) {
            say(owner, "kiss_near");
            approach(owner);
        }
        else begin(owner);
    }

    private void approach(ServerPlayerEntity owner) {
        if (teto.mode() == TetoMode.FOLLOW && teto.getNavigation().isIdle()) teto.getNavigation().startMovingTo(owner, .97);
    }

    private void begin(ServerPlayerEntity owner) {
        wait = 0;
        teto.getNavigation().stop();
        teto.romance.faceHugPartner(owner);
        if (shortOnly) {
            fallbackDelay = TetoEntity.KISS_COOLDOWN_TICKS;
            say(owner, "kiss_short");
            teto.romance.shortKiss(owner);
            return;
        }
        active = true;
        teto.setVisualAction(TetoAction.LONG_KISS, DURATION);
        if (!teto.romance.response.active()) say(owner, "kiss_start");
    }

    void tick() {
        if (cooldown > 0 && --cooldown == 0) spam = spamWindow = fallbackDelay = 0;
        if (spamWindow > 0 && --spamWindow == 0) spam = 0;
        if (fallbackDelay > 0) fallbackDelay--;
        if (after > 0) after--;
        if (!busy() && (after == 0 || lines == 0 || after % 900 != 0)) return;
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner) || !safeForOwner(owner)) { cancel(); return; }
        if (!busy()) {
            if (!teto.dialogue.busy() && !teto.isBusyWithAction()
                    && !teto.visualAction().isWork() && safe(owner) && teto.getRandom().nextInt(4) != 0) {
                int rank = teto.getRandom().nextInt(Integer.bitCount(lines));
                int choices = lines;
                while (rank-- > 0) choices &= choices - 1;
                int pick = Integer.numberOfTrailingZeros(choices);
                lines &= ~(1 << pick);
                say(owner, "kiss_after_" + (pick + 1));
                teto.setVisualAction(TetoAction.RELIEVED, 44);
            }
            return;
        }
        if (!safe(owner)) { cancel(); return; }
        if (wait > 0) {
            if (teto.busyPose() || teto.visualAction().isWork()) { cancel(); return; }
            teto.getLookControl().lookAt(owner, 30, 30);
            if (teto.squaredDistanceTo(owner) <= 2.25) begin(owner);
            else if (--wait == 0) { teto.getNavigation().stop(); say(owner, "kiss_later"); }
            else if (wait % 10 == 0) approach(owner);
            return;
        }
        if (teto.visualAction() != TetoAction.LONG_KISS || !teto.canHug(owner)) { cancel(); return; }
        teto.getNavigation().stop();
        teto.romance.faceHugPartner(owner);
        int elapsed = DURATION - teto.actionTicks();
        if (elapsed == 16 || elapsed == 46 || elapsed == 76) {
            owner.getEntityWorld().spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getEyeY() + 0.25, teto.getZ(),
                    3, 0.26, 0.08, 0.16, 0.005);
            if (elapsed == 16) AffectionPayload.send(owner, teto.getId());
        }
        if (teto.actionTicks() != 1) return;
        active = false;
        cooldown = COOLDOWN;
        after = AFTER;
        lines = 31;
        teto.romance.creditLongKiss(owner);
        owner.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, AFTER, 1), teto);
        owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, AFTER, 0), teto);
        owner.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, AFTER, 1), teto);
        owner.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, AFTER, 0), teto);
        owner.addStatusEffect(new StatusEffectInstance(StatusEffects.ABSORPTION, AFTER, 2), teto);
        if (!teto.romance.response.active()) say(owner, teto.progression.isMarried() ? "kiss_finish_married"
                : teto.shyness >= 50 ? "kiss_finish_shy" : teto.love() >= 65 ? "kiss_finish_close" : "kiss_finish");
        teto.dialogue.pause();
        teto.syncToOwner(owner);
    }

    private boolean safeForOwner(ServerPlayerEntity owner) {
        return owner.isAlive() && !owner.isSpectator() && owner.getEntityWorld() == teto.getEntityWorld();
    }

    void cancel() {
        if (wait > 0 && !teto.isFrightened() && !teto.isEscapingFluid() && teto.getTarget() == null) teto.getNavigation().stop();
        if (active && teto.visualAction() == TetoAction.LONG_KISS) teto.clearVisualAction();
        active = shortOnly = false;
        wait = 0;
    }

    void write(WriteView out) {
        out.putInt("LongKissCooldown", cooldown);
        out.putInt("LongKissAfter", after);
        out.putInt("LongKissLines", lines);
        out.putInt("LongKissSpam", spam);
        out.putInt("LongKissWindow", spamWindow);
        out.putInt("LongKissShort", fallbackDelay);
    }

    void read(ReadView in) {
        cancel();
        cooldown = Math.clamp(in.getInt("LongKissCooldown", 0), 0, COOLDOWN);
        after = Math.clamp(in.getInt("LongKissAfter", 0), 0, AFTER);
        lines = in.getInt("LongKissLines", 0) & 31;
        spamWindow = Math.clamp(in.getInt("LongKissWindow", 0), 0, 600);
        spam = spamWindow > 0 ? Math.clamp(in.getInt("LongKissSpam", 0), 0, 4) : 0;
        fallbackDelay = Math.clamp(in.getInt("LongKissShort", 0), 0, TetoEntity.KISS_COOLDOWN_TICKS);
    }
}
