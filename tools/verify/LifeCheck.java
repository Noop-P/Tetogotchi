package com.tetogotchi.entity;

import static com.tetogotchi.entity.Conversation.*;

public final class LifeCheck {
    private static void expect(boolean ok) {
        if (!ok) throw new AssertionError("LifeCheck failed");
    }

    public static void main(String[] args) { run(); }

    private static void checkReplies() {
        var c = new Conversation();
        var history = new ReplyMemory();
        int old = c.ask(Topic.MINE);
        history.answer(c, old, "later");
        for (int i = 0; i < 600; i++) c.tick(true);
        expect(history.answer(c, old, "no") == null && c.pending());
        expect(history.answer(c, c.id(), "yes") == Topic.MINE);
        c.ask(Topic.MINE);
        expect(history.recall(c).equals("kept"));
        history.answer(c, c.id(), "no");
        c.ask(Topic.MINE);
        expect(history.recall(c).equals("no"));
        for (int i = 0; i < 600; i++) c.tick(true);
        c.ask(Topic.MINE);
        expect(history.recall(c).equals("no"));
        history.answer(c, c.id(), "yes");
        c.askHeart(25);
        history.answer(c, c.id(), "yes");
        c.askHeart(26);
        expect(history.recall(c).isEmpty());
        history.answer(c, c.id(), "no");
        c.askHeart(25);
        expect(history.recall(c).equals("yes"));
        System.out.println("ReplyCheck: reminder, stale ID, timeout, refusal and separate questions OK");
    }

    public static void run() {
        RespawnCheck.run();
        checkReplies();
        var c = new Conversation();
        int id = c.ask(Topic.BREAD);
        expect(c.answer(false, id, "yes") == null && c.pending());
        expect(c.answer(true, id, "yes") == Topic.BREAD);
        expect(c.answer(true, id, "yes") == null);
        id = c.ask(Topic.BREAD);
        expect(c.answer(true, id, "no") == null && !c.pending());
        id = c.ask(Topic.GARDEN);
        expect(c.answer(true, id, "later") == null);
        c = Conversation.restore(c.snapshot());
        for (int i = 0; i < 700; i++) expect(c.tick(false) == null);
        expect(c.tick(true) == Topic.GARDEN);
        expect(c.answer(true, id, "yes") == null);
        expect(c.answer(true, c.id(), "yes") == Topic.GARDEN);
        id = c.ask(Topic.SLEEP);
        for (int i = 0; i < 600; i++) expect(c.tick(true) == null);
        expect(!c.occupied() && c.answer(true, id, "yes") == null);
        id = c.ask(Topic.MEMORY);
        c.answer(true, id, "later");
        for (int i = 0; i < 599; i++) expect(c.tick(true) == null);
        expect(c.tick(true) == Topic.MEMORY);
        c = Conversation.restore(c.snapshot());
        expect(c.repeated() && c.answer(true, c.id(), "later") == null && !c.occupied());
        expect(!Topic.KISS.available(10, -1) && Topic.KISS.available(10, 2));
        expect(!Topic.MEMORY.available(4, -1) && Topic.MEMORY.available(8, -1));
        var privacy = new DiaryPrivacy();
        privacy.missing(true);
        expect(privacy.inspect(false, true) == DiaryPrivacy.Result.NONE);
        expect(privacy.tick(false, false, false) == DiaryPrivacy.Result.CAUGHT);
        expect(privacy.offended() && !privacy.apologize(false) && privacy.apologize(true));
        privacy.returned();
        privacy.missing(false);
        expect(privacy.inspect(true, false) == DiaryPrivacy.Result.LOST);
        expect(!privacy.offended());
        privacy.returned();
        privacy.missing(false);
        for (int i = 0; i < 1199; i++) expect(privacy.tick(false, false, false) == DiaryPrivacy.Result.NONE);
        expect(privacy.tick(false, false, false) == DiaryPrivacy.Result.TIMEOUT && privacy.offended());
        expect(privacy.tick(false, false, false) == DiaryPrivacy.Result.NONE);
        expect(privacy.apologize(true));
        privacy.returned();
        expect(privacy.tick(true, true, false) == DiaryPrivacy.Result.CAUGHT);
        expect(privacy.inspect(true, true) == DiaryPrivacy.Result.NONE);
        expect(!DiaryPrivacy.saw(true, false, 4) && !DiaryPrivacy.saw(true, true, 65) && DiaryPrivacy.saw(true, true, 64));
        expect(!DiaryPrivacy.dawn(20, 14000, 24000) && !DiaryPrivacy.dawn(100, 14000, 14001));
        expect(DiaryPrivacy.dawn(100, 14000, 24000) && !DiaryPrivacy.dawn(100, 24000, 24000));
        expect(!DiaryPrivacy.dawn(99, 23990, 24000) && !DiaryPrivacy.dawn(100, 4000, 24000));
        var day = new TetoDay();
        expect(!day.advance(50, 14000, 24000, 900));
        expect(day.advance(100, 23800, 24000, 900) && day.shortSleep());
        expect(!day.advance(100, 23800, 24000, 900));
        expect(day.advance(100, 38000, 48000, 15500) && !day.shortSleep());
        expect(Topic.BREAD.available(0, -1) && !Topic.MINE.available(6, -1));
        expect(!Topic.DATE.available(10, 4) && Topic.DATE.available(10, 5));
        privacy.returned();
        privacy.missing(true);
        expect(privacy.attempt() == DiaryPrivacy.Result.CAUGHT && privacy.waiting());
        expect(privacy.attempt() == DiaryPrivacy.Result.NONE);
        var saved = privacy.snapshot();
        privacy = new DiaryPrivacy();
        privacy.restore(saved);
        expect(privacy.waiting() && privacy.offended());
        expect(privacy.inspect(true, true) == DiaryPrivacy.Result.NONE && !privacy.waiting());
        System.out.println("Day: once per owner sleep, short night, lock persistence OK");
        System.out.println("Diary: sight, hiding, permission, timeout, loss, apology, dawn OK");
        System.out.println("Dialogue: owner, replay, refusal, reload, safety, progression OK");
    }
}
