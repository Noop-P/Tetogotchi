package com.tetogotchi.entity;

import java.util.HashSet;

public final class RomanceCheck {
    public static void main(String[] args) { run(); }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("RomanceCheck failed");
    }

    public static void run() {
        require(!Conversation.Topic.HEART.available(9, 5));
        require(!Conversation.Topic.HEART.available(10, 0));
        for (int level = 1; level <= 5; level++) {
            var questions = new HashSet<Integer>();
            int size = 21 * level;
            int index = 0;
            for (int i = 0; i < size; i++) {
                index = Conversation.nextVariant(index, level);
                require(index > 0 && index <= size && questions.add(index));
                var c = new Conversation();
                int id = c.askHeart(index);
                require(c.key().equals("heart_" + index));
                c.answer(true, id, "later");
                c = Conversation.restore(c.snapshot());
                for (int tick = 0; tick < 599; tick++) require(c.tick(true) == null);
                require(c.tick(true) == Conversation.Topic.HEART && c.repeated());
                require(c.key().equals("heart_" + index));
                require(c.answer(true, id, "yes") == null && c.pending());
                require(c.answer(false, c.id(), "yes") == null && c.pending());
                require(c.answer(true, c.id(), i % 2 == 0 ? "yes" : "no") ==
                        (i % 2 == 0 ? Conversation.Topic.HEART : null));
                require(!c.occupied());
            }
        }
        require(!Conversation.restore("HEART:2:300:false:false:106").occupied());
        require(Conversation.restore("GARDEN:2:300:true:false").occupied());
        System.out.println("RomanceCheck: 5 levels, 315 question cycles, owner, Later, stale IDs, legacy saves OK");
    }
}
