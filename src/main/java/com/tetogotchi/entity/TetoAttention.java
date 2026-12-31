package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.Uuids;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Owner dialogue, attention spans and recent experiences. Raw chat never enters memory. */
final class TetoAttention {
    private static final Pattern NAME = Pattern.compile("^(тето|teto)(?:[\\s,!?…:.]+|$)");
    private static final int MEMORY_TICKS = TetoEntity.MEMORY_DURATION_TICKS;
    private static final Pattern REMEMBER = words("помнишь|вспомни|запомнила|не забыла|remember|recall");
    private static final Pattern HOME = words("дом|дома|доме|домик|home|house");
    private static final Pattern WEDDING = words("свадьб\\p{L}*|поженились|женаты|замужем|брак|браке|wedding|married|marriage");
    private static final Pattern GIFT = words("подар(?:ок|к\\p{L}*|ил[аи]?)|дарил[аи]?|дал[аи]?|давал[аи]?|угостил[аи]?|угощал[аи]?|(?:на)?кормил[аи]?|ела|gift|present|gave|give|fed|feed|eat|ate");
    private static final Pattern FILLER = words("а|ты|что|чем|как|какой|я|мой|тебе|тебя|недавно|последний|раз|в|еще|сегодня|только|нибудь|это|был"
            + "|what|did|do|can|you|i|my|the|a|me|last|recently|just|was|anything|else|today");
    private static final Pattern GENERAL = Pattern.compile("что (?:недавно )?(?:было|случилось|произошло)(?: недавно)?|what happened(?: recently)?");

    private static Pattern words(String terms) {
        return Pattern.compile("\\b(?:" + terms + ")\\b", Pattern.UNICODE_CHARACTER_CLASS);
    }

    /** One slot per known event or food. Only these stable keys cross the save boundary. */
    private enum Event {
        SKETCH("рисунок|зарисовка|sketch"),
        COAT_RETURNED("вернул\\p{L}* пуховик|returned the puffer"),
        COAT_GIVEN("пуховик\\p{L}*|куртк\\p{L}*|puffer|coat"),
        BURN_CARE("бинт|перевязк\\p{L}*|bandage|dressing"),
        BURN("ожог|обожгл\\p{L}*|варежк\\p{L}*|burn|burned|burnt|mitten"),
        FIREWORKS("салют|фейерверк|fireworks"),
        SHARED_COCOA("горячий шоколад|какао|hot chocolate|hot cocoa"),
        SNOW_PLAY("снежки|снежками|snowballs|snowball fight"),
        RINK_BUILT("строили каток|построили каток|built a rink"),
        RINK_SOLO("сама каталась|skated solo"),
        RINK_PAIR("катались вместе|skated together"),
        LANTERN_WELCOME("с фонар[её]м|with the lantern"),
        PACKED_LUNCH("перекус в дорогу|packed lunch"),
        YEAR_TREE("[её]лк\\p{L}*|new year(?: s)? tree"),
        YEAR_GIFT("новогодн\\p{L}* подар(?:ок|к\\p{L}*)|new year(?: s)? (?:gift|present)"),
        YEAR_DINNER("новогодн\\p{L}* ужин\\p{L}*|new year(?: s)? dinner"),
        YEAR_DANCE("новогодн\\p{L}* тан(?:ец|ц\\p{L}*)|new year(?: s)? dance"),
        YEAR_DONE("сбылось из планов|выполнили план|finished our plan"),
        YEAR_PLAN("план\\p{L}* на год|январск\\p{L}* план\\p{L}*|new year(?: s)? plans?"),
        NEW_YEAR("новый год|нового года|новым годом|new year"),
        NIGHTMARE("кошмар|ночной сон|nightmare"),
        DREAM_HUG("ночное объятие|night hug"),
        CHILL("простуда|простудилась|замёрзла|caught a cold"),
        NURSED("лечение|лечил|nursed"),
        BIRTHDAY("день рождения|именин\\p{L}*|birthday"),
        BREAKDOWN("срыв\\p{L}*|истерик\\p{L}*|кричал[аи]?|breakdown|shout(?:ed)?"),
        ROOM_INTRUSION("вторжени\\p{L}*|ворвал\\p{L}*|заш[её]л в комнату|intrusion|barged in"),
        MAKE_UP("помирились после ссоры|извинени\\p{L}*|чистосердечн\\p{L}*|apolog(?:y|ies|ized)"),
        TEARS("плакал[аи]?|расплакал\\p{L}*|сл[её]з\\p{L}*|crying|cried|tears"),
        MEAL_PROMISE("обещал[аи]? готовить|обещал[аи]? помочь на кухне|promised to cook"),
        REUNION("примирени\\p{L}*|помирил\\p{L}*|как я тебя остановил\\p{L}*|reunion|made up"),
        HEARTBREAK("отказ от брака|отказал[аи]? в браке|отказ от свадьбы|proposal rejection|turned you down"),
        BASHFUL("стеснял\\p{L}*|смущ\\p{L}*|смути\\p{L}*|shy|blush\\p{L}*"),
        NEGLECT("забывал\\p{L}*|одиночеств\\p{L}*|lonely|neglect\\p{L}*"),
        TRIP("поход\\p{L}*|путешеств\\p{L}*|поездк\\p{L}*|trip|journey"),
        SPOILED("подгор\\p{L}*|промах\\p{L}*|сгорел\\p{L}*|burnt|missed the timing"),
        CURED("вылечил\\p{L}*|выздоровел\\p{L}*|лечение|cure[ds]?|recovered"),
        SWEETS("отрав\\p{L}*|поплохело|poison\\p{L}*|sick"),
        DIABETES("диабет\\p{L}*|diabetes"),
        DISLIKE("нелюбим\\p{L}*|гадость|disliked|refused"),
        FLOWER("цвет(?:ок|оч\\p{L}*|ы|к\\p{L}*|ами|ов)|flowers?"),
        WEDDING("свадьб\\p{L}*|wedding"),
        BETRAYED("ударил[аи]?|обидел[аи]?|hit you|betray\\p{L}*"),
        HURT("ранени\\p{L}*|ранил\\p{L}*|урон|hurt|injur\\p{L}*"),
        PROMISE("обеща\\p{L}*|promise[ds]?"),
        MINING("шахт\\p{L}*|руд[ауеыой]|добыч\\p{L}*|mine|mining|ore"),
        GARDEN("грядк\\p{L}*|огород\\p{L}*|урожай|garden|crops?|harvest"),
        PEN("загон\\p{L}*|pen"),
        ANIMALS("животн\\p{L}*|размнож\\p{L}*|animals?|breeding"),
        FAVORITE(Items.BAKED_POTATO, "картош\\p{L}*|картофел\\p{L}*|potato(?:es)?"),
        COOKIE(Items.COOKIE, "печен[ьик]\\p{L}*|cookies?"),
        CAKE(Items.CAKE, "торт\\p{L}*|cakes?"),
        CARROT(Items.CARROT, "морков\\p{L}*|carrots?"),
        BREAD(Items.BREAD, "хлеб\\p{L}*|bread"),
        PUMPKIN_PIE(Items.PUMPKIN_PIE, "пирог\\p{L}*|pie"),
        HONEY_BOTTLE(Items.HONEY_BOTTLE, "мед[ау]?|honey"),
        GLOW_BERRIES(Items.GLOW_BERRIES, "светящ\\p{L}* ягоды|glow berries"),
        SWEET_BERRIES(Items.SWEET_BERRIES, "сладк\\p{L}* ягод\\p{L}*|sweet berries"),
        ENCHANTED_GOLDEN_APPLE(Items.ENCHANTED_GOLDEN_APPLE, "зачарованн\\p{L}* (?:золот\\p{L}* )?яблок\\p{L}*|enchanted golden apple"),
        GOLDEN_APPLE(Items.GOLDEN_APPLE, "золот\\p{L}* яблок\\p{L}*|golden apple"),
        APPLE(Items.APPLE, "яблок\\p{L}*|apples?"),
        DISH("блюд\\p{L}*|рагу|суп\\p{L}*|стейк\\p{L}*|dish|stew|soup|steak"),
        HUG("обним\\p{L}*|обня\\p{L}*|объят\\p{L}*|hugs?|hugged"),
        KISS("поцелу\\p{L}*|целовал\\p{L}*|kiss|kisses|kissed"),
        DATE("свидани\\p{L}*|закат\\p{L}*|date|sunset"),
        COOKING("готовил\\p{L}*|готовк\\p{L}*|кухн\\p{L}*|cooking|kitchen"),
        MUSIC("музык\\p{L}*|пластинк\\p{L}*|проигрывател\\p{L}*|music|records?"),
        GAME("игр[ауые]|играл\\p{L}*|баттл\\p{L}*|games?|battle");

        final String key = name().toLowerCase(Locale.ROOT);
        final Pattern topic;
        final Item item;

        Event(String terms) { this(null, terms); }
        Event(Item item, String terms) {
            this.item = item;
            this.topic = words(terms);
        }

        Text answer(Item dish) {
            if (this == DISH) return Text.translatable("chat.tetogotchi.memory_gift", dish.getName());
            if (item != null && this != FAVORITE) return Text.translatable("chat.tetogotchi.memory_gift", item.getName());
            if (this == CURED) return Text.translatable("chat.tetogotchi.memory_recovered");
            return Text.translatable("chat.tetogotchi.memory_" + key);
        }
    }

    private static final Event[] EVENTS = Event.values();
    private final LinkedHashMap<Event, Long> memories = new LinkedHashMap<>();
    private Item lastDish = Items.AIR;
    private final TetoEntity teto;
    private int nextGesture, lookUntil, replyAfter, nextConcern, recallIndex;
    private boolean hurt, crouching;
    private Item inspected;
    private int nextGlance, celebrateUntil;
    // A parent is unavailable to the next chore while its pair is courting.
    private record Pair(UUID partner, int expires) {}
    private final LinkedHashMap<UUID, Pair> fedAnimals = new LinkedHashMap<>();

    TetoAttention(TetoEntity teto) { this.teto = teto; }

    static void registerChat() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (sender.isSpectator() || !sender.isAlive() || message.isFullyFiltered()) return;
            String line = message.getSignedContent().strip().toLowerCase(Locale.ROOT);
            var name = NAME.matcher(line);
            boolean addressed = name.find();
            String reply = addressed ? line.substring(name.end()) : line;
            if (reply.length() > 256) return;
            boolean stop=reply.strip().matches("стоп|отмена|хватит|stop|stop game|закончи игру");
            int range = addressed ? 48 : stop ? 32 : 12;
            for (TetoEntity companion : sender.getEntityWorld().getEntitiesByClass(TetoEntity.class,
                    sender.getBoundingBox().expand(range), e -> e.isAlive() && e.isOwner(sender)
                            && e.squaredDistanceTo(sender) <= (e.isLeaving() || stop && WinterGames.building(e).isPresent() ? range * range : 144))) {
                var server = sender.getEntityWorld().getServer();
                if (!addressed && server != null && (server.isDedicated() || server.getCurrentPlayerCount() > 1)
                        && (!sender.canSee(companion) || sender.getRotationVector().dotProduct(
                            companion.getEyePos().subtract(sender.getEyePos()).normalize()) < .94)) break;
                if (companion.isLeaving()) {
                    if (addressed || companion.bond.paused() || server!=null && server.isSingleplayer() && !server.isRemote()) companion.bond.chat(sender, reply);
                    break;
                }
                if (companion.solitude.active()) {
                    if (!companion.solitude.chat(sender, reply) && !companion.personality.coldRequest(sender, reply) && addressed)
                        companion.solitude.askForSpace(sender);
                    break;
                }
                if (companion.solitude.celebrating()) break;
                if (!companion.dialogue.answerChat(sender, reply) && !companion.support.chat(sender, reply, addressed)
                        && !companion.attention.command(sender, reply)
                        && addressed && !companion.life.persuade(sender, reply)) {
                    companion.attention.reply(sender, reply);
                }
                break;
            }
        });
    }

    private boolean command(ServerPlayerEntity owner, String input) {
        if (input.length() > 96 || owner.getEntityWorld() != teto.getEntityWorld() || !teto.isOwner(owner)
                || owner.isSleeping() || owner.hasVehicle()) return false;
        String text = input.replace('ё', 'е').replaceAll("[\\s,!?…:.]+", " ").strip()
                .replaceFirst("^(?:пожалуйста|please|давай|можешь) ", "")
                .replaceFirst(" (?:тето|teto)$", "").replaceFirst(" (?:пожалуйста|please)$", "");
        if (teto.surprise.chat(owner,text) || teto.winterGames.chat(owner, text)) return true;
        if ((text.equals("помоги") || text.equals("помоги мне") || text.equals("help") || text.equals("help me"))
                && (teto.guard.help(owner) || teto.life.persuade(owner, "помоги"))) return true;
        if (teto.dream.chat(owner, text) || teto.fireworks.chat(owner, text) || teto.newYear.chat(owner, text)
                || teto.cold.chat(owner, text) || teto.routine.chat(owner, text) || teto.outing.chat(owner, text) || teto.aid.chat(owner, text)
                || teto.personality.chat(owner, text) || teto.journey.chat(owner, text) || teto.longKiss.chat(owner, text) || teto.outfit.chat(owner, text) || teto.kitchen.chat(owner, text) || teto.pastimes.chat(owner, text)
                || teto.flirt.chat(owner, text)) return true;
        switch (text) {
            case "стой", "стоп", "остановись", "останься", "останься здесь", "останься тут", "жди", "жди меня",
                    "жди здесь", "подожди", "подожди здесь", "подожди тут", "не двигайся", "замри", "стой на месте",
                    "stop", "stay", "wait", "wait here", "stay here" -> teto.commandStop(owner);
            case "за мной", "иди за мной", "следуй за мной", "иди со мной", "идем", "идем со мной", "пойдем",
                    "пошли", "погнали", "двигаемся", "вперед", "не отставай", "держись рядом", "будь рядом",
                    "follow", "follow me", "let's go", "come with me",
                    "ко мне", "иди ко мне", "подойди", "подойди ко мне", "сюда", "иди сюда", "вернись", "беги ко мне",
                    "come", "come here", "come to me" -> teto.commandCall(owner);
            case "домой", "иди домой", "возвращайся домой", "вернись домой", "пора домой", "идем домой", "пойдем домой",
                    "иди в свою комнату", "go home", "head home", "go to your room" -> teto.commandHome(owner);
            case "обними", "обними меня", "обнимемся", "обнимашки", "обнимашку", "обниматься", "можно обнять",
                    "хочу обняться", "хочу обнимашек", "можно обнимашку", "hug", "hug me", "give me a hug" -> teto.requestHug(owner);
            case "поцелуй", "поцелуй меня", "поцелуемся", "поцелуйчик", "чмок", "чмокни меня", "можно поцелуй",
                    "хочу поцелуй", "хочу поцелуйчик", "kiss", "kiss me", "give me a kiss" -> teto.requestKiss(owner);
            case "построй загон", "сделай загон", "построй нам загон", "построй загон для животных", "строй загон",
                    "сооруди загон", "поставь загон", "build a pen", "build a fence pen", "build pen" -> teto.buildPen(owner);
            case "посади грядку", "посади грядки", "засей грядку", "засей грядки", "засей поле", "посади семена",
                    "посади урожай", "сделай грядку", "посей семена", "займись посадкой", "пора сажать", "plant seeds",
                    "plant crops", "sow seeds", "plant a garden" -> teto.chores.requestPlanting(owner);
            case "прости", "прости меня", "извини", "извини меня", "прошу прощения", "sorry", "i'm sorry" -> teto.commandApologize(owner);
            default -> { return false; }
        }
        return true;
    }

    private static Event event(String key) {
        for (Event event : EVENTS) if (event.key.equals(key)) return event;
        return null;
    }

    private long now() {
        // Game time advances in unloaded chunks, but sleeping only skips time of day.
        return teto.getEntityWorld() == null ? teto.age : teto.getEntityWorld().getTime();
    }

    private void record(Event event) {
        teto.personality.experience(event.key);
        memories.putFirst(event, now());
        recallIndex = 0;
    }

    boolean record(String key) {
        Event event = event(key);
        if (event == null || event == Event.WEDDING && !teto.progression.isMarried()) return false;
        if (event == Event.DIABETES || event == Event.DISH || event.item != null && event != Event.FAVORITE) return false;
        teto.diary.note(key);
        record(event);
        return true;
    }

    void received(Item item) {
        if (item == null) return;
        for (Event event : EVENTS) {
            if (event.item == item) {
                record(event);
                return;
            }
        }
        if (item.getDefaultStack().contains(net.minecraft.component.DataComponentTypes.FOOD)) {
            lastDish = item;
            record(Event.DISH);
        }
    }

    void hugged() { record(Event.HUG); }
    void kissed(boolean date) {
        record(Event.KISS);
        if (date) record("date");
    }
    void cooked() { record("cooking"); }
    void listened() { record("music"); }
    void played() { record("game"); }

    void diabetesStarted() { record(Event.DIABETES); }

    private void expire(long now) {
        memories.values().removeIf(time -> now - time >= MEMORY_TICKS);
    }

    boolean hasMemory() {
        if (!memories.isEmpty()) expire(now());
        return !memories.isEmpty();
    }

    boolean canMention(String key) {
        Long time = memories.get(event(key));
        return time != null && now() - time < TetoEntity.MEMORY_DURATION_TICKS;
    }

    private Text nextMemory() {
        if (!teto.dialogue.personal() || !hasMemory()) return Text.translatable("chat.tetogotchi.reply_new");
        recallIndex %= memories.size();
        return memories.keySet().stream().skip(recallIndex++).findFirst().orElseThrow().answer(lastDish);
    }

    private Text memoryAnswer(String line) {
        String text = line.replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
        boolean remember = REMEMBER.matcher(text).find();
        boolean gift = GIFT.matcher(text).find();
        if (!gift && WEDDING.matcher(text).find() && !Event.HEARTBREAK.topic.matcher(text).find()) {
            return Text.translatable(teto.progression.isMarried() ? "chat.tetogotchi.memory_married" : "chat.tetogotchi.memory_unmarried");
        }
        if (!gift && (HOME.matcher(text).find() || text.equals("где мы живем") || text.equals("where do we live"))) {
            return teto.home.address();
        }
        if (GENERAL.matcher(text).matches()) return nextMemory();
        if (!remember && !gift && !line.contains("?")) return null;
        hasMemory();
        for (Event event : EVENTS) {
            if (event.topic.matcher(text).find()) {
                if (event == Event.FIREWORKS && memories.containsKey(Event.BURN)
                        && memories.get(Event.BURN) >= memories.getOrDefault(Event.FIREWORKS,Long.MIN_VALUE))
                    return Event.BURN.answer(lastDish);
                return memories.containsKey(event) ? event.answer(lastDish) : Text.translatable("chat.tetogotchi.memory_missing");
            }
        }
        if (!remember && !gift) return null;
        // An unknown subject must never fall through to an unrelated, real event.
        String subject = FILLER.matcher(GIFT.matcher(REMEMBER.matcher(text).replaceAll("")).replaceAll("")).replaceAll("");
        if (subject.isBlank()) {
            if (!gift) return nextMemory();
            for (Event event : memories.keySet()) if (event.item != null || event == Event.FLOWER || event == Event.DISH) return event.answer(lastDish);
        }
        return Text.translatable("chat.tetogotchi.memory_missing");
    }

    private void send(ServerPlayerEntity owner, Text answer) {
        owner.sendMessage(Text.translatable("chat.tetogotchi.format", answer).formatted(Formatting.LIGHT_PURPLE), false);
    }

    void recall(ServerPlayerEntity owner) {
        send(owner, teto.isOffended() ? Text.translatable("chat.tetogotchi.reply_space") : nextMemory());
        if (idle()) gesture(TetoAction.NOD, 24);
    }

    private String answer(String line) {
        if (teto.isOffended()) return "reply_space";
        if (line.contains("спасибо") || line.contains("thank")) return "reply_thanks";
        if (line.contains("загон") || line.contains("pen")) return teto.buildingPen() ? "reply_building" : "ask_fence";
        if (line.contains("хочешь") || line.contains("want")) {
            if (!teto.wish.isEmpty()) return TetoEntity.wishRememberKey(teto.wish);
            return teto.companionHunger() <= 9 ? "reply_hungry" : "reply_walk";
        }
        if (line.contains("как") || line.contains("how")) {
            if (teto.companionHunger() <= 9) return "reply_hungry";
            if (teto.isTired() || teto.isSleepy()) return "reply_tired";
            if (teto.sadness > 50 || teto.anger > 50) return "reply_rough";
            if (teto.buildingPen()) return "reply_building";
            return teto.joy >= 60 ? "reply_happy" : "reply_calm";
        }
        return line.startsWith("привет") || line.startsWith("hi") || line.startsWith("hello") ? "reply_hi" : "reply_listen";
    }

    private void reply(ServerPlayerEntity owner, String line) {
        if (teto.age < replyAfter || teto.isSleeping() || teto.getTarget() != null || teto.isFrightened()) return;
        replyAfter = teto.age + 80;
        if (teto.dialogue.personalChat(owner, line)) return;
        Text memory = teto.isOffended() ? null : memoryAnswer(line);
        String key = memory == null ? answer(line) : "";
        send(owner, memory == null ? Text.translatable(TetoChatter.translationKey(key)) : memory);
        if (idle()) gesture(key.equals("reply_hi") ? TetoAction.WAVE : TetoAction.NOD, 24);
        teto.chatCooldown = Math.max(teto.chatCooldown, 240);
    }

    private boolean idle() {
        return !teto.isSleeping() && !teto.isResting() && !teto.hasPassengers() && !teto.isBoosting()
                && !teto.isBusyWithAction() && !teto.visualAction().isWork() && !teto.buildingPen()
                && !teto.isHeadingToBed() && !teto.isCalled() && !teto.isEscapingFluid() && !teto.isFrightened()
                && !teto.isOffended() && teto.getTarget() == null && teto.getNavigation().isIdle();
    }

    private void gesture(TetoAction pose, int duration) {
        teto.setVisualAction(pose, duration);
        lookUntil = teto.age + (teto.shyness >= 60 ? duration / 2 : duration);
        nextGesture = teto.age + 110 + teto.getRandom().nextInt(140);
    }

    void greet() {
        if (idle()) gesture(TetoAction.WAVE, 32);
    }

    void celebrate() {
        celebrateUntil = teto.age + 80;
    }

    private void noticeOwner(ServerPlayerEntity owner) {
        if (teto.age < nextGlance) return;
        nextGlance = teto.age + 55 + teto.getRandom().nextInt(80);
        var direction = teto.getEyePos().subtract(owner.getEyePos()).normalize();
        boolean eyeContact = owner.getRotationVector().dotProduct(direction) > 0.975;
        int trust = teto.progression.getLevel(SkillBranch.FRIENDSHIP);
        if (eyeContact || trust >= 7 && teto.getRandom().nextBoolean()) {
            lookUntil = teto.age + (teto.shyness >= 60 ? 8 : 14 + trust);
            if (eyeContact && teto.age >= nextGesture && !teto.visualAction().isAmbient()
                    && trust >= 4 && teto.joy >= 50) gesture(TetoAction.NOD, 22);
        }
    }

    private void idleGesture(ServerPlayerEntity owner, boolean squat) {
        Item held = owner.getMainHandStack().getItem();
        if (squat && !crouching) gesture(TetoAction.NOD, 24);
        else if (teto.isTouchingWaterOrRain()) gesture(TetoAction.SHIVER, 28);
        else if (teto.isSleepy() || teto.isTired()) gesture(TetoAction.STRETCH, 46);
        else if (!owner.getMainHandStack().isEmpty() && held != inspected) {
            inspected = held;
            gesture(TetoAction.INSPECT, 32);
        } else if (teto.sadness >= 55 || teto.shyness >= 65) gesture(TetoAction.CONCERN, 26);
        else if (teto.joy >= 70 && teto.getRandom().nextBoolean()) greet();
        else if (teto.getRandom().nextInt(4) == 0) gesture(TetoAction.STRETCH, 38);
        else nextGesture = teto.age + 90 + teto.getRandom().nextInt(100);
    }

    boolean paired(AnimalEntity animal) {
        if (reservation(animal.getUuid()) != null) return true;
        if (!animal.isInLove() || !(animal.getEntityWorld() instanceof ServerWorld world)) return false;
        // Two externally fed adults are busy. Our own reserved pair must not block the next two adults.
        return !world.getEntitiesByClass(AnimalEntity.class, animal.getBoundingBox().expand(8), other ->
                other != animal && other.isAlive() && other.getBreedingAge() == 0 && other.isInLove()
                        && !other.isAiDisabled() && !other.hasVehicle() && !other.hasPassengers()
                        && other.squaredDistanceTo(animal) <= 64 && animal.canBreedWith(other)
                        && reservation(other.getUuid()) == null).isEmpty();
    }

    private static final int MAX_PAIRS = 32;
    private static final int LOVE_TICKS = 600;

    private Pair reservation(UUID id) {
        var direct = fedAnimals.get(id);
        if (direct != null) return remaining(direct) > 0 ? direct : null;
        for (var watch : fedAnimals.entrySet()) {
            var pair = watch.getValue();
            if (pair.partner().equals(id) && remaining(pair) > 0) return new Pair(watch.getKey(), pair.expires());
        }
        return null;
    }

    private int remaining(Pair pair) {
        // Only short intervals are compared, so subtraction also works across an int wrap.
        int left = pair.expires() - (int) now();
        return left > LOVE_TICKS ? 0 : left;
    }

    void watchBreeding(AnimalEntity animal, AnimalEntity mate) {
        if (!(teto.getEntityWorld() instanceof ServerWorld world) || animal.getEntityWorld() != world
                || mate.getEntityWorld() != world || animal.getType() != mate.getType()
                || !animal.isAlive() || !mate.isAlive() || !animal.canBreedWith(mate)) return;
        int left = Math.min(LOVE_TICKS, Math.min(animal.getLoveTicks(), mate.getLoveTicks()));
        if (left <= 0 || animal.getUuid().equals(mate.getUuid())) return;
        if (!fedAnimals.isEmpty()) checkBreeding(world);
        if (fedAnimals.size() >= MAX_PAIRS || reservation(animal.getUuid()) != null || reservation(mate.getUuid()) != null) return;
        fedAnimals.put(animal.getUuid(), new Pair(mate.getUuid(), (int) (now() + left)));
        TetoBreeding.track(this, true);
    }

    private Pair consume(UUID id) {
        Pair pair = reservation(id);
        if (pair != null) {
            fedAnimals.remove(id);
            fedAnimals.remove(pair.partner());
        }
        return pair;
    }

    void bred(ServerWorld world, AnimalEntity first, AnimalEntity second) {
        if (world != teto.getEntityWorld() || !teto.isAlive() || world.getEntity(teto.getUuid()) != teto) return;
        UUID a = first.getUuid(), b = second.getUuid();
        Pair one = consume(a);
        boolean original = one != null && one.partner().equals(b);
        Pair two = original ? null : consume(b);
        boolean credit = one != null && (original || two != null) && first.getType() == second.getType();
        if (credit && !original) {
            // AB + CD became AC. Keep BD reserved only for the overlap of their original windows.
            int left = Math.min(remaining(one), remaining(two));
            fedAnimals.put(one.partner(), new Pair(two.partner(), (int) (now() + left)));
        }
        if (fedAnimals.isEmpty()) TetoBreeding.track(this, false);
        if (credit) teto.addChoreProgress(StatType.BREED_ANIMALS, 1, SkillBranch.HUSBANDRY, 12, "chore_breed");
    }

    private static boolean waiting(Entity parent) {
        // Either chunk may still be loading. A known invalid parent, however, releases both.
        return parent == null || parent instanceof AnimalEntity animal && animal.isAlive()
                && animal.isInLove() && animal.getBreedingAge() == 0;
    }

    private void checkBreeding(ServerWorld world) {
        var it = fedAnimals.entrySet().iterator();
        while (it.hasNext()) {
            var watch = it.next();
            var pair = watch.getValue();
            if (remaining(pair) <= 0) { it.remove(); continue; }
            var a = world.getEntity(watch.getKey());
            var b = world.getEntity(pair.partner());
            if (!waiting(a) || !waiting(b) || a != null && b != null && a.getType() != b.getType()) it.remove();
        }
        if (fedAnimals.isEmpty()) TetoBreeding.track(this, false);
    }

    private void writeBreeding(WriteView view) {
        int index = 0;
        for (var watch : fedAnimals.entrySet()) {
            int left = remaining(watch.getValue());
            if (left <= 0) continue;
            view.put("TetoParentA" + index, Uuids.INT_STREAM_CODEC, watch.getKey());
            view.put("TetoParentB" + index, Uuids.INT_STREAM_CODEC, watch.getValue().partner());
            view.putLong("TetoPairUntil" + index++, now() + left);
        }
        if (index > 0) view.putInt("TetoPairCount", index);
    }

    private void readBreeding(ReadView view) {
        fedAnimals.clear();
        TetoBreeding.track(this, false);
        if (!(teto.getEntityWorld() instanceof ServerWorld world)) return;
        int count = Math.min(MAX_PAIRS, view.getInt("TetoPairCount", 0));
        for (int i = 0; i < count; i++) {
            long until = view.getLong("TetoPairUntil" + i, 0);
            if (until <= now() || until - now() > LOVE_TICKS) continue;
            UUID a = view.read("TetoParentA" + i, Uuids.INT_STREAM_CODEC).orElse(null);
            UUID b = view.read("TetoParentB" + i, Uuids.INT_STREAM_CODEC).orElse(null);
            if (a == null || b == null || a.equals(b) || reservation(a) != null || reservation(b) != null) continue;
            fedAnimals.put(a, new Pair(b, (int) until));
        }
        if (fedAnimals.isEmpty()) return;
        TetoBreeding.track(this, true);
        if (world.getServer() == null || world.getServer().isOnThread()) checkBreeding(world);
    }

    void tick() {
        if (!fedAnimals.isEmpty() && teto.age % 10 == 0 && teto.getEntityWorld() instanceof ServerWorld world) checkBreeding(world);
        if (!memories.isEmpty() && teto.age % 20 == 0) expire(now());
        if (teto.life.dating() || !idle() || teto.nearbyHostiles() > 0 || teto.isOnFire()) {
            lookUntil = 0;
            if (teto.visualAction().isAmbient()) teto.clearVisualAction();
            return;
        }
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner) || owner.getEntityWorld() != teto.getEntityWorld()
                || !owner.isAlive() || owner.isSpectator() || teto.squaredDistanceTo(owner) > 64) return;
        if (teto.age >= lookUntil && teto.age % 10 != 0) return;
        if (!teto.canSee(owner)) {
            lookUntil = 0;
            return;
        }
        if (teto.age < lookUntil) {
            if (teto.visualAction() == TetoAction.INSPECT) {
                teto.getLookControl().lookAt(owner.getX(), owner.getEyeY() - 0.55, owner.getZ(), 20, 14);
            } else teto.getLookControl().lookAt(owner, 25, 18);
        }
        if (teto.age % 10 != 0) return;
        if (owner.getMainHandStack().isEmpty()) inspected = null;
        boolean wounded = owner.getHealth() < owner.getMaxHealth() * 0.45F;
        boolean squat = owner.isSneaking();
        if (wounded && !hurt && teto.age >= nextConcern) {
            nextConcern = teto.age + 900;
            gesture(TetoAction.CONCERN, 36);
            teto.sayChat("notice_owner_hurt");
            teto.addEmotion(-2, 3, 0, 0);
        } else if (!wounded && hurt) {
            gesture(TetoAction.NOD, 24);
            teto.addEmotion(3, -3, 0, 0);
        } else if (!teto.visualAction().isAmbient() && !wounded && teto.age < celebrateUntil) {
            celebrateUntil = 0;
            gesture(teto.shyness >= 60 ? TetoAction.NOD : TetoAction.WAVE, 30);
        } else if (!teto.visualAction().isAmbient() && teto.age > 40) {
            if (teto.age >= nextGesture) idleGesture(owner, squat);
            if (teto.age >= lookUntil && !wounded) noticeOwner(owner);
        }
        hurt = wounded;
        crouching = squat;
    }

    void write(WriteView view) {
        writeBreeding(view);
        if (!hasMemory()) return;
        long now = now();
        view.putLong("ExperienceTime", now);
        if (memories.containsKey(Event.DISH)) view.putString("TetoLastDish", Registries.ITEM.getId(lastDish).toString());
        int i = 0;
        for (var entry : memories.entrySet()) {
            view.putString("Experience" + i, entry.getKey().key);
            view.putInt("ExperienceLeft" + i++, (int) (MEMORY_TICKS - (now - entry.getValue())));
        }
    }

    void read(ReadView view) {
        readBreeding(view);
        memories.clear();
        lastDish = Items.AIR;
        recallIndex = 0;
        if (view.getOptionalString("Experience0").isEmpty()) return;
        long now = now();
        long saved = Math.clamp(view.getLong("ExperienceTime", now), 0L, now);
        if (now - saved >= MEMORY_TICKS) return;
        Identifier dish = Identifier.tryParse(view.getString("TetoLastDish", ""));
        if (dish != null && Registries.ITEM.containsId(dish)) {
            Item item = Registries.ITEM.get(dish);
            if (item.getDefaultStack().contains(net.minecraft.component.DataComponentTypes.FOOD)) lastDish = item;
        }
        for (int i = 0; i < EVENTS.length; i++) {
            Event event = event(view.getString("Experience" + i, ""));
            if (event == Event.DISH && lastDish == Items.AIR) continue;
            if (event == null || event == Event.WEDDING && !teto.progression.isMarried()) continue;
            int left = view.getInt("ExperienceLeft" + i, 0);
            if (left > now - saved && left <= MEMORY_TICKS) memories.putIfAbsent(event, saved - (MEMORY_TICKS - left));
        }
    }
}
