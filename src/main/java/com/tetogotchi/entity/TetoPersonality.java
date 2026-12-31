package com.tetogotchi.entity;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import java.util.List;

final class TetoPersonality {
    private static final List<String> INTERESTS = List.of("home", "adventure", "music", "fishing", "kindness");
    private final TetoEntity teto;
    private final int[] scores = new int[INTERESTS.size()];
    private final long[] next = new long[INTERESTS.size() + 1];
    private int trust = 20;
    private long nextTalk, nextCold;
    private boolean apologize;

    TetoPersonality(TetoEntity teto) { this.teto = teto; }
    int trust() { return trust; }
    void changeTrust(int amount) { trust = Math.clamp(trust + amount, 0, 100); }
    private long now() { return teto.getEntityWorld() == null ? teto.age : teto.getEntityWorld().getTime(); }
    boolean prefers(String name) {
        int i = INTERESTS.indexOf(name);
        if (i < 0) return false;
        int best = Math.floorMod(teto.getUuid().hashCode(), scores.length);
        for (int k = 0; k < scores.length; k++) if (scores[k] > scores[best]) best = k;
        return i == best;
    }
    void experience(String event) {
        int slot = switch (event) {
            case "home", "garden", "cooking", "animals", "pen" -> 0;
            case "trip", "adventure", "mining" -> 1;
            case "music", "game" -> 2;
            case "fishing" -> 3;
            case "kindness", "flower", "cured", "hug", "reunion", "make_up", "favorite" -> 4;
            case "betrayed", "breakdown", "room_intrusion", "neglect", "heartbreak" -> 5;
            default -> -1;
        };
        if (slot < 0 || now() < next[slot]) return;
        next[slot] = now() + (slot == 5 ? 200 : 1200);
        if (slot == 5) { trust = Math.max(0, trust - 4); return; }
        if (scores[slot] >= 100) for (int k = 0; k < scores.length; k++) scores[k] /= 2;
        scores[slot]++;
        trust = Math.min(100, trust + (slot == 4 ? 2 : 1));
    }
    private void say(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner, key);
        teto.diary.exchange("personality", "talk.tetogotchi." + key);
        teto.dialogue.pause();
    }
    boolean chat(ServerPlayerEntity owner, String text) {
        if (text.matches("ты меня не поняла|ты не так поняла|you misunderstood me")) {
            apologize = true;
            nextTalk = now() + 100;
            return true;
        }
        if (!text.matches("что тебе нравится|что ты любишь делать|what do you enjoy|what do you like doing")) return false;
        for (String name : INTERESTS) if (prefers(name)) { say(owner, "interest_" + name); break; }
        return true;
    }
    void tick(ServerPlayerEntity owner) {
        if (!apologize || now() < nextTalk || !teto.sharedSafe(owner) || teto.dialogue.busy() || teto.isBusyWithAction()
                || teto.support.needsSpace() || !teto.canSee(owner)) return;
        if (teto.squaredDistanceTo(owner) > 6.25) {
            if (teto.age % 20 == 0 && teto.mode() == TetoMode.FOLLOW) teto.getNavigation().startMovingTo(owner, .9);
            return;
        }
        apologize = false;
        teto.setVisualAction(TetoAction.SAY_SORRY, 56);
        say(owner, "my_mistake");
    }
    boolean coldRequest(ServerPlayerEntity owner, String text) {
        if (!teto.solitude.cold() || !SupportLexicon.normalize(text).matches("помоги|помоги мне|help|help me")) return false;
        if (now() >= nextCold) { say(owner, "cold_refuse"); nextCold = now() + 400; }
        return true;
    }
    void coldTick(ServerPlayerEntity owner) {
        if (teto.getTarget() != null) teto.setTarget(null);
        if (teto.age % 100 == 0 && now() >= nextCold && teto.squaredDistanceTo(owner) < 9 && teto.canSee(owner)
                && !teto.isSleeping() && teto.visualAction() == TetoAction.IDLE && teto.nearbyHostiles() == 0) {
            teto.setVisualAction(TetoAction.LOOK_AWAY, 36);
            nextCold = now() + 600;
        }
    }
    void write(WriteView v) {
        v.putInt("PersonalTrust", trust);
        v.putBoolean("OwnApology", apologize);
        v.putLong("OwnApologyAt", nextTalk);
        v.putLong("ColdLookAt", nextCold);
        for (int i=0; i<scores.length; i++) v.putInt("Interest_" + INTERESTS.get(i), scores[i]);
        for (int i=0; i<next.length; i++) v.putLong("InterestNext" + i, next[i]);
    }
    void read(ReadView v) {
        trust = Math.clamp(v.getInt("PersonalTrust", 20), 0, 100);
        apologize = v.getBoolean("OwnApology", false);
        nextTalk = v.getLong("OwnApologyAt", 0);
        nextCold = v.getLong("ColdLookAt", 0);
        for (int i=0; i<scores.length; i++) scores[i] = Math.clamp(v.getInt("Interest_" + INTERESTS.get(i), 0), 0, 100);
        for (int i=0; i<next.length; i++) next[i] = v.getLong("InterestNext" + i, 0);
    }
}
