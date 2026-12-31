package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;

/** Affection can change independently of earned branch levels. A locked bar is absent. */
final class TetoBond {
    private static final int MINUTE = 1200, FADE = 15 * MINUTE;
    private final TetoEntity teto;
    private final TetoLeave leave;
    private int love = -1;
    private int elapsed, initialFriendship, bashfulCooldown, affectionCooldown;
    private int priorRomance, priorLove, choiceId;
    private String expected = "";
    private boolean reunionContact;
    private boolean cruelDeparture;

    void repeatedViolence() {
        if (teto.progression.romanceRejected() && !leaving()) cruelDeparture = true;
    }

    TetoBond(TetoEntity teto) {
        this.teto = teto;
        leave = new TetoLeave(teto);
    }

    int value() {
        if (!teto.progression.isRomanceUnlocked()) return -1;
        if (love < 0) love = teto.progression.isMarried() ? 85 : 20 + 5 * teto.progression.getLevel(SkillBranch.ROMANCE);
        return love;
    }

    void gain(int amount) {
        if (amount > 0 && value() >= 0) love = Math.min(100, love + amount);
    }

    void lose(int amount) {
        if (amount > 0 && value() >= 0) love = Math.max(0, love - amount);
    }

    void compliment() {
        teto.addShyness(value() >= 70 ? 4 : 8);
        if (affectionCooldown == 0) {
            gain(1);
            affectionCooldown = MINUTE;
        }
    }

    void reject(ServerPlayerEntity owner) {
        if (!teto.progression.isWeddingReady()) return;
        initialFriendship = teto.progression.getXp(SkillBranch.FRIENDSHIP);
        priorRomance = teto.progression.getXp(SkillBranch.ROMANCE);
        priorLove = value();
        teto.progression.declineProposal();
        cruelDeparture = false;
        elapsed = 0;
        love = -1;
        teto.clearPromise();
        teto.kissAskTicks = 0;
        teto.dialogue.endRomance();
        teto.addEmotion(-85, 88, 28, 0);
        teto.addShyness(18);
        teto.remember("heartbreak");
        say(owner, "heartbreak");
        com.tetogotchi.network.SceneCue.send(owner,teto.getId(),com.tetogotchi.network.SceneCue.GRIEF,200);
        teto.solitude.heartbreak(owner);
        teto.syncToOwner(owner);
    }

    boolean leaving() { return leave.active(); }
    boolean paused() { return leave.paused(); }
    boolean awaitingKiss() { return leaving() && paused() && expected.equals("stay_kiss"); }

    void prompt(ServerPlayerEntity owner, String key, String nextChoice) {
        expected = nextChoice;
        choiceId = expected.isEmpty() ? 0 : 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        if (!expected.equals("stay_kiss")) {
            var line = TetoDialogue.line(key);
            if (choiceId != 0) line.append(TetoDialogue.button(choiceId, expected, teto.getId()));
            owner.sendMessage(line, false);
        }
        teto.diary.exchange(key, "talk.tetogotchi." + key);
    }

    boolean reply(ServerPlayerEntity owner, int id, String choice) {
        return !expected.equals("stay_kiss") && id != 0 && id == choiceId && expected.equals(choice) && respond(owner, choice);
    }

    boolean respond(ServerPlayerEntity owner, String choice) {
        return leaving() && teto.progression.romanceRejected() && teto.isOwner(owner) && owner.isAlive()
                && !owner.isSpectator() && owner.getEntityWorld() == teto.getEntityWorld() && leave.respond(owner, choice);
    }

    void chat(ServerPlayerEntity owner, String input) {
        if (input.length() > 160) return;
        String choice = switch (input.replace('ё', 'е').replaceAll("[\\s,!?…:.]+", " ").strip()) {
            case "стой", "постой", "подожди", "остановись", "не уходи", "пожалуйста не уходи", "wait", "stop", "please stay" -> "stay_stop";
            case "прости меня", "прости меня пожалуйста", "я был неправ", "я была неправа", "я был не прав", "я была не права",
                    "я искренне сожалею", "прости меня я был неправ", "прости меня я была неправа", "чистосердечное",
                    "прости меня я не хочу тебя потерять", "i'm sorry", "i am sorry", "please forgive me" -> "stay_sorry";
            case "поцелуй", "поцелуй меня", "поцеловать", "целую", "поцелуемся", "kiss", "kiss me" -> "stay_kiss";
            default -> "";
        };
        if (!choice.isEmpty()) respond(owner, choice);
    }

    void rescued(ServerPlayerEntity owner) {
        if (!teto.progression.romanceRejected() || leaving()) return;
        teto.progression.reconcile(initialFriendship, priorRomance);
        cruelDeparture = false;
        love = priorLove;
        elapsed = choiceId = 0;
        expected = "";
        teto.romance.afterReunion();
        teto.clearDispute();
        teto.setMode(TetoMode.FOLLOW);
        teto.getNavigation().stop();
        teto.sadness = Math.min(25, teto.sadness);
        teto.addEmotion(35, -10, 0, 0);
        teto.romance.faceHugPartner(owner);
        reunionContact=false;
        teto.setVisualAction(TetoAction.REUNION_KISS, 104);
        TetoDialogue.tell(owner,"reunion_start");
        teto.applySkillAttributes();
        teto.syncToOwner(owner);
    }

    void contact(ServerPlayerEntity owner) {
        if(reunionContact || !teto.isOwner(owner) || !teto.canHug(owner) || teto.visualAction()!=TetoAction.REUNION_KISS) return;
        reunionContact=true;
        gain(4);
        teto.addShyness(22);
        teto.remember("reunion");
        teto.diary.exchange("stay_home","talk.tetogotchi.stay_home");
        teto.syncToOwner(owner);
    }

    void tick(ServerPlayerEntity owner) {
        if(reunionContact) {
            if(teto.visualAction()!=TetoAction.REUNION_KISS) reunionContact=false;
            else if(teto.actionTicks()==28) {
                reunionContact=false;
                TetoDialogue.tell(owner,"reunion_blush");
                teto.dialogue.pause();
            }
        }
        if (affectionCooldown > 0) affectionCooldown--;
        if (bashfulCooldown > 0) bashfulCooldown--;
        if (leaving()) { leave.tick(owner); return; }
        if (teto.progression.romanceRejected()) {
            if (elapsed < FADE && ++elapsed % MINUTE == 0) {
                int cap = initialFriendship * (FADE - elapsed) / FADE;
                teto.progression.setSkillXp(SkillBranch.FRIENDSHIP, Math.min(cap, teto.progression.getXp(SkillBranch.FRIENDSHIP)));
                teto.applySkillAttributes();
                if ((elapsed == 5 * MINUTE || elapsed == 12 * MINUTE) && !teto.solitude.active()) say(owner, elapsed == 5 * MINUTE ? "distance" : "packing");
                teto.syncToOwner(owner);
            }
            if (elapsed >= FADE && !teto.solitude.active() && !teto.isSleeping() && !teto.hasPassengers()
                    && !teto.hasVehicle() && !teto.isEscapingFluid() && !teto.isOnFire() && !teto.isFrightened()
                    && teto.getTarget() == null && !teto.isBusyWithAction() && !teto.visualAction().isWork()) leave.tick(owner);
            return;
        }
        if (teto.age % 20 != 0 || bashfulCooldown > 0 || teto.shyness < 48 || value() < 0
                || !teto.sharedSafe(owner) || teto.isBusyWithAction() || teto.visualAction().isWork() || teto.dialogue.busy()
                || teto.squaredDistanceTo(owner) > 12.25 || !teto.canSee(owner) || !teto.getNavigation().isIdle()) return;
        var direction = teto.getEyePos().subtract(owner.getEyePos()).normalize();
        if (owner.getRotationVector().dotProduct(direction) < .965) return;
        bashfulCooldown = 2400;
        teto.setVisualAction(TetoAction.BASHFUL, 49);
        teto.getLookControl().lookAt(owner, 20, 14);
        String key = teto.shyness >= 75 ? "shy_hide" : value() >= 65 ? "shy_stay" : "shy_glance";
        teto.addShyness(-9);
        teto.addEmotion(3, -2, 0, 0);
        teto.remember("bashful");
        say(owner, key);
    }

    private void say(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner, key);
        teto.diary.exchange(key, "talk.tetogotchi." + key);
        teto.dialogue.pause();
    }

    void write(WriteView view) {
        if (value() >= 0) view.putInt("TetoLove", love);
        view.putInt("TetoShyWait", bashfulCooldown);
        view.putInt("TetoComplimentWait", affectionCooldown);
        if (teto.progression.romanceRejected()) {
            view.putInt("TetoFarewellTime", elapsed);
            if (cruelDeparture) view.putBoolean("TetoCruelDeparture", true);
            view.putInt("TetoFriendshipAtRefusal", initialFriendship);
            view.putInt("TetoRomanceAtRefusal", priorRomance);
            view.putInt("TetoLoveAtRefusal", priorLove);
            if (choiceId > 0) {
                view.putInt("TetoStayId", choiceId);
                view.putString("TetoStayChoice", expected);
            }
            leave.write(view);
        }
    }

    void read(ReadView view) {
        love = Math.clamp(view.getInt("TetoLove", -1), -1, 100);
        bashfulCooldown = Math.clamp(view.getInt("TetoShyWait", 0), 0, 2400);
        affectionCooldown = Math.clamp(view.getInt("TetoComplimentWait", 0), 0, MINUTE);
        elapsed = Math.clamp(view.getInt("TetoFarewellTime", 0), 0, FADE);
        cruelDeparture = teto.progression.romanceRejected() && view.getBoolean("TetoCruelDeparture", false);
        initialFriendship = Math.clamp(view.getInt("TetoFriendshipAtRefusal", teto.progression.getXp(SkillBranch.FRIENDSHIP)), 0, SkillBranch.FRIENDSHIP.maxXp());
        priorRomance = Math.clamp(view.getInt("TetoRomanceAtRefusal", 0), 0, SkillBranch.ROMANCE.maxXp());
        priorLove = Math.clamp(view.getInt("TetoLoveAtRefusal", 20), 0, 100);
        expected = view.getString("TetoStayChoice", "");
        if (!java.util.Set.of("stay_stop", "stay_sorry", "stay_kiss").contains(expected)) expected = "";
        choiceId = expected.isEmpty() ? 0 : Math.max(0, view.getInt("TetoStayId", 0));
        if (teto.progression.romanceRejected()) leave.read(view);
    }
}
