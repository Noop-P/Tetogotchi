package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.Locale;

/** The client gets the question and, optionally, one hint. Only the server evaluates an answer. */
public record WordsPayload(int entityId, long nonce, Question question, int mistakeAt, int hint) implements CustomPayload {
    public static final int ROUNDS = 3, FRAGMENTS = 6;
    public static final int RANGE = 16;

    public enum Question {
        HURT(0), TRUST(1), PROPOSAL(1), DECLINED(1), WEDDING(1), SPACE(2), CLOSED(-1);

        public final int step;
        Question(int step) { this.step = step; }
        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    public static final Id<WordsPayload> ID = new Id<>(Tetogotchi.id("words"));
    static final PacketCodec<RegistryByteBuf, WordsPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, WordsPayload::entityId, PacketCodecs.LONG, WordsPayload::nonce,
            PacketCodecs.indexed(i -> Question.values()[i], Question::ordinal), WordsPayload::question,
            PacketCodecs.VAR_INT, WordsPayload::mistakeAt, PacketCodecs.VAR_INT, WordsPayload::hint, WordsPayload::new);

    @Override public Id<WordsPayload> getId() { return ID; }

    /** Each question has two grammatical sentences. Both get gold links, even the hurtful one. */
    public static boolean joins(int left, int right) {
        return left >= 0 && right < FRAGMENTS && left / 3 == right / 3 && right == left + 1;
    }

    public record Input(int entityId, long nonce, int step, int first, int middle, int last) implements CustomPayload {
        public static final Id<Input> ID = new Id<>(Tetogotchi.id("words_input"));
        static final PacketCodec<RegistryByteBuf, Input> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Input::entityId, PacketCodecs.LONG, Input::nonce, PacketCodecs.VAR_INT, Input::step,
                PacketCodecs.VAR_INT, Input::first, PacketCodecs.VAR_INT, Input::middle, PacketCodecs.VAR_INT, Input::last,
                Input::new);

        @Override public Id<Input> getId() { return ID; }

        public boolean pause() { return first == -1 && middle == -1 && last == -1; }

        public boolean complete() {
            return first >= 0 && first < FRAGMENTS && middle >= 0 && middle < FRAGMENTS && last >= 0 && last < FRAGMENTS
                    && first != middle && middle != last && first != last;
        }
    }
}
