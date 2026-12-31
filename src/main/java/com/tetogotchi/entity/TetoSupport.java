package com.tetogotchi.entity;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import java.util.List;

/** A conversation holds a topic and the requested response, never a copy of player chat. */
final class TetoSupport {
    private static final List<String> CHOICES = List.of("eq_listen", "eq_hug", "eq_space", "eq_advice");
    private final TetoEntity teto;
    private String topic = "", preference = "", later = "";
    private long until, space, check, approach, expiry;
    private int token, turn;
    private boolean listen;
    TetoSupport(TetoEntity teto) { this.teto = teto; }
    private long now() { return teto.getEntityWorld().getTime(); }
    boolean busy() { return approach > 0 || token != 0; }
    boolean needsSpace() { return space > 0 && now() < space; }
    void returnToOwner() { space = 0; }
    void interrupt() {
        if (approach > 0) teto.getNavigation().stop();
        approach = 0;
        token = 0;
    }
    private void finish() {
        interrupt();
        topic = later = "";
        turn = 0;
        check = until = 0;
        listen = false;
    }
    private void say(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner, "eq_" + key);
        teto.diary.exchange("support", "talk.tetogotchi.eq_" + key);
        teto.dialogue.pause();
    }
    private boolean safe(ServerPlayerEntity owner) {
        return teto.sharedSafe(owner) && !teto.solitude.celebrating() && !teto.bond.leaving() && !teto.kitchen.busy()
                && !teto.outing.busy() && !teto.pastimes.busy() && !teto.longKiss.busy() && !teto.routine.busy()
                && !teto.aid.busy() && !teto.romance.celebrating() && !teto.journey.celebrating() && teto.canSee(owner);
    }
    private void offer(ServerPlayerEntity owner) {
        if (!safe(owner) || teto.dialogue.occupied()) return;
        token = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE-1);
        expiry = now() + 600;
        var line = TetoDialogue.line("eq_offer");
        if (!preference.isEmpty()) line.append(TetoDialogue.button(token, preference, teto.getId()));
        for (String choice : CHOICES) if (!choice.equals(preference)) line.append(TetoDialogue.button(token, choice, teto.getId()));
        owner.sendMessage(line, false);
    }
    boolean reply(ServerPlayerEntity owner, int id, String action) {
        if (token == 0 || token != id || now() >= expiry || !CHOICES.contains(action) || !safe(owner)) return false;
        choose(owner, action);
        return true;
    }
    private void choose(ServerPlayerEntity owner, String action) {
        interrupt();
        preference = action;
        until = now() + 2400;
        listen = action.equals("eq_listen");
        switch (action) {
            case "eq_space" -> {
                finish();
                space = now() + 2400;
                teto.getNavigation().stop();
                if (safe(owner) && !teto.busyPose()) teto.setVisualAction(TetoAction.GIVE_SPACE, 44);
                say(owner, "space_ok");
            }
            case "eq_hug" -> {
                if (safe(owner) && !teto.isBusyWithAction() && !teto.visualAction().isWork()) approach = now() + 140;
                else say(owner, "listen_ok");
            }
            case "eq_listen" -> {
                say(owner, "listen_ok");
                if (safe(owner) && !teto.isBusyWithAction() && !teto.visualAction().isWork()) teto.setVisualAction(TetoAction.LISTEN_CLOSE, 64);
            }
            case "eq_advice" -> say(owner, topic + "_advice");
            default -> throw new IllegalArgumentException(action);
        }
    }
    boolean chat(ServerPlayerEntity owner, String raw, boolean addressed) {
        String text = SupportLexicon.normalize(raw);
        if (text.isEmpty() || !owner.isAlive() || !teto.isOwner(owner) || teto.isSleeping() || teto.bond.leaving()) return false;
        boolean ongoing = !topic.isEmpty() && now() < until;
        String detected = SupportLexicon.classify(text);
        boolean urgent = detected.equals("danger");
        if (!urgent && (ongoing || addressed || check > 0)) {
            if (text.matches("не хочу об этом.*|не спрашивай об этом.*|закроем тему|drop it|i don t want to talk about it")) {
                finish(); say(owner, "stop"); return true;
            }
            if (text.matches("все нормально|я в порядке|мне уже лучше|i m fine|i am fine|i feel better")) {
                finish(); say(owner, "fine"); return true;
            }
            if (text.matches("оставь меня одного|оставь меня одну|дай мне побыть одному|хочу побыть один|give me space|leave me alone")) {
                choose(owner, "eq_space"); return true;
            }
            if (ongoing && text.matches("обними меня|обними|можно обнять|hug me|a hug")) { choose(owner, "eq_hug"); return true; }
            if (ongoing && text.matches("дай совет|что мне делать|посоветуй.*|what should i do|any advice")) { choose(owner, "eq_advice"); return true; }
        }
        boolean listening = text.matches(".*(?:без советов|не хочу советов|просто выслушай|не давай советов|just listen|no advice|don t give me advice).*");
        if (detected.isEmpty() && !listening && !(ongoing && text.matches("(?:он|она|они|а потом|и еще|а я|мне опять|я опять|из за этого|he|she|they|and then|i also) .+"))) return false;
        if (!ongoing) { turn = 0; listen = false; topic = "vent"; }
        if (!detected.isEmpty() && !(ongoing && detected.equals("vent"))) topic = detected;
        until = now() + 2400;
        space = 0;
        token = 0;
        if (urgent) {
            finish(); say(owner, "danger_a"); return true;
        }
        if (topic.equals("sad") && check == 0 && turn == 0) { later = topic; check = now() + 3600; }
        if (listening) { choose(owner, "eq_listen"); return true; }
        if (turn >= 4 && !listen && safe(owner) && !teto.dialogue.occupied() && teto.getRandom().nextInt(1_000_000) == 0) {
            say(owner, owner.getEntityWorld().isDay() ? "close_day" : "close_night"); finish(); return true;
        }
        String suffix = switch (turn % 5) { case 0 -> "a"; case 1 -> "more"; case 2 -> "b"; case 3 -> listen ? "c" : "ask"; default -> "c"; };
        say(owner, topic + "_" + suffix);
        if (++turn == 1 && !listen) offer(owner);
        return true;
    }
    void tick(ServerPlayerEntity owner) {
        if (busy() && !safe(owner)) interrupt();
        if (token != 0 && now() >= expiry) token = 0;
        if (approach > 0) {
            if (now() >= approach || teto.busyPose()) interrupt();
            else if (teto.squaredDistanceTo(owner) <= 2.25 && teto.canHug(owner)) {
                interrupt();
                teto.romance.faceHugPartner(owner);
                teto.setVisualAction(TetoAction.CONSOLE_HUG, 110);
                teto.remember("hug");
                say(owner, "hug_ok");
            } else if (teto.age % 10 == 0 && teto.mode() == TetoMode.FOLLOW) teto.getNavigation().startMovingTo(owner, 1);
        }
        if (teto.visualAction() == TetoAction.CONSOLE_HUG) {
            if (!safe(owner) || teto.squaredDistanceTo(owner) > 3.24) teto.clearVisualAction();
            else teto.romance.faceHugPartner(owner);
        }
        if (check > 0 && now() > check + 12000) { later = ""; check = 0; }
        if (check > 0 && now() >= check && now() >= until && !needsSpace() && !teto.isBusyWithAction() && safe(owner) && !teto.dialogue.busy()) {
            topic = later; later = ""; check = 0; until = now() + 1200; turn = 1;
            say(owner, topic + "_later");
        }
    }
    void write(WriteView v) {
        v.putString("SupportStyle", preference); v.putLong("SupportSpace", space);
        v.putString("SupportFollowUp", later); v.putLong("SupportCheck", check);
    }
    void read(ReadView v) {
        finish();
        preference = v.getString("SupportStyle", "");
        if (!CHOICES.contains(preference)) preference = "";
        space = v.getLong("SupportSpace", 0);
        if (v.getString("SupportFollowUp", "").equals("sad")) { later = "sad"; check = v.getLong("SupportCheck", 0); }
    }
}
