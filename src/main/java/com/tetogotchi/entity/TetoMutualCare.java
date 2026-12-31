package com.tetogotchi.entity;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

final class TetoMutualCare {
    private final TetoEntity teto;
    private final TetoHouse house;
    private BlockPos death, goal;
    private String dimension = "";
    private long expiry, next, until, questionUntil;
    private int token;
    private boolean returning;
    TetoMutualCare(TetoEntity teto) { this.teto = teto; house = new TetoHouse(teto); }
    static void register() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayerEntity owner)) return;
            for (var pet : owner.getEntityWorld().getEntitiesByClass(TetoEntity.class, owner.getBoundingBox().expand(32),
                    t -> t.isOwner(owner) && t.isAlive() && !t.isSleeping() && t.squaredDistanceTo(owner) <= 1024 && t.canSee(owner))) {
                var aid = pet.aid;
                aid.cancel();
                aid.teto.dream.stress(120);
                aid.death = owner.getBlockPos().toImmutable();
                aid.dimension = owner.getEntityWorld().getRegistryKey().getValue().toString();
                aid.expiry = aid.now() + 24000;
                aid.next = aid.now() + 60;
                pet.diary.exchange("aid", "talk.tetogotchi.aid_witness");
            }
        });
    }
    private long now() { return teto.getEntityWorld().getTime(); }
    boolean busy() { return goal != null || token != 0; }
    void cancel() { if (goal != null) teto.getNavigation().stop(); goal = null; token = 0; }
    private boolean canLead(ServerPlayerEntity owner) {
        return teto.sharedSafe(owner) && teto.mode() == TetoMode.FOLLOW && !teto.outing.busy() && !teto.support.busy()
                && !teto.support.needsSpace() && !teto.routine.busy() && !teto.kitchen.busy() && !teto.pastimes.busy()
                && !teto.solitude.celebrating() && !teto.bond.leaving();
    }
    private boolean witnessed() {
        return death != null && now() < expiry && dimension.equals(teto.getEntityWorld().getRegistryKey().getValue().toString());
    }
    private void say(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner, "aid_" + key);
        teto.diary.exchange("aid", "talk.tetogotchi.aid_" + key);
        teto.dialogue.pause();
    }
    private void offer(ServerPlayerEntity owner, boolean items) {
        returning = items;
        token = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        questionUntil = now() + 600;
        next = now() + 2400;
        String key = items ? "aid_items" : "aid_home";
        owner.sendMessage(TetoDialogue.line(key).append(TetoDialogue.button(token, "aid_yes", teto.getId()))
                .append(TetoDialogue.button(token, "aid_no", teto.getId())), false);
        teto.diary.exchange("aid", "talk.tetogotchi." + key);
        teto.setVisualAction(TetoAction.SHELTER_CALL, 42);
        teto.dialogue.pause();
    }
    boolean chat(ServerPlayerEntity owner, String text) {
        if (token != 0 && text.matches("да|давай|yes|нет|no")) return reply(owner, token, text.matches("нет|no") ? "aid_no" : "aid_yes");
        if (!canLead(owner) || busy() || teto.isBusyWithAction() || teto.dialogue.occupied()) return false;
        if (text.matches("проводи к вещам|покажи где я погиб|take me to my items") && witnessed()) offer(owner, true);
        else if (text.matches("проводи домой|take me home") && teto.home.destination(false) != null) offer(owner, false);
        else return false;
        return true;
    }
    boolean reply(ServerPlayerEntity owner, int id, String answer) {
        if (token == 0 || id != token || now() >= questionUntil || !canLead(owner) || !answer.matches("aid_yes|aid_no")) return false;
        token = 0;
        if (answer.equals("aid_no")) { if (returning) death = null; say(owner, "no_ok"); return true; }
        goal = returning ? (witnessed() ? death : null) : teto.home.destination(false);
        if (goal == null) return false;
        until = now() + 6000;
        say(owner, "follow");
        return true;
    }
    void tick(ServerPlayerEntity owner) {
        if (busy() && !canLead(owner)) { cancel(); return; }
        if (token != 0 && now() >= questionUntil) token = 0;
        if (goal != null) {
            if (now() >= until || (returning ? !witnessed() : !goal.equals(teto.home.destination(false)))) { cancel(); return; }
            if (goal.isWithinDistance(owner.getEntityPos(), 4)) {
                cancel(); if (returning) death = null; say(owner, "arrived"); return;
            }
            if (teto.squaredDistanceTo(owner) > 36 || goal.isWithinDistance(teto.getEntityPos(), 3)) { teto.getNavigation().stop(); return; }
            if (teto.age % 20 != 0) return;
            var delta = goal.toCenterPos().subtract(teto.getEntityPos());
            var step = teto.getEntityPos().add(delta.normalize().multiply(Math.min(10, delta.length())));
            if (!owner.getEntityWorld().isChunkLoaded(ChunkPos.toLong(BlockPos.ofFloored(step)))
                    || !teto.getNavigation().startMovingTo(step.x, step.y, step.z, .85)) { cancel(); say(owner, "blocked"); }
            return;
        }
        if (teto.age % 40 != 0 || now() < next || !canLead(owner) || teto.isBusyWithAction() || teto.dialogue.busy()
                || !teto.canSee(owner) || teto.visualAction().isWork()) return;
        if (witnessed()) offer(owner, true);
        else if (owner.getHungerManager().getFoodLevel() <= 8 && teto.squaredDistanceTo(owner) <= 4 && house.bringFood(owner)) {
            next = now() + 2400; say(owner, "food"); teto.personality.experience("kindness");
        } else if (owner.getHealth() <= 8 && teto.home.destination(false) != null && !house.sheltered(owner)) offer(owner, false);
    }
    void write(WriteView v) {
        v.putLong("AidNext", next);
        if (death != null) { v.putLong("AidDeath", death.asLong()); v.putString("AidWorld", dimension); v.putLong("AidExpiry", expiry); }
    }
    void read(ReadView v) {
        cancel(); next = v.getLong("AidNext", 0); dimension = v.getString("AidWorld", "");
        expiry = v.getLong("AidExpiry", 0); death = dimension.isEmpty() ? null : BlockPos.fromLong(v.getLong("AidDeath", 0));
    }
}
