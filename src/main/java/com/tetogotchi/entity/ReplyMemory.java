package com.tetogotchi.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;

/** Last explicit answer per question, including each distinct personal question. */
final class ReplyMemory {
    private static final Set<String> CHOICES = Set.of("yes", "no", "later");
    private final Map<String, String> answers = new HashMap<>();

    Conversation.Topic answer(Conversation talk, int id, String choice) {
        if (!talk.pending() || talk.id() != id || !CHOICES.contains(choice)) return null;
        String key = talk.key();
        boolean returned = talk.repeated() && choice.equals("yes");
        Conversation.Topic accepted = talk.answer(true, id, choice);
        answers.put(key, returned ? "kept" : choice);
        return accepted;
    }

    String recall(Conversation talk) {
        return talk.repeated() ? "" : answers.getOrDefault(talk.key(), "");
    }

    void write(WriteView view) {
        answers.forEach((key, value) -> view.putString("TetoReply_" + key, value));
    }

    void read(ReadView view) {
        answers.clear();
        for (var topic : Conversation.Topic.values()) {
            if (topic != Conversation.Topic.HEART) readAnswer(view, topic.key());
        }
        for (int i = 1; i <= Conversation.pool(5); i++) readAnswer(view, "heart_" + i);
    }

    private void readAnswer(ReadView view, String key) {
        String value = view.getString("TetoReply_" + key, "");
        if (CHOICES.contains(value) || value.equals("kept")) answers.put(key, value);
    }
}
