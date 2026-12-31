package com.tetogotchi.entity;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** One book per offer. The chat button exists only after the server accepts a ring. */
final class TetoProposal {
    private final UUID companion, owner, token;
    private int id;
    private boolean confirmed;
    private List<String> letter = List.of();

    TetoProposal(UUID companion, UUID owner) {
        this(companion, owner, UUID.randomUUID(), 0);
    }

    private TetoProposal(UUID companion, UUID owner, UUID token, int id) {
        this.companion = companion;
        this.owner = owner;
        this.token = token;
        this.id = id;
    }

    boolean belongsTo(UUID companion, UUID owner) {
        return this.companion.equals(companion) && this.owner.equals(owner);
    }

    String stamp() { return companion + ":" + owner + ":" + token; }
    int id() { return id; }
    boolean confirmed() { return confirmed; }
    List<String> letter() { return letter; }
    void setLetter(List<String> pages) { letter = List.copyOf(pages); }

    boolean acceptRing() {
        if (id != 0) return false;
        id = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        return true;
    }

    boolean reply(int request, String choice) {
        if (confirmed || id == 0 || id != request || !"marry".equals(choice)) return false;
        confirmed = true;
        return true;
    }

    private String word(String stamp, List<String> pages) {
        if (confirmed || id == 0 || !stamp().equals(stamp) || pages.size() != Math.max(1, letter.size())) return "";
        String answer = pages.getLast();
        if (!letter.isEmpty()) {
            int last = letter.size() - 1;
            if (!letter.subList(0, last).equals(pages.subList(0, last))) return "";
            String question = letter.getLast().stripTrailing();
            if (!answer.startsWith(question)) return "";
            answer = answer.substring(question.length());
        }
        return answer.strip().toLowerCase(Locale.ROOT);
    }

    boolean asksToDecline(String stamp, List<String> pages) {
        String word = word(stamp, pages);
        return !letter.isEmpty() && (word.equals("нет") || word.equals("no"));
    }

    boolean answerBook(String stamp, List<String> pages) {
        String word = word(stamp, pages);
        if (!word.equals("да") && !word.equals("yes")) return false;
        confirmed = true;
        return true;
    }

    /** Old saves had only TetoRingGiven and a timer. Never restore consent from disk. */
    static TetoProposal restore(UUID companion, UUID owner, String stamp, int id, boolean ringGiven) {
        if (owner == null) return null;
        if (stamp.isEmpty() && id == 0 && ringGiven) {
            TetoProposal legacy = new TetoProposal(companion, owner);
            legacy.acceptRing();
            return legacy;
        }
        if (id < 0 || ringGiven != (id > 0) || stamp.length() != 3 * 36 + 2) return null;
        try {
            UUID token = UUID.fromString(stamp.substring(stamp.lastIndexOf(':') + 1));
            TetoProposal restored = new TetoProposal(companion, owner, token, id);
            return restored.stamp().equals(stamp) ? restored : null;
        } catch (IllegalArgumentException invalidToken) {
            return null;
        }
    }
}
