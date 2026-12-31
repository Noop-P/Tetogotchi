package com.tetogotchi.entity;

import java.util.List;
import java.util.UUID;

/** Exercises the same one-shot consent and save validation used by both server entry points. */
public final class ProposalCheck {
    public static void main(String[] args) { run(); }

    private static void expect(boolean ok, String scenario) {
        if (!ok) throw new AssertionError("Proposal: " + scenario);
    }

    public static void run() {
        UUID teto = UUID.randomUUID(), owner = UUID.randomUUID(), other = UUID.randomUUID();
        var offer = new TetoProposal(teto, owner);
        String book = offer.stamp();
        var yes = List.of("да");
        expect(offer.belongsTo(teto, owner) && !offer.belongsTo(other, owner) && !offer.belongsTo(teto, other), "pair");
        expect(!offer.answerBook(book, yes) && !offer.reply(0, "marry") && !offer.confirmed(), "no ring");
        offer = TetoProposal.restore(teto, owner, book, 0, false);
        expect(offer != null && offer.id() == 0 && !offer.confirmed(), "unsigned save");
        expect(offer.acceptRing() && !offer.confirmed(), "ring alone");
        int id = offer.id();
        expect(id > 0 && !offer.acceptRing() && offer.id() == id, "duplicate ring");
        for (String choice : new String[]{"да", "yes", "no", "later", "inspect", "Marry", ""}) {
            expect(!offer.reply(id, choice), "unrelated reply: " + choice);
        }
        expect(!offer.reply(id - 1, "marry") && !offer.confirmed(), "stale button");
        expect(TetoProposal.restore(other, owner, book, id, true) == null, "other Teto");
        expect(TetoProposal.restore(teto, other, book, id, true) == null, "other owner");
        expect(TetoProposal.restore(teto, owner, book, id, false) == null, "missing ring flag");
        expect(TetoProposal.restore(teto, owner, book, 0, true) == null, "missing button");
        expect(TetoProposal.restore(teto, owner, book.substring(0, book.length() - 1) + "?", id, true) == null, "corrupt token");

        var loaded = TetoProposal.restore(teto, owner, book, id, true);
        expect(loaded != null && !loaded.confirmed() && loaded.id() == id && loaded.stamp().equals(book), "reload");
        expect(!loaded.answerBook("", yes) && !loaded.answerBook(new TetoProposal(teto, owner).stamp(), yes), "unmarked or stale book");
        expect(!loaded.answerBook(book, List.of()) && !loaded.answerBook(book, List.of("да", "нет")), "page count");
        for (String text : new String[]{"", "нет", "да!", "да, согласен", "да\nнет", "да\u200b", "yes please", "ye\u017f"}) {
            expect(!loaded.answerBook(book, List.of(text)) && !loaded.confirmed(), "extra text: " + text);
        }
        expect(loaded.answerBook(book, List.of("  ДА\n")) && loaded.confirmed(), "Russian book");
        expect(!loaded.reply(id, "marry") && !loaded.answerBook(book, yes), "replay after book");
        expect(offer.reply(id, "marry") && offer.confirmed(), "explicit button");
        expect(!offer.reply(id, "marry") && !offer.answerBook(book, yes), "replay after button");

        var legacy = TetoProposal.restore(teto, owner, "", 0, true);
        expect(legacy != null && legacy.id() > 0 && !legacy.confirmed() && !legacy.acceptRing(), "legacy ring");
        expect(!legacy.answerBook(book, yes) && legacy.answerBook(legacy.stamp(), List.of("Yes")), "fresh legacy book");
        expect(TetoProposal.restore(teto, owner, "", 0, false) == null, "legacy paper cannot grant a ring");
        for (boolean ru : new boolean[]{true, false}) {
            var current = new TetoProposal(teto, owner);
            var pages = TetoLetter.pages(ru, "Player", 15, 7, true);
            current.setLetter(pages);
            current.acceptRing();
            expect(pages.size() == 14 && pages.getFirst().contains("Player") && pages.get(3).contains("15")
                    && pages.get(6).contains("7"), "personal letter");
            expect(!current.answerBook(current.stamp(), pages) && !current.answerBook(current.stamp(), yes), "missing answer or letter");
            var edit = new java.util.ArrayList<>(pages);
            for (String wrong : new String[]{"Нет", "Да?", "yes no", "Я подумаю", "\n"}) {
                edit.set(edit.size()-1, pages.getLast() + wrong);
                expect(!current.answerBook(current.stamp(), edit), "rejected answer " + wrong);
                expect(current.asksToDecline(current.stamp(), edit) == wrong.equals("Нет"), "decline only on exact word");
                expect(!current.asksToDecline("", edit) && !current.confirmed(), "book alone never ends relationship");
            }
            edit.set(edit.size()-1, pages.getLast() + (ru ? "Да" : "Yes"));
            edit.set(0, "yes");
            expect(!current.answerBook(current.stamp(), edit), "wrong page");
            edit.set(0, pages.getFirst());
            expect(current.answerBook(current.stamp(), edit) && !current.answerBook(current.stamp(), edit), "last page once");
        }
        System.out.println("ProposalCheck: owner, Teto, ring, save migration, explicit replies and replay OK");
    }
}
