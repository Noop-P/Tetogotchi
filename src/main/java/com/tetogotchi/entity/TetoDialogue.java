package com.tetogotchi.entity;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.tetogotchi.progression.SkillBranch;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import static com.tetogotchi.entity.Conversation.Topic;

final class TetoDialogue {
    private final TetoEntity teto;
    private Conversation talk = new Conversation();
    private final ReplyMemory replies = new ReplyMemory();
    private int cooldown = 2400, silence, lastLine, lastQuestion;
    private boolean sleepSuggested, offeredBread;
    private Topic previous;
    private boolean likesJokes;

    TetoDialogue(TetoEntity teto) { this.teto = teto; }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                CommandManager.literal("tetoreply").then(CommandManager.argument("id", IntegerArgumentType.integer(1))
                    .then(CommandManager.argument("choice", StringArgumentType.word())
                        .executes(ctx -> reply(ctx, null))
                        .then(CommandManager.argument("entity", IntegerArgumentType.integer())
                            .executes(ctx -> reply(ctx, IntegerArgumentType.getInteger(ctx, "entity"))))))));
    }

    private static int reply(com.mojang.brigadier.context.CommandContext<net.minecraft.server.command.ServerCommandSource> ctx,
                             Integer entityId) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        if (player.isSpectator() || !player.isAlive()) return 0;
        // Legacy buttons and diary inspection have no entity argument.
        var target = entityId == null ? TetoCompanionManager.loaded(player) : player.getEntityWorld().getEntityById(entityId);
        if (target instanceof TetoEntity companion && companion.isOwner(player) && companion.isAlive()) {
            var choice = StringArgumentType.getString(ctx, "choice");
            if (!choice.equals("inspect") && !choice.equals("meal_cancel") && player.squaredDistanceTo(companion) > (choice.equals("stay_stop") ? 48 * 48 : 100)) {
                tell(player, "reply_distance");
                return 0;
            }
            if (companion.dialogue.respond(player, IntegerArgumentType.getInteger(ctx, "id"), choice)) return 1;
            // A second click on the apology must not replace the player's thought with a stale-button notice.
            if (companion.bond.awaitingKiss() && choice.startsWith("stay_")) return 0;
        }
        player.sendMessage(Text.translatable("message.tetogotchi.reply_expired").formatted(Formatting.GRAY), true);
        return 0;
    }

    static MutableText line(String key) {
        return Text.translatable("chat.tetogotchi.format", Text.translatable("talk.tetogotchi." + key))
                .formatted(Formatting.LIGHT_PURPLE);
    }
    static void tell(ServerPlayerEntity player, String key) { player.sendMessage(line(key), false); }
    static MutableText button(int id, String choice, int entityId) {
        return Text.literal(" ").append(Text.literal(" ").append(Text.translatable("talk.tetogotchi." + choice)).append(" ")
                .styled(style -> style.withColor(Formatting.AQUA).withUnderline(true)
                    .withClickEvent(new ClickEvent.RunCommand("/tetoreply " + id + " " + choice + " " + entityId))));
    }

    private boolean kissInvitation() {
        return talk.pending() && (talk.topic() == Topic.KISS || talk.topic() == Topic.LONG_KISS);
    }

    boolean kissFirst(ServerPlayerEntity player) {
        if (!teto.isOwner(player)) return false;
        if (teto.romance.response.active()) return true;
        if (teto.fireworks.active()) {
            teto.fireworks.kissFirst(player);
            return true;
        }
        if (kissInvitation()) {
            var reply = talk.topic() == Topic.LONG_KISS ? TetoAction.LONG_KISS : TetoAction.KISS;
            if (!talk.available(friends(), hearts()) || !quiet(player) || !teto.romance.response.canStart(player,reply)) {
                tell(player, teto.squaredDistanceTo(player)>2.25 ? "kiss_near" : "unsafe");
                return true;
            }
            if (replies.answer(talk,talk.id(),"yes") == null) return false;
            cooldown = 7200 + teto.getRandom().nextInt(4801);
            return teto.romance.response.start(player,reply);
        }
        if (!occupied() && "kiss".equals(teto.wish) && teto.kissCooldown == 0) {
            if (!teto.romance.response.start(player, TetoAction.KISS)) tell(player, "kiss_near");
            return true;
        }
        return false;
    }

    boolean answerChat(ServerPlayerEntity player, String text) {
        String answer = switch (text.replaceFirst("[.!?]+$", "").strip()) {
            case "я тебя поцелую", "целую тебя", "поцеловать тето", "i'll kiss you", "i kiss you", "kiss teto" -> "kiss_first";
            case "да", "давай", "ага", "yes", "ок", "ok" -> "yes";
            case "нет", "не хочу", "no" -> "no";
            case "потом", "позже", "later" -> "later";
            default -> "";
        };
        if (answer.isEmpty()) return false;
        if (answer.equals("kiss_first")) return kissFirst(player);
        if (teto.fireworks.active() && !answer.equals("later") && teto.fireworks.answerKiss(player,answer.equals("yes") ? "burn_yes" : "burn_no")) return true;
        if (teto.coat.waiting()) return teto.coat.answer(player, answer);
        if (teto.surprise.waiting()) return teto.surprise.shortAnswer(player,answer);
        if (teto.newYear.waiting()) return teto.newYear.shortAnswer(player, answer);
        if (teto.journey.pending()) return teto.journey.answer(player, answer);
        return talk.pending() && respond(player, talk.id(), answer);
    }

    boolean otherQuestion() { return talk.occupied() || teto.diary.waiting() || teto.kitchen.waiting() || teto.journey.pending() || teto.surprise.waiting() || teto.coat.waiting(); }
    boolean occupied() { return otherQuestion() || teto.newYear.waiting(); }
    boolean busy() { return occupied() || silence > 0 || teto.support.busy() || teto.routine.busy() || teto.outing.busy() || teto.aid.busy(); }
    private int friends() { return teto.progression.getLevel(SkillBranch.FRIENDSHIP); }
    private int hearts() { return teto.progression.isRomanceUnlocked() ? teto.progression.getLevel(SkillBranch.ROMANCE) : -1; }
    private boolean quiet(ServerPlayerEntity player) {
        return !teto.life.dating() && player.getEntityWorld() == teto.getEntityWorld() && !player.isSleeping() && !teto.isSleeping()
                && !teto.isOffended() && !teto.isResting() && !teto.isFrightened() && !teto.isEscapingFluid()
                && !teto.isBoosting() && !teto.hasPassengers() && !teto.isBusyWithAction() && !teto.visualAction().isWork()
                && !teto.isCalled() && !teto.isOnFire() && !teto.buildingPen() && !teto.weddingPending
                && teto.nearbyHostiles() == 0 && teto.getTarget() == null && player.squaredDistanceTo(teto) <= 64
                && !player.isSpectator() && player.isAlive() && teto.canSee(player);
    }
    private boolean allowed(Topic t) { return t.available(friends(), hearts()); }
    boolean personal() { return allowed(Topic.MEMORY); }
    boolean canKiss() {
        return teto.progression.isRomanceUnlocked() && (teto.progression.hasDeepBond() || allowed(Topic.KISS));
    }
    void pause() { silence = Math.max(silence, 1200); }
    void endRomance() {
        if (talk.occupied() && !talk.available(friends(), hearts())) talk = new Conversation();
        pause();
    }
    void newDay() {
        cooldown = Math.max(cooldown, 2400);
        previous = null;
        sleepSuggested = false;
        pause();
    }

    boolean personalChat(ServerPlayerEntity owner, String input) {
        if (!allowed(Topic.HEART) || occupied()) return false;
        String text = input.strip().replaceFirst("[.!?…]+$", "");
        boolean question;
        switch (text) {
            case "поговорим", "давай поговорим", "let's talk", "can we talk" -> question = true;
            case "люблю тебя", "я тебя люблю", "скажи что-нибудь нежное", "i love you", "say something sweet" -> question = false;
            default -> { return false; }
        }
        if (!quiet(owner)) return false;
        if (question) invite(owner, Topic.HEART);
        else tenderLine(owner);
        return true;
    }

    boolean tenderLine(ServerPlayerEntity owner) {
        if (!allowed(Topic.HEART)) return false;
        lastLine = Conversation.nextVariant(lastLine, hearts());
        tell(owner, "romance_" + lastLine);
        teto.diary.exchange("tender", "talk.tetogotchi.romance_" + lastLine);
        pause();
        return true;
    }
    private ItemStack bread() { return teto.tetoInventory().findBackpack(s -> s.isOf(Items.BREAD)); }

    private Topic choose(ServerPlayerEntity owner) {
        if (!offeredBread && owner.getHealth() <= owner.getMaxHealth() * 0.45F && !bread().isEmpty()) return Topic.BREAD;
        if (teto.togetherTicks >= TetoEntity.DAY_TICKS && !sleepSuggested) return Topic.SLEEP;
        if (canKiss() && teto.longKiss.ready() && teto.kissCooldown == 0 && teto.kissAskTicks == 0
                && teto.squaredDistanceTo(owner) <= 9 && teto.getRandom().nextInt(5) == 0) return Topic.LONG_KISS;
        if (allowed(Topic.HEART) && previous != Topic.HEART && teto.getRandom().nextInt(3) == 0) return Topic.HEART;
        if (teto.life.relaxing()) return allowed(Topic.HUG) && teto.hugCooldown == 0 && teto.squaredDistanceTo(owner) <= 36 ? Topic.HUG : null;
        long time = Math.floorMod(owner.getEntityWorld().getTimeOfDay(), 24000);
        if (time >= 11000 && time <= 12800 && allowed(Topic.SUNSET)) {
            return allowed(Topic.DATE) && teto.kissCooldown == 0 && teto.kissAskTicks == 0 ? Topic.DATE : Topic.SUNSET;
        }
        if (allowed(Topic.MINE) && teto.life.wantsMine() && previous != Topic.MINE) return Topic.MINE;
        if (allowed(Topic.GARDEN) && teto.life.wantsGarden() && previous != Topic.GARDEN) return Topic.GARDEN;
        if (allowed(Topic.GIFT) && teto.life.wantsGift() && previous != Topic.GIFT) return Topic.GIFT;
        int pick = teto.getRandom().nextInt(6);
        if (allowed(Topic.KISS) && pick == 0 && teto.kissCooldown == 0 && teto.kissAskTicks == 0) return Topic.KISS;
        if (allowed(Topic.HUG) && pick == 1 && teto.hugCooldown == 0 && teto.squaredDistanceTo(owner) < 25) return Topic.HUG;
        if (allowed(Topic.MEMORY) && pick <= 3 && teto.attention.hasMemory()) return Topic.MEMORY;
        if (allowed(Topic.JOKE) && (likesJokes || pick >= 4)) return Topic.JOKE;
        return null;
    }

    void tick(ServerPlayerEntity owner) {
        if (silence > 0) silence--;
        if (cooldown > 0) cooldown--;
        if (teto.diary.waiting() || teto.kitchen.waiting() || teto.outfit.busy() || teto.pastimes.busy() || teto.journey.pending() || teto.newYear.waiting()) return;
        if (talk.occupied()) {
            if (!talk.available(friends(), hearts())) {
                talk = new Conversation();
                cooldown = 12000;
                return;
            }
            Topic reminder = talk.tick(teto.age % 20 == 0 && quiet(owner));
            if (reminder != null) prompt(owner, true);
            else if (!talk.occupied()) { cooldown = 12000; pause(); }
            return;
        }
        if (teto.age % 40 != 0 || silence > 0 || !quiet(owner)) return;
        if (owner.getHealth() > owner.getMaxHealth() * 0.6F) offeredBread = false;
        boolean urgent = !offeredBread && owner.getHealth() <= owner.getMaxHealth() * 0.35F && !bread().isEmpty();
        if (!urgent && cooldown > 0) return;
        Topic topic = choose(owner);
        if (topic == null || topic == previous) { cooldown = 600; previous = null; return; }
        invite(owner, topic);
    }

    private void invite(ServerPlayerEntity owner, Topic topic) {
        if (topic == Topic.HEART) {
            lastQuestion = Conversation.nextVariant(lastQuestion, hearts());
            talk.askHeart(lastQuestion);
        } else talk.ask(topic);
        if (topic == Topic.SLEEP) sleepSuggested = true;
        if (topic == Topic.BREAD) offeredBread = true;
        previous = topic;
        prompt(owner, false);
    }

    void resume(ServerPlayerEntity owner) {
        if (teto.diary.waiting()) teto.diary.prompt(owner);
        else if (talk.pending() && talk.available(friends(), hearts())) prompt(owner, talk.repeated());
    }
    private void prompt(ServerPlayerEntity owner, boolean repeat) {
        int id = talk.id();
        String invitation = talk.topic() == Topic.DATE ? teto.life.dateKey(owner) : talk.key();
        if (!repeat && talk.topic() == Topic.LONG_KISS) teto.diary.exchange("long_kiss", "talk.tetogotchi.long_kiss");
        if (!repeat && (talk.topic() == Topic.DATE || talk.topic() == Topic.HEART)) {
            teto.diary.exchange(talk.topic() == Topic.DATE ? "date" : "heart", "talk.tetogotchi." + invitation);
        }
        var message = line(invitation).append(button(id, "yes", teto.getId())).append(button(id, "no", teto.getId()));
        if (!repeat) message.append(button(id, "later", teto.getId()));
        String past = replies.recall(talk);
        if (!past.isEmpty()) message.append(Text.literal(" ")).append(Text.translatable("talk.tetogotchi.recall_" + past).formatted(Formatting.GRAY));
        owner.sendMessage(message, false);
        teto.chatCooldown = Math.max(700, teto.chatCooldown);
        teto.getLookControl().lookAt(owner, 28, 18);
        if (!teto.isBusyWithAction() && !teto.visualAction().isWork()) teto.setVisualAction(TetoAction.INSPECT, 28);
    }
    private boolean respond(ServerPlayerEntity owner, int id, String answer) {
        if (!teto.isOwner(owner) || !teto.isAlive()) return false;
        if (teto.isLeaving()) return teto.bond.reply(owner, id, answer);
        if (teto.solitude.active()) {
            if (answer.startsWith("room_")) return teto.solitude.reply(owner, id, answer);
            teto.solitude.askForSpace(owner);
            return true;
        }
        if (answer.startsWith("burn_")) return teto.fireworks.aid.reply(owner, id, answer);
        if (answer.startsWith("coat_")) return teto.coat.reply(owner, id, answer);
        if (answer.startsWith("eq_")) return teto.support.reply(owner, id, answer);
        if (answer.startsWith("surprise_")) return teto.surprise.reply(owner,id,answer);
        if (answer.startsWith("home_")) return teto.routine.reply(owner, id, answer);
        if (answer.startsWith("year_")) return teto.newYear.reply(owner, id, answer);
        if (answer.startsWith("outing_")) return teto.outing.reply(owner, id, answer);
        if (answer.startsWith("aid_")) return teto.aid.reply(owner, id, answer);
        if (answer.equals("inspect")) return teto.diary.inspect(owner, id);
        if (answer.equals("marry") || answer.startsWith("proposal_")) return teto.romance.reply(owner, id, answer);
        if (answer.startsWith("meal_")) return teto.kitchen.choose(owner, id, answer);
        if (answer.startsWith("outfit_")) return teto.outfit.reply(owner, id, answer);
        if (answer.equals("comfort") || answer.equals("criticize")) return teto.kitchen.reply(owner, id, answer, true);
        if (answer.startsWith("duet_")) return teto.pastimes.reply(owner, id, answer);
        if (answer.startsWith("pair_dance_")) return teto.pastimes.danceReply(owner, id, answer);
        if (answer.startsWith("trip_")) return teto.journey.respond(owner, id, answer);
        if ((talk.repeated() && answer.equals("later")) || teto.diary.waiting() || !talk.pending() || talk.id() != id || !java.util.Set.of("yes", "no", "later").contains(answer)) return false;
        if (answer.equals("yes") && (!quiet(owner) || !talk.available(friends(), hearts())
                || (talk.topic() == Topic.HUG && !teto.canHug(owner)))) {
            tell(owner, "unsafe");
            return true;
        }
        String heart = talk.topic() == Topic.HEART && talk.available(friends(), hearts()) ? talk.key() : null;
        Topic topic = replies.answer(talk, id, answer);
        pause();
        if (topic == null) {
            if (previous == Topic.JOKE && answer.equals("no")) likesJokes = false;
            String line = talk.occupied() ? "deferred" : heart != null && answer.equals("no") ? heart + "_no" : "declined";
            tell(owner, line);
            teto.diary.exchange(answer, "talk.tetogotchi." + line);
            cooldown = 12000;
            return true;
        }
        cooldown = 7200 + teto.getRandom().nextInt(4801);
        switch (topic) {
            case HEART -> {
                tell(owner, heart + "_yes");
                teto.diary.exchange("yes", "talk.tetogotchi." + heart + "_yes");
            }
            case BREAD -> {
                ItemStack stack = bread();
                if (stack.isEmpty() || !owner.giveItemStack(stack.copyWithCount(1))) { tell(owner, "no_room"); return true; }
                stack.decrement(1);
                teto.tetoInventory().markDirty();
                teto.setVisualAction(TetoAction.NOD, 24);
                tell(owner, "eat");
                teto.diary.exchange("yes_food", "talk.tetogotchi.eat");
                teto.diary.note("care");
            }
            case SLEEP -> {
                tell(owner, "sleep_plan");
                teto.diary.exchange("yes_sleep", "talk.tetogotchi.sleep_plan");
                teto.setVisualAction(TetoAction.STRETCH, 46);
                teto.diary.note("long_day");
            }
            case GIFT -> teto.life.acceptGift(owner);
            case GARDEN, MINE -> teto.life.outing(owner, topic == Topic.MINE);
            case HUG -> { if (teto.hugCooldown == 0) teto.requestHug(owner); else tell(owner, "unsafe"); }
            case KISS -> { if (teto.kissCooldown == 0) teto.romance.requestKiss(owner); else tell(owner, "unsafe"); }
            case LONG_KISS -> teto.longKiss.request(owner);
            case SUNSET, DATE -> teto.life.sitTogether(owner, topic == Topic.DATE);
            case JOKE -> {
                likesJokes = true;
                teto.life.joke(owner);
                teto.diary.note("laugh");
            }
            case MEMORY -> teto.attention.recall(owner);
        }
        return true;
    }
    void write(WriteView view) {
        replies.write(view);
        view.putString("Conversation", talk.snapshot());
        view.putInt("TalkCooldown", cooldown);
        view.putInt("TalkSilence", silence);
        view.putBoolean("SleepSuggested", sleepSuggested);
        view.putBoolean("OfferedBread", offeredBread);
        view.putInt("RomanceLine", lastLine);
        view.putInt("HeartQuestion", lastQuestion);
        view.putBoolean("LikesJokes", likesJokes);
    }
    void read(ReadView view) {
        replies.read(view);
        talk = Conversation.restore(view.getString("Conversation", ""));
        previous = talk.topic();
        cooldown = Math.clamp(view.getInt("TalkCooldown", 2400), 0, 12000);
        silence = Math.clamp(view.getInt("TalkSilence", 0), 0, 1200);
        sleepSuggested = view.getBoolean("SleepSuggested", previous == Topic.SLEEP);
        offeredBread = view.getBoolean("OfferedBread", previous == Topic.BREAD);
        lastLine = view.getInt("RomanceLine", 0);
        lastQuestion = view.getInt("HeartQuestion", 0);
        likesJokes = view.getBoolean("LikesJokes", false);
    }
}
