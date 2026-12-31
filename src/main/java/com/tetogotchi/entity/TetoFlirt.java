package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.progression.SkillBranch;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.random.Random;

import java.util.EnumMap;
import java.util.Locale;

final class TetoFlirt {
    private enum Topic {
        LOVE(24), FEELINGS(4), CRUSH(4), MISS(4), BEAUTY(5), EYES(3), SMILE(3), HAIR(4), VOICE(4),
        BREAD(4), HAND(3), DANCE(3), TEASE(4), CLOSE(4), FLIRT(6), WIT(6), BOLD(8), WHISPER(5),
        QUIET(4), DECLINE(6), UPSET(4), REJECT(5), WORRIED(6);

        final int count;
        final String prefix;

        Topic(int count) {
            this.count = count;
            this.prefix = "chat.tetogotchi.flirt." + name().toLowerCase(Locale.ROOT);
        }

        String intent() {
            return switch (this) {
                case LOVE -> "love";
                case BEAUTY, EYES, SMILE, HAIR, VOICE -> "compliment";
                case BREAD, TEASE, WIT -> "joke";
                default -> "flirt";
            };
        }
    }

    private static final class Deck {
        private final int[] order;
        private int remaining;

        Deck(Topic topic) {
            order = new int[topic.count];
            remaining = order.length;
            for (int i = 0; i < order.length; i++) order[i] = i + 1;
        }

        int draw(Random random) {
            // The final draw of the previous round is always in slot zero.
            int first = remaining == 0 ? 1 : 0;
            if (remaining == 0) remaining = order.length;
            int pick = first + random.nextInt(remaining - first);
            int value = order[pick];
            order[pick] = order[--remaining];
            order[remaining] = value;
            return value;
        }
    }

    private static final int REPLY_TICKS = 80;
    private final TetoEntity teto;
    private final EnumMap<Topic, Deck> decks = new EnumMap<>(Topic.class);
    private int lastReply = -REPLY_TICKS;

    TetoFlirt(TetoEntity teto) { this.teto = teto; }

    boolean chat(ServerPlayerEntity owner, String normalized) {
        if (normalized == null || normalized.length() > 96) return false;
        Topic topic = switch (normalized) {
            case "я тебя люблю", "я люблю тебя", "люблю тебя", "я очень тебя люблю", "я тебя очень люблю",
                    "я очень люблю тебя", "очень люблю тебя", "очень тебя люблю", "люблю тебя больше всего", "я так тебя люблю",
                    "обожаю тебя", "я тебя обожаю", "я обожаю тебя", "я тоже тебя люблю", "я тебя тоже люблю",
                    "i love you", "love you", "i love u", "love u", "i love you too", "love you too",
                    "i love you so much", "i love you more", "i adore you" -> Topic.LOVE;
            case "ты меня любишь", "любишь меня", "а ты меня любишь", "ты в меня влюблена", "я тебе нравлюсь",
                    "do you love me", "do you love me too", "are you in love with me", "do you like me" -> Topic.FEELINGS;
            case "ты мне нравишься", "ты мне очень нравишься", "я в тебя влюблен", "я в тебя влюблена",
                    "я влюбился в тебя", "я влюбилась в тебя", "ты украла мое сердце", "я от тебя без ума",
                    "i like you", "i really like you", "i have a crush on you", "you stole my heart",
                    "i am in love with you", "im in love with you", "i'm in love with you" -> Topic.CRUSH;
            case "я скучаю по тебе", "скучаю по тебе", "я по тебе скучаю", "я соскучился по тебе",
                    "я соскучилась по тебе", "я по тебе соскучился", "я по тебе соскучилась", "ты скучала по мне",
                    "i miss you", "i missed you", "missed you", "did you miss me" -> Topic.MISS;
            case "ты красивая", "ты такая красивая", "ты очень красивая", "ты самая красивая", "ты прекрасна",
                    "ты красавица", "ты милая", "ты такая милая", "ты очень милая", "ты самая милая", "ты очаровательная",
                    "you are beautiful", "you're beautiful", "youre beautiful", "you look beautiful",
                    "you are pretty", "you're pretty", "youre pretty", "you are so pretty", "you look gorgeous",
                    "you are cute", "you're cute", "youre cute", "you are adorable", "you are so cute" -> Topic.BEAUTY;
            case "у тебя красивые глаза", "какие у тебя красивые глаза", "у тебя такие красивые глаза",
                    "мне нравятся твои глаза", "я тону в твоих глазах", "you have beautiful eyes",
                    "i love your eyes", "your eyes are beautiful", "i could get lost in your eyes" -> Topic.EYES;
            case "у тебя красивая улыбка", "мне нравится твоя улыбка", "люблю твою улыбку", "улыбнись мне",
                    "i love your smile", "you have a lovely smile", "smile for me" -> Topic.SMILE;
            case "у тебя красивые волосы", "мне нравятся твои волосы", "люблю твои кудряшки", "мне нравятся твои спиральки",
                    "у тебя милые хвостики", "у тебя красивые хвостики", "мне нравятся твои хвостики",
                    "можно потрогать твои хвостики", "i love your hair", "your hair is beautiful",
                    "i love your twin drills", "i like your pigtails", "can i touch your hair" -> Topic.HAIR;
            case "у тебя красивый голос", "мне нравится твой голос", "я люблю твой голос", "люблю твой голос",
                    "люблю когда ты поешь", "спой для меня", "your voice is beautiful", "i love your voice",
                    "i love it when you sing", "sing for me" -> Topic.VOICE;
            case "я люблю тебя больше хлеба", "люблю тебя больше хлеба", "ты слаще торта", "ты мой багетик",
                    "кого ты любишь больше меня или хлеб", "я или хлеб", "i love you more than bread",
                    "you are sweeter than cake", "me or bread", "do you love me more than bread" -> Topic.BREAD;
            case "дай мне руку", "дай руку", "возьми меня за руку", "можно взять тебя за руку", "возьмемся за руки",
                    "hold my hand", "take my hand", "can i hold your hand" -> Topic.HAND;
            case "потанцуем", "потанцуешь со мной", "потанцуй со мной", "танцевать со мной", "давай потанцуем",
                    "dance with me", "will you dance with me", "may i have this dance" -> Topic.DANCE;
            case "ты покраснела", "ты краснеешь", "ты смущаешься", "ты со мной флиртуешь", "ты меня дразнишь",
                    "ты меня смущаешь", "are you blushing", "you are blushing", "are you flirting with me",
                    "are you teasing me", "you make me blush" -> Topic.TEASE;
            case "хочу тебя поцеловать", "я хочу тебя поцеловать", "хочу поцеловать тебя", "останемся вдвоем",
                    "побудем вдвоем", "шепни мне на ушко", "подойди поближе", "ты сводишь меня с ума",
                    "i want to kiss you", "can we be alone", "whisper in my ear", "come closer", "you drive me crazy" -> Topic.CLOSE;
            case "пошути про нас", "пошути про любовь", "расскажи романтическую шутку", "романтическая шутка",
                    "tell me a romantic joke", "tell me a joke about love", "give me your best pick up line",
                    "give me your best pickup line" -> Topic.WIT;
            case "флирт", "пофлиртуй", "пофлиртуй со мной", "флиртуй со мной", "пофлиртуем", "давай пофлиртуем",
                    "заигрывай со мной", "скажи что-нибудь дерзкое", "скажи что нибудь дерзкое", "очаруй меня",
                    "flirt", "flirt with me", "charm me", "say something flirty" -> Topic.FLIRT;
            default -> null;
        };
        return topic != null && react(owner, topic);
    }

    void button(ServerPlayerEntity owner) { react(owner, Topic.FLIRT); }

    private boolean react(ServerPlayerEntity owner, Topic request) {
        if (owner == null || !(teto.getEntityWorld() instanceof ServerWorld world) || owner.getEntityWorld() != world
                || !teto.isOwner(owner) || !teto.isAlive() || !owner.isAlive() || owner.isSpectator()
                || !teto.progression.isRomanceUnlocked()) return false;
        int hearts = teto.progression.getLevel(SkillBranch.ROMANCE);
        if (hearts < 1 && !teto.care.worried()) return false;
        // Consume a recognized line even during cooldown so the ordinary chat handler cannot answer it again.
        if (teto.age - lastReply < REPLY_TICKS || !available(owner)) return true;
        lastReply = teto.age;
        Topic topic = response(request, hearts);
        if (topic == Topic.REJECT) rebuff(owner);
        switch (topic) {
            case LOVE, BEAUTY, EYES, SMILE, HAIR, VOICE, CLOSE, WHISPER -> teto.bond.compliment();
            default -> { }
        }
        String key = topic.prefix + decks.computeIfAbsent(topic, Deck::new).draw(teto.getRandom());
        owner.sendMessage(Text.translatable("chat.tetogotchi.format", Text.translatable(key))
                .formatted(Formatting.LIGHT_PURPLE), false);
        teto.diary.exchange(request.intent(), key);
        teto.chatCooldown = Math.max(teto.chatCooldown, 240);
        if (!teto.isBusyWithAction()) {
            TetoAction gesture = switch (topic) {
                case REJECT -> TetoAction.ANGRY;
                case WORRIED -> TetoAction.WORRIED;
                case DECLINE, UPSET, QUIET -> TetoAction.CONCERN;
                case MISS, DANCE, FLIRT -> TetoAction.WAVE;
                default -> TetoAction.NOD;
            };
            teto.setVisualAction(gesture, 24);
        }
        return true;
    }

    private boolean available(ServerPlayerEntity owner) {
        return !owner.isSleeping() && !owner.hasVehicle() && !teto.isSleeping() && !teto.isResting()
                && !teto.isHeadingToBed() && !teto.hasPassengers() && !teto.hasVehicle() && !teto.isBoosting()
                && !teto.isFrightened() && !teto.isEscapingFluid() && !TetoFluidEscapeGoal.needsRescue(teto)
                && teto.getTarget() == null && teto.nearbyHostiles() == 0 && !teto.isCalled() && !teto.buildingPen()
                && !teto.life.dating() && !teto.weddingPending && teto.kissAskTicks == 0 && !teto.dialogue.occupied()
                && !teto.visualAction().isWork() && (!teto.isBusyWithAction() || teto.visualAction() == TetoAction.ANGRY
                    || teto.visualAction() == TetoAction.WORRIED)
                && teto.squaredDistanceTo(owner) <= 64 && teto.canSee(owner);
    }

    private Topic response(Topic request, int hearts) {
        int friends = teto.progression.getLevel(SkillBranch.FRIENDSHIP);
        if (request == Topic.LOVE && friends <= 1 && teto.anger >= TetoEntity.STRONG_ANGER) return Topic.REJECT;
        if (teto.canApologize()) return Topic.UPSET;
        if (friends < SkillBranch.MAX_LEVEL) return Topic.DECLINE;
        if (teto.care.worried()) return Topic.WORRIED;
        if (request == Topic.LOVE) return Topic.LOVE;
        if (teto.isTired() || teto.isSleepy() || teto.sadness >= 55) return Topic.QUIET;
        if (hearts >= SkillBranch.MAX_LEVEL - 1) {
            if (request == Topic.FLIRT) return Topic.BOLD;
            if (request == Topic.CLOSE || request == Topic.TEASE) return Topic.WHISPER;
        }
        return request == Topic.FLIRT && hearts >= 5 ? Topic.WIT : request;
    }

    private void rebuff(ServerPlayerEntity owner) {
        if (teto.offendedTicks > 0 || teto.breadWhileOffended || owner.isInCreativeMode() || owner.getHealth() < 2
                || teto.squaredDistanceTo(owner) > 4 || teto.getOwner() != owner) return;
        // Use the same one-response dispute as an owner hit, including its retreat and apology state.
        teto.tickOffendedAvoidance();
    }
}
