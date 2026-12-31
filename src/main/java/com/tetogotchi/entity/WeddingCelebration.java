package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;

/** The vows persist. The gestures belong only to the moment both players are together. */
final class WeddingCelebration {
    private enum Phase { IDLE, JOY, APPROACH, BOUQUET, HUG, KISS }
    private ItemStack flower = ItemStack.EMPTY;
    private final TetoEntity teto;
    private Phase phase = Phase.IDLE;
    private int approachUntil;

    WeddingCelebration(TetoEntity teto) { this.teto = teto; }
    boolean active() { return phase != Phase.IDLE; }
    void reset() { phase = Phase.IDLE; flower = ItemStack.EMPTY; }

    void start(ServerPlayerEntity owner, ItemStack gift) {
        flower = gift.copyWithCount(1);
        phase = Phase.JOY;
        teto.getNavigation().stop();
        teto.romance.faceHugPartner(owner);
        teto.setVisualAction(TetoAction.WEDDING, TetoEntity.WEDDING_TICKS);
        teto.dialogue.pause();
    }

    private boolean safe(ServerPlayerEntity owner) {
        return owner.isAlive() && !owner.isSpectator() && !owner.isSleeping() && !owner.hasVehicle()
                && owner.getEntityWorld() == teto.getEntityWorld() && !owner.isOnFire() && owner.hurtTime == 0
                && !teto.isSleeping() && !teto.isResting() && !teto.hasPassengers() && !teto.hasVehicle()
                && !teto.isCalled() && !teto.isOffended() && !teto.isFrightened() && !teto.isOnFire()
                && !teto.isEscapingFluid() && !TetoFluidEscapeGoal.needsRescue(teto) && teto.hurtTime == 0
                && teto.getTarget() == null && teto.nearbyHostiles() == 0 && teto.squaredDistanceTo(owner) <= 25
                && teto.canSee(owner);
    }

    void tick() {
        TetoAction expected = switch (phase) {
            case JOY -> TetoAction.WEDDING;
            case BOUQUET -> TetoAction.BOUQUET;
            case HUG -> TetoAction.HUG;
            case KISS -> TetoAction.KISS;
            default -> TetoAction.IDLE;
        };
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner) || !safe(owner)
                || (teto.actionTicks() > 0 && teto.visualAction() != expected)
                || ((phase == Phase.BOUQUET || phase == Phase.HUG || phase == Phase.KISS) && !teto.canHug(owner))) {
            if (phase == Phase.APPROACH && !teto.isEscapingFluid() && !teto.isFrightened()) teto.getNavigation().stop();
            if (teto.visualAction() == expected) teto.clearVisualAction();
            reset();
            return;
        }
        teto.romance.faceHugPartner(owner);
        if (phase == Phase.BOUQUET && teto.actionTicks() == 23) {
            var contact = teto.getEntityPos().lerp(owner.getEntityPos(), 0.36);
            owner.getEntityWorld().spawnParticles(ParticleTypes.CHERRY_LEAVES, contact.x, contact.y + 1.3,
                    contact.z, 8, 0.18, 0.1, 0.1, 0.01);
            TetoDialogue.tell(owner, "wedding_flowers");
            teto.diary.exchange("wedding_flowers", "talk.tetogotchi.wedding_flowers", flower.getItem());
        }
        if (teto.actionTicks() > 1) return;
        switch (phase) {
            case JOY -> {
                phase = Phase.APPROACH;
                approachUntil = teto.age + 60;
                teto.clearVisualAction();
            }
            case APPROACH -> {
                if (teto.canHug(owner)) {
                    teto.getNavigation().stop();
                    phase = Phase.BOUQUET;
                    owner.swingHand(Hand.MAIN_HAND, true);
                    teto.showWork(TetoAction.BOUQUET, 44, flower);
                } else if (teto.age >= approachUntil) {
                    teto.getNavigation().stop();
                    reset();
                } else if (teto.squaredDistanceTo(owner) <= 4 && Math.abs(owner.getY() - teto.getY()) <= 0.6) {
                    teto.getMoveControl().moveTo(owner.getX(), owner.getY(), owner.getZ(), 0.65);
                } else if ((approachUntil - teto.age) % 5 == 4) teto.getNavigation().startMovingTo(owner, 1.0);
            }
            case BOUQUET -> {
                phase = Phase.HUG;
                teto.setVisualAction(TetoAction.HUG, TetoEntity.HUG_TICKS);
                teto.hugCooldown = TetoEntity.HUG_COOLDOWN_TICKS;
                moment(owner, "wedding_hug", "hug");
            }
            case HUG -> {
                phase = Phase.KISS;
                teto.setVisualAction(TetoAction.KISS, TetoEntity.KISS_TICKS);
                teto.kissCooldown = TetoEntity.KISS_COOLDOWN_TICKS;
                moment(owner, "wedding_kiss", "kiss");
            }
            case KISS, IDLE -> reset();
        }
    }

    private void moment(ServerPlayerEntity owner, String key, String event) {
        TetoDialogue.tell(owner, key);
        teto.diary.exchange(key, "talk.tetogotchi." + key);
        teto.diary.note(event);
        if (phase == Phase.HUG) teto.attention.hugged();
        else teto.attention.kissed(false);
    }
}
