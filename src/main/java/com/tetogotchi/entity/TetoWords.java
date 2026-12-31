package com.tetogotchi.entity;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.tetogotchi.network.WordsPayload;
import com.tetogotchi.network.WordsPayload.Input;
import com.tetogotchi.network.WordsPayload.Question;
import com.tetogotchi.progression.SkillBranch;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.concurrent.ThreadLocalRandom;

/** Per-companion state. A resume button and a visible question each have their own single-use nonce. */
public final class TetoWords {
    private final TetoEntity teto;
    private int step, mistakeAt = -1;
    private int listenerId;
    private long nonce;
    private Question shown = Question.CLOSED;

    TetoWords(TetoEntity teto) { this.teto = teto; }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                CommandManager.literal("tetowords").then(CommandManager.argument("entity", IntegerArgumentType.integer())
                        .then(CommandManager.argument("nonce", LongArgumentType.longArg(1)).executes(ctx -> {
                            var player = ctx.getSource().getPlayerOrThrow();
                            int id = IntegerArgumentType.getInteger(ctx, "entity");
                            long token = LongArgumentType.getLong(ctx, "nonce");
                            if (player.getEntityWorld().getEntityById(id) instanceof TetoEntity pet
                                    && pet.solitude.words.resume(player, token)) return 1;
                            player.sendMessage(Text.translatable("message.tetogotchi.words.expired").formatted(Formatting.GRAY), true);
                            return 0;
                        })))));
    }

    private boolean reachable(ServerPlayerEntity player) {
        return player != null && !player.isDisconnected() && player.isAlive() && !player.isSpectator() && teto.isAlive()
                && player.getEntityWorld() == teto.getEntityWorld() && teto.isOwner(player)
                && player.squaredDistanceTo(teto) <= WordsPayload.RANGE * WordsPayload.RANGE
                && teto.solitude.playingWords(player) && ServerPlayNetworking.canSend(player, WordsPayload.ID);
    }

    void begin(ServerPlayerEntity owner) {
        reset();
        if (reachable(owner)) show(owner);
    }

    void tick(ServerPlayerEntity owner) {
        if (!reachable(owner)) {
            if (nonce != 0) dismiss();
        } else if (nonce == 0 || listenerId != owner.getId()) {
            // Reload, reconnect or return to earshot. Never steal focus from another screen.
            offerResume(owner);
        }
    }

    private Question question() {
        if (step == 0) return Question.HURT;
        if (step == 2) return Question.SPACE;
        if (teto.progression.isMarried()) return Question.WEDDING;
        if (teto.progression.romanceRejected()) return Question.DECLINED;
        return teto.romance.hasProposed() ? Question.PROPOSAL : Question.TRUST;
    }

    private static int answerStart(Question question) {
        return switch (question) {
            case HURT, PROPOSAL, WEDDING -> 0;
            case TRUST, DECLINED, SPACE -> 3;
            case CLOSED -> throw new IllegalStateException("No question");
        };
    }

    private void issue(ServerPlayerEntity owner, Question question) {
        shown = question;
        listenerId = owner.getId();
        nonce = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    }

    private void show(ServerPlayerEntity owner) {
        issue(owner, question());
        int hint = teto.progression.getLevel(SkillBranch.FRIENDSHIP) >= 5 ? answerStart(shown) : -1;
        ServerPlayNetworking.send(owner, new WordsPayload(teto.getId(), nonce, shown, mistakeAt, hint));
    }

    private void offerResume(ServerPlayerEntity owner) {
        issue(owner, Question.CLOSED);
        String command = "/tetowords " + teto.getId() + " " + nonce;
        owner.sendMessage(Text.translatable("message.tetogotchi.words.resume").styled(style -> style
                .withColor(Formatting.AQUA).withUnderline(true).withClickEvent(new ClickEvent.RunCommand(command))), false);
    }

    private boolean valid(ServerPlayerEntity owner, long token) {
        return token != 0 && token == nonce && listenerId == owner.getId() && reachable(owner);
    }

    private boolean resume(ServerPlayerEntity owner, long token) {
        if (shown != Question.CLOSED || !valid(owner, token)) return false;
        show(owner);
        return true;
    }

    public static void input(TetoEntity teto, ServerPlayerEntity owner, Input answer) {
        TetoWords game = teto.solitude.words;
        if (answer.entityId() != teto.getId() || game.shown == Question.CLOSED || game.step != answer.step()
                || !game.valid(owner, answer.nonce())) return;
        if (answer.pause()) game.offerResume(owner);
        else if (answer.complete()) game.submit(owner, answer);
    }

    private void submit(ServerPlayerEntity owner, Input answer) {
        int start = answerStart(shown);
        if (answer.first() == start && answer.middle() == start + 1 && answer.last() == start + 2) {
            if (++step < WordsPayload.ROUNDS) {
                show(owner);
                return;
            }
        } else if (mistakeAt < 0) {
            mistakeAt = step;
            show(owner);
            return;
        }
        boolean success = step == WordsPayload.ROUNDS;
        reset();
        teto.solitude.wordsResult(owner, success);
    }

    private void dismiss() {
        if (shown != Question.CLOSED && teto.getOwner() instanceof ServerPlayerEntity owner && !owner.isDisconnected()
                && owner.getId() == listenerId && ServerPlayNetworking.canSend(owner, WordsPayload.ID)) {
            ServerPlayNetworking.send(owner, new WordsPayload(teto.getId(), nonce, Question.CLOSED, -1, -1));
        }
        nonce = 0;
        shown = Question.CLOSED;
    }

    void reset() {
        dismiss();
        step = 0;
        mistakeAt = -1;
    }

    void write(WriteView view) {
        if (step > 0) view.putInt("TetoWordsStep", step);
        if (mistakeAt >= 0) view.putInt("TetoWordsMistake", mistakeAt);
    }

    void read(ReadView view) {
        reset();
        step = Math.clamp(view.getInt("TetoWordsStep", 0), 0, WordsPayload.ROUNDS - 1);
        mistakeAt = Math.clamp(view.getInt("TetoWordsMistake", -1), -1, step);
    }
}
