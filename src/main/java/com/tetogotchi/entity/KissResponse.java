package com.tetogotchi.entity;

import net.minecraft.server.network.ServerPlayerEntity;

import java.util.UUID;

/** One invitation, two gestures and a single kiss credit. An interrupted hug never pays the bonus. */
final class KissResponse {
    private final TetoEntity pet;
    private UUID partner;
    private TetoAction phase, reply;
    private int bonus;

    KissResponse(TetoEntity pet) { this.pet = pet; }

    boolean active() { return partner != null; }

    private boolean close(ServerPlayerEntity player) {
        return pet.sharedSafe(player, 2) && pet.canHug(player) && pet.dialogue.canKiss()
                && !pet.wantsSpace() && !pet.solitude.active() && !pet.isLeaving()
                && pet.isOnGround() && player.isOnGround() && !player.isSneaking()
                && !pet.isOnFire() && !player.isOnFire() && pet.hurtTime == 0 && player.hurtTime == 0;
    }

    boolean canStart(ServerPlayerEntity player, TetoAction answer) {
        return !active() && close(player) && !pet.isBusyWithAction() && !pet.visualAction().isWork()
                && (answer == TetoAction.FIREWORK_KISS || pet.kissCooldown == 0)
                && (answer != TetoAction.LONG_KISS || pet.longKiss.ready());
    }

    boolean start(ServerPlayerEntity player, TetoAction answer) {
        if (!canStart(player, answer)) return false;
        partner = player.getUuid();
        reply = answer;
        phase = TetoAction.RECEIVE_KISS;
        pet.dialogue.pause();
        pet.getNavigation().stop();
        pet.romance.faceHugPartner(player);
        pet.setVisualAction(phase, 25);
        return true;
    }

    void cancel() {
        if (active() && pet.visualAction() == phase) {
            if (phase == TetoAction.LONG_KISS) pet.longKiss.cancel();
            pet.clearVisualAction();
        }
        partner = null;
        phase = reply = null;
        bonus = 0;
    }

    void credited(int joy) {
        if (active() && phase == reply && bonus == 0) bonus = joy;
    }

    private void say(ServerPlayerEntity player, String key) {
        TetoDialogue.tell(player, key);
        pet.diary.exchange("kiss", "talk.tetogotchi." + key);
    }

    void tick() {
        if (!active()) return;
        if (!(pet.getOwner() instanceof ServerPlayerEntity player) || !partner.equals(player.getUuid())
                || pet.visualAction() != phase || !close(player)) { cancel(); return; }
        pet.getNavigation().stop();
        pet.romance.faceHugPartner(player);
        int elapsed = pet.actionTotalTicks() - pet.actionTicks();
        if (elapsed == Math.round(phase.contact() * pet.actionTotalTicks())) {
            if (phase == TetoAction.RECEIVE_KISS) {
                say(player, "kiss_surprised");
            } else if (phase == TetoAction.HUG && bonus > 0) {
                pet.addEmotion(bonus, 0, 0, 0);
                bonus = 0;
                pet.hugCooldown = TetoEntity.HUG_COOLDOWN_TICKS;
                pet.attention.hugged();
                say(player, "kiss_embrace");
                pet.syncToOwner(player);
            }
        }
        if (pet.actionTicks() > 1) return;
        if (phase == TetoAction.RECEIVE_KISS) {
            phase = TetoAction.BASHFUL;
            pet.addShyness(18);
            pet.setVisualAction(phase, 38);
        } else if (phase == TetoAction.BASHFUL) {
            pet.clearVisualAction();
            phase = reply;
            if (reply == TetoAction.LONG_KISS) pet.longKiss.request(player);
            else if (reply == TetoAction.FIREWORK_KISS) pet.romance.afterFireworks(player);
            else pet.setVisualAction(TetoAction.KISS, TetoEntity.KISS_TICKS);
            if (pet.visualAction() != reply) cancel();
        } else if (phase == reply && bonus > 0) {
            phase = TetoAction.HUG;
            pet.setVisualAction(phase, TetoEntity.HUG_TICKS);
        } else cancel();
    }
}
