package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.WinterCalendar;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.world.World;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.tetogotchi.entity.NewYearJournal.Event.*;
import static com.tetogotchi.entity.NewYearJournal.Plan;

/** Invitations belong to one owner and one local date. Only contact can commit a transfer. */
final class TetoNewYear {
    private enum Request { TREE, DINNER, GIFT, SHOW, STEPS, PLANS }
    private record Site(BlockPos room, BlockPos pot, boolean empty) {}
    private record Question(Request kind, int token, UUID owner, LocalDate date, long expires, Site site) {}
    private record Delivery(TetoAction pose, Question consent, ItemStack stack) {}
    private static final String TALK = "talk.tetogotchi.year_";
    private static final int DURATION = 64;
    private final TetoEntity teto;
    private final TetoHouse house;
    private final NewYearJournal journal = new NewYearJournal();
    private Question question;
    private Delivery delivery;
    private boolean quiet;
    private GlobalPos tree;
    private long next, nextRequest;

    TetoNewYear(TetoEntity teto) {
        this.teto = teto;
        house = new TetoHouse(teto);
    }

    private long now() { return teto.getEntityWorld().getTime(); }
    private static LocalDate today() { return WinterCalendar.now().toLocalDate(); }
    boolean waiting() { return question != null; }

    boolean host(ServerPlayerEntity owner) {
        if (owner == null || owner.getEntityWorld() != teto.getEntityWorld() || !teto.isOwner(owner)) return false;
        var server = owner.getEntityWorld().getServer();
        if (server == null || server.isDedicated() || !server.isSingleplayer() || server.isRemote()) return false;
        var profile = server.getHostProfile();
        return profile != null && profile.id().equals(owner.getUuid()) && !owner.isDisconnected()
                && server.getPlayerManager().getPlayer(owner.getUuid()) == owner && TetoCompanionManager.loaded(owner) == teto;
    }

    private boolean enter(ServerPlayerEntity owner, LocalDate date) {
        if (!WinterCalendar.festive(date) || !host(owner) || owner.getEntityWorld().getRegistryKey() != World.OVERWORLD) return false;
        int previous = journal.year();
        if (!journal.enter(date, owner.getUuid())) return false;
        if (previous != journal.year()) {
            if (waiting() || delivery != null || quiet) cancel();
            tree = null;
            updateTree(date);
        }
        return true;
    }

    private boolean safe(ServerPlayerEntity owner) {
        return owner.getEntityWorld().getRegistryKey() == World.OVERWORLD && teto.routine.safe(owner)
                && !owner.isUsingItem() && owner.currentScreenHandler == owner.playerScreenHandler
                && !teto.wantsSpace() && !teto.support.busy() && !teto.solitude.celebrating()
                && !teto.routine.busy() && !teto.outing.busy() && !teto.aid.busy() && !teto.dialogue.otherQuestion()
                && teto.isOnGround() && owner.isOnGround() && !owner.isTouchingWater() && teto.squaredDistanceTo(owner) <= 25;
    }

    private boolean available(ServerPlayerEntity owner) {
        return !teto.isBusyWithAction() && !teto.visualAction().isWork() && safe(owner);
    }

    private void pause() {
        next = now() + 200;
        teto.chatCooldown = Math.max(teto.chatCooldown, 240);
        teto.dialogue.pause();
    }

    private void say(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner, "year_" + key);
        teto.diary.exchange("new_year", TALK + key);
        pause();
    }

    private void ask(ServerPlayerEntity owner, Request kind, String key, Site site, String... choices) {
        int id = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        question = new Question(kind, id, owner.getUuid(), today(), now() + 600, site);
        var message = TetoDialogue.line("year_" + key);
        if (site != null) {
            house.point(owner, site.pot());
            message.append(" (" + site.pot().toShortString() + ")");
        }
        for (var choice : choices) message.append(TetoDialogue.button(id, "year_" + choice, teto.getId()));
        owner.sendMessage(message.append(TetoDialogue.button(id, "year_no", teto.getId())), false);
        pause();
    }

    private boolean atHome(ServerPlayerEntity owner, BlockPos room) {
        return room != null && room.isWithinDistance(owner.getEntityPos(), 12)
                && room.isWithinDistance(teto.getEntityPos(), 12) && house.sheltered(teto);
    }

    private boolean offerTree(ServerPlayerEntity owner) {
        var room = teto.home.destination(false);
        if (!atHome(owner, room)) return false;
        var pot = house.treePot(owner);
        if (pot == null) return false;
        boolean empty = owner.getEntityWorld().getBlockState(pot).isOf(Blocks.FLOWER_POT);
        journal.mark(TREE_ASKED);
        ask(owner, Request.TREE, empty ? "plant_ask" : "trim_ask", new Site(room, pot, empty), empty ? "plant" : "trim");
        return true;
    }

    private boolean validSite(ServerPlayerEntity owner, Site site) {
        return site.room().equals(teto.home.destination(false)) && atHome(owner, site.room())
                && house.treeReady(owner, site.pot(), site.empty());
    }

    private ItemStack present() {
        Item item;
        String key;
        if (teto.personality.prefers("music")) { item = Items.NOTE_BLOCK; key = "music"; }
        else if (teto.personality.prefers("adventure")) { item = Items.COMPASS; key = "road"; }
        else if (teto.personality.prefers("fishing")) { item = Items.FISHING_ROD; key = "river"; }
        else if (teto.personality.prefers("kindness")) { item = Items.CORNFLOWER; key = "flower"; }
        else { item = Items.LANTERN; key = "light"; }
        var gift = new ItemStack(item);
        gift.set(DataComponentTypes.CUSTOM_NAME, Text.translatable(TALK + "keepsake", Integer.toString(journal.year())));
        gift.set(DataComponentTypes.LORE, new LoreComponent(List.of(Text.translatable(TALK + "wish_" + key))));
        return gift;
    }

    private boolean inReach(ServerPlayerEntity owner) {
        return teto.squaredDistanceTo(owner) <= 2.56 && Math.abs(teto.getY() - owner.getY()) < .6;
    }

    private void begin(Question q) {
        var pose = q.site() == null ? TetoAction.NEW_YEAR_GIFT : TetoAction.TRIM_TREE;
        var stack = q.site() == null ? present() : new ItemStack(q.site().empty() ? Items.SPRUCE_SAPLING : Items.GOLD_NUGGET);
        delivery = new Delivery(pose, q, stack);
        if (q.site() != null) teto.getDataTracker().set(TetoEntity.TRIM_TARGET, q.site().pot());
        teto.getNavigation().stop();
        teto.showWork(pose, DURATION, stack);
    }

    private void contact(ServerPlayerEntity owner, LocalDate date) {
        Delivery work = delivery;
        var q = work.consent();
        Site site = q.site();
        if (teto.visualAction() != work.pose() || teto.actionTotalTicks() != DURATION
                || !q.owner().equals(owner.getUuid()) || !date.equals(q.date())
                || !safe(owner) || (site == null ? !inReach(owner) : !validSite(owner, site))) {
            cancel();
            return;
        }
        teto.getNavigation().stop();
        if (site == null) teto.getLookControl().lookAt(owner, 35, 25);
        else teto.getLookControl().lookAt(site.pot().getX() + .5, site.pot().getY() + .5, site.pot().getZ() + .5, 35, 25);
        if (DURATION - teto.actionTicks() < Math.round(DURATION * work.pose().contact())) return;
        delivery = null;
        if (site != null) {
            if (journal.has(TREE) || !house.decorate(owner, site.pot(), site.empty())) { say(owner, "changed"); return; }
            journal.mark(TREE);
            tree = GlobalPos.create(owner.getEntityWorld().getRegistryKey(), site.pot());
            updateTree(date);
            teto.remember("year_tree");
            say(owner, "trimmed");
        } else if (!journal.has(GIFT)) {
            if (!TetoInventory.giveOne(owner, work.stack())) {
                say(owner, "full");
                return;
            }
            journal.mark(GIFT);
            teto.audio.soft(com.tetogotchi.registry.TetoSound.GIFT);
            teto.remember("year_gift");
            TetoDialogue.tell(owner, "year_given");
            teto.diary.exchange("new_year", TALK + "given", work.stack().getItem());
            pause();
        }
    }

    void cancel() {
        question = null;
        if (teto.visualAction() == TetoAction.NEW_YEAR_GIFT || teto.visualAction() == TetoAction.TRIM_TREE) teto.clearVisualAction();
        if (!teto.trimTarget().equals(BlockPos.ORIGIN)) teto.getDataTracker().set(TetoEntity.TRIM_TARGET, BlockPos.ORIGIN);
        if (tree != null && (!(teto.getOwner() instanceof ServerPlayerEntity owner) || !journal.belongsTo(owner.getUuid())
                || owner.isDisconnected() || owner.isSpectator())) teto.getDataTracker().set(TetoEntity.NEW_YEAR_TREE, Optional.empty());
        delivery = null;
        if (quiet && teto.visualAction() == TetoAction.HUSHED_THOUGHT) teto.clearVisualAction();
        quiet = false;
        journal.interruptQuiet();
    }

    private boolean current(ServerPlayerEntity owner, LocalDate date) {
        return question != null && date.equals(question.date()) && host(owner) && question.owner().equals(owner.getUuid())
                && journal.belongsTo(owner.getUuid()) && now() < question.expires() && available(owner);
    }

    boolean shortAnswer(ServerPlayerEntity owner, String answer) {
        if (!waiting()) return false;
        // A generic yes must never authorize changing the house or pick a plan on the owner's behalf.
        if (answer.equals("yes")) {
            if (current(owner, today())) TetoDialogue.tell(owner, "year_button");
            return true;
        }
        return reply(owner, question.token(), "year_no");
    }

    boolean reply(ServerPlayerEntity owner, int token, String choice) {
        var q = question;
        if (q == null || choice == null || token != q.token() || !current(owner, today())) return false;
        if (choice.equals("year_no")) {
            question = null;
            pause();
            return true;
        }
        switch (q.kind()) {
            case TREE -> {
                if (!choice.equals(q.site().empty() ? "year_plant" : "year_trim") || journal.has(TREE)) return false;
                question = null;
                if (!validSite(owner, q.site())) say(owner, "changed");
                else begin(q);
            }
            case GIFT -> {
                if (!choice.equals("year_take") || journal.has(GIFT)) return false;
                if (!inReach(owner)) { TetoDialogue.tell(owner, "year_closer"); return true; }
                question = null;
                begin(q);
            }
            case DINNER -> {
                if (!choice.equals("year_cook")) return false;
                question = null;
                teto.kitchen.menu(owner, true);
            }
            case SHOW -> {
                if (!choice.equals("year_launch") || !TetogotchiConfig.get().newYearFireworks) return false;
                question = null;
                teto.fireworks.request(owner);
            }
            case STEPS -> {
                if (!choice.equals("year_steps") || journal.has(DANCE)) return false;
                question = null;
                teto.pastimes.startDance(owner);
            }
            case PLANS -> {
                Plan plan = switch (choice) {
                    case "year_kitchen" -> Plan.KITCHEN;
                    case "year_music" -> Plan.MUSIC;
                    case "year_quiet" -> Plan.QUIET;
                    default -> Plan.NONE;
                };
                if (plan == Plan.QUIET && teto.squaredDistanceTo(owner) > 4) {
                    TetoDialogue.tell(owner, "year_quiet_closer");
                    return true;
                }
                boolean resume = plan == Plan.QUIET && journal.plan() == Plan.QUIET;
                if (!resume && !journal.choose(plan, now())) return false;
                question = null;
                quiet = plan == Plan.QUIET;
                if (resume) pause();
                else {
                    teto.remember("year_plan");
                    say(owner, plan == Plan.MUSIC ? "plan_music" : plan == Plan.KITCHEN ? "plan_kitchen" : "plan_quiet");
                }
                teto.setVisualAction(TetoAction.HUSHED_THOUGHT, NewYearJournal.QUIET_TICKS);
            }
        }
        return true;
    }

    private void offerGift(ServerPlayerEntity owner) {
        journal.mark(GIFT_ASKED);
        ask(owner, Request.GIFT, "gift_ask", null, "take");
    }

    private void offerPlans(ServerPlayerEntity owner) {
        journal.mark(PLANS_ASKED);
        ask(owner, Request.PLANS, "plans_ask", null, "kitchen", "music", "quiet");
    }

    boolean chat(ServerPlayerEntity owner, String text) {
        if ((waiting() || quiet || teto.visualAction() == TetoAction.TRIM_TREE || teto.visualAction() == TetoAction.NEW_YEAR_GIFT)
                && (text.equals("стоп") || text.equals("отмена") || text.equals("stop") || text.equals("cancel"))) {
            if (!host(owner) || !journal.belongsTo(owner.getUuid())) return false;
            cancel();
            return true;
        }
        if (text.equals("сними украшения") || text.equals("remove decorations")) {
            if (!host(owner) || !journal.belongsTo(owner.getUuid())) return false;
            if (question != null && question.kind() == Request.TREE || teto.visualAction() == TetoAction.TRIM_TREE) cancel();
            if (tree != null) TetoDialogue.tell(owner, "year_removed");
            tree = null;
            updateTree(today());
            return true;
        }
        if (text.startsWith("new year's ") || text.startsWith("new year’s ")) text = "new year " + text.substring(11);
        Request kind = switch (text) {
            case "елка", "новогодняя елка", "нарядим елку", "new year tree" -> Request.TREE;
            case "новогодний подарок", "new year gift" -> Request.GIFT;
            case "новогодний ужин", "new year dinner" -> Request.DINNER;
            case "планы на год", "новогодние планы", "new year plans" -> Request.PLANS;
            default -> null;
        };
        if (kind == null || !host(owner)) return false;
        if (delivery != null || quiet || !available(owner) || now() < nextRequest) return true;
        nextRequest = now() + 20;
        if (!enter(owner, today())) { TetoDialogue.tell(owner, "year_date"); return true; }
        switch (kind) {
            case TREE -> {
                if (journal.has(TREE)) TetoDialogue.tell(owner, "year_once");
                else if (!offerTree(owner)) TetoDialogue.tell(owner, "year_pot");
            }
            case GIFT -> {
                if (journal.day() == 0) TetoDialogue.tell(owner, "year_wait");
                else if (journal.has(GIFT)) TetoDialogue.tell(owner, "year_once");
                else { greet(owner); offerGift(owner); }
            }
            case DINNER -> { question = null; journal.mark(DINNER_ASKED); teto.kitchen.menu(owner, true); }
            case PLANS -> {
                if (journal.day() != 2) TetoDialogue.tell(owner, "year_date");
                else if (journal.plan() == Plan.QUIET) ask(owner, Request.PLANS, "quiet_resume", null, "quiet");
                else if (journal.has(PLANS)) TetoDialogue.tell(owner, "year_once");
                else { greet(owner); offerPlans(owner); }
            }
            default -> throw new IllegalStateException("No manual request for " + kind);
        }
        return true;
    }

    private void updateTree(LocalDate date) {
        var world = teto.getEntityWorld();
        if (tree != null && (!journal.has(TREE) || journal.year() != NewYearJournal.yearOf(date)
                || !WinterCalendar.festive(date) || tree.dimension().equals(world.getRegistryKey())
                && world.isChunkLoaded(tree.pos()) && !world.getBlockState(tree.pos()).isOf(Blocks.POTTED_SPRUCE_SAPLING))) tree = null;
        var here = tree != null && journal.belongsTo(teto.getOwnerUuid()) && tree.dimension().equals(world.getRegistryKey())
                && world.isChunkLoaded(tree.pos()) && world.isAir(tree.pos().up()) ? tree.pos() : null;
        teto.getDataTracker().set(TetoEntity.NEW_YEAR_TREE, Optional.ofNullable(here));
    }

    private boolean greet(ServerPlayerEntity owner) {
        if (!journal.mark(GREETING)) return false;
        updateTree(today());
        say(owner, journal.day() == 2 ? "late" : teto.newYearTree().isPresent() ? "greeting_tree" : "greeting");
        teto.remember("new_year");
        return true;
    }

    void tick(ServerPlayerEntity owner) {
        if (delivery == null && !waiting() && !quiet && teto.age % 20 != 0) return;
        if (teto.visualAction() != TetoAction.TRIM_TREE && !teto.trimTarget().equals(BlockPos.ORIGIN))
            teto.getDataTracker().set(TetoEntity.TRIM_TARGET, BlockPos.ORIGIN);
        LocalDate date = today();
        if (!enter(owner, date)) {
            cancel();
            if (!WinterCalendar.festive(date) || journal.year() != NewYearJournal.yearOf(date)) tree = null;
            if (teto.newYearTree().isPresent()) teto.getDataTracker().set(TetoEntity.NEW_YEAR_TREE, Optional.empty());
            return;
        }
        if (teto.age % 20 == 0 && (tree != null || teto.newYearTree().isPresent())) updateTree(date);
        if (quiet) {
            if (!safe(owner) || teto.squaredDistanceTo(owner) > 4 || teto.visualAction() != TetoAction.HUSHED_THOUGHT) {
                cancel();
                return;
            }
            teto.getNavigation().stop();
            teto.getLookControl().lookAt(owner, 20, 15);
            if (journal.observeQuiet()) {
                quiet = false;
                completed("done_quiet", null);
            }
            return;
        }
        if (delivery != null) { contact(owner, date); return; }
        if (waiting()) {
            if (!current(owner, date)) question = null;
            return;
        }
        if (now() < next || !available(owner) || teto.age < 40) return;
        if (journal.day() == 0) {
            if (!journal.has(TREE_ASKED) && offerTree(owner)) return;
            if (!journal.has(DINNER_ASKED) && !journal.has(DINNER) && atHome(owner, teto.home.destination(false))) {
                journal.mark(DINNER_ASKED);
                ask(owner, Request.DINNER, "dinner_ask", null, "cook");
            }
        } else if (greet(owner)) {
            teto.setVisualAction(TetoAction.HOME_WELCOME, 56);
        } else if (!journal.has(GIFT_ASKED) && !journal.has(GIFT)) offerGift(owner);
        else if (journal.day() == 2 && !journal.has(PLANS_ASKED) && !journal.has(PLANS)) offerPlans(owner);
        else if (journal.day() == 1 && !journal.has(SHOW) && !journal.has(SHOW_ASKED)
                && TetogotchiConfig.get().newYearFireworks && teto.fireworks.canOffer(owner)) {
            journal.mark(SHOW_ASKED);
            ask(owner, Request.SHOW, "show_ask", null, "launch");
        } else if (journal.day() == 1 && !teto.progression.isMarried() && !journal.has(DANCE_ASKED)
                && !journal.has(DANCE) && !teto.isTired() && !teto.isWeakFromHunger()) {
            journal.mark(DANCE_ASKED);
            ask(owner, Request.STEPS, "steps_ask", null, "steps");
        }
    }

    void afterBurn() { next = now()+1200; teto.dialogue.pause(); }

    void rocketLaunched(ServerPlayerEntity owner) {
        if (enter(owner, today()) && journal.day() == 1) journal.mark(SHOW);
    }

    private void completed(String key, Item item) {
        teto.remember("year_done");
        teto.diary.exchange("year_done", TALK + key, item);
    }

    void cooked(ServerPlayerEntity owner, Item dish) {
        if (!host(owner)) return;
        var date = today();
        if (enter(owner, date) && journal.mark(DINNER)) {
            teto.remember("year_dinner");
            teto.diary.exchange("new_year", TALK + "cooked", dish);
        }
        if (journal.fulfill(Plan.KITCHEN, date, owner.getUuid(), now())) completed("done_kitchen", dish);
    }

    void listened(ServerPlayerEntity owner, Item disc, long began) {
        if (journal.plan() == Plan.MUSIC && host(owner) && journal.fulfill(Plan.MUSIC, today(), owner.getUuid(), began))
            completed("done_music", disc);
    }

    boolean danceInvitation(ServerPlayerEntity owner) {
        return enter(owner, today()) && journal.day() == 1 && journal.has(GREETING)
                && !journal.has(DANCE_ASKED) && !journal.has(DANCE);
    }

    boolean suppressRoutineDance(ServerPlayerEntity owner) {
        return enter(owner, today()) && journal.day() > 0;
    }

    void invited() { journal.mark(DANCE_ASKED); }

    void danced(ServerPlayerEntity owner, boolean paired) {
        if (enter(owner, today()) && journal.day() == 1 && journal.mark(DANCE)) {
            teto.remember("year_dance");
            teto.diary.exchange("new_year", TALK + (paired ? "danced" : "steps_done"));
        }
    }

    void write(WriteView out) {
        journal.write(out);
        if (teto.getEntityWorld() != null && next > now()) out.putInt("NewYearPause", Math.clamp(next - now(), 0, 200));
        if (tree != null) out.put("NewYearTree", GlobalPos.CODEC, tree);
    }

    void read(ReadView in) {
        cancel();
        nextRequest = 0;
        next = teto.getEntityWorld() == null ? 0 : now() + Math.clamp(in.getInt("NewYearPause", 0), 0, 200);
        journal.read(in, teto.getOwnerUuid());
        tree = journal.has(TREE) ? in.read("NewYearTree", GlobalPos.CODEC).orElse(null) : null;
        teto.getDataTracker().set(TetoEntity.NEW_YEAR_TREE, Optional.empty());
        if (tree != null && teto.getEntityWorld() != null && teto.getOwner() instanceof ServerPlayerEntity owner
                && journal.belongsTo(owner.getUuid()) && host(owner)) updateTree(today());
    }
}
