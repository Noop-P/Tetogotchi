package com.tetogotchi.entity;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/** The physical book is a localized projection of a bounded archive. */
final class TetoDiary {
    private static final String MARK = "TetogotchiJournal";
    private static final int LIMIT = 30;
    private static final int EXCHANGES = 48;
    private static final java.util.regex.Pattern ENTRY = java.util.regex.Pattern.compile(
            "[0-9]{1,10}:[a-z_]{1,32}:(?:chat|talk|diary|message)\\.tetogotchi\\.[a-z0-9_.]{1,72}(?::(?:[0-9]{1,2}|100)){5}(?::(?:item|block)\\.[a-z0-9_.]{1,96})?");
    private final TetoEntity teto;
    private final DiaryPrivacy privacy = new DiaryPrivacy();
    private final List<String> pages = new ArrayList<>();
    private final List<String> exchanges = new ArrayList<>();
    private final LinkedHashSet<String> today = new LinkedHashSet<>();
    private String token = "";
    private boolean dirty = true;
    private int missingTicks, request;
    private int volume = 1;
    private boolean sealed, asked;
    private static final int BACKLOG = 16;
    private final List<String> pending = new ArrayList<>();
    private final List<String> pendingDays = new ArrayList<>();

    TetoDiary(TetoEntity teto) { this.teto = teto; }
    boolean offended() { return privacy.offended(); }
    boolean waiting() { return privacy.waiting(); }
    void attempted(ServerPlayerEntity owner) { react(owner, privacy.attempt()); }
    boolean owns(ItemStack stack) {
        return matches(stack, token);
    }
    static boolean matches(ItemStack stack, String token) {
        if (token.isEmpty() || !stack.isOf(Items.WRITTEN_BOOK)) return false;
        NbtComponent tag = stack.get(DataComponentTypes.CUSTOM_DATA);
        return tag != null && token.equals(tag.copyNbt().getString(MARK, ""));
    }
    private ItemStack book() { return teto.tetoInventory().findBackpack(this::owns); }
    boolean apologize() {
        if (!privacy.apologize(!book().isEmpty())) return false;
        teto.setDiaryBlush(false);
        return true;
    }

    void note(String event) {
        if (token.isEmpty() && !teto.dialogue.personal()) return;
        if (!event.matches("[a-z_]{1,28}") || today.contains(event)) return;
        if (today.size() == 6) {
            var oldest = today.iterator();
            if (oldest.next().equals("long_day")) oldest.next();
            oldest.remove();
        }
        today.add(event);
        dirty = true;
    }

    /** Store the meaning of a player's action and the localized reply, never arbitrary chat. */
    void exchange(String intent, String replyKey) {
        exchange(intent, replyKey, null);
    }

    void exchange(String intent, String replyKey, net.minecraft.item.Item item) {
        String entry = (teto.daysTogether + 1) + ":" + intent + ":" + replyKey + ":" + teto.joy + ":" + teto.sadness
                + ":" + teto.offense + ":" + teto.anger + ":" + teto.shyness + (item == null ? "" : ":" + item.getTranslationKey());
        if (!ENTRY.matcher(entry).matches()) return;
        var log = sealed ? pending : exchanges;
        if (!log.isEmpty() && log.getLast().equals(entry)) return;
        if (!sealed && log.size() == EXCHANGES) {
            if (token.isEmpty()) log.removeFirst();
            else {
                sealed = true;
                log = pending;
            }
        }
        if (log.size() >= EXCHANGES * BACKLOG) log.removeFirst();
        log.add(entry);
        dirty = true;
    }

    private static RawFilteredPair<Text> conversation(String entry) {
        String[] f = entry.split(":");
        var heading = Text.translatable("diary.tetogotchi.intent." + f[1]);
        if (f[1].equals("new_year") || f[1].equals("year_done")) {
            heading.formatted(net.minecraft.util.Formatting.DARK_GREEN, net.minecraft.util.Formatting.BOLD);
        }
        var text = Text.translatable("diary.tetogotchi.day", f[0]).append("\n")
                .append(heading)
                .append(f.length > 8 ? Text.literal(" · ").append(Text.translatable(f[8])) : Text.empty()).append("\n")
                .append(Text.translatable(f[2]));
        if (!f[1].equals("burn")) text.append("\n").append(Text.translatable("diary.tetogotchi.feelings", f[3], f[4], f[5], f[6], f[7]));
        return RawFilteredPair.of(text);
    }

    void closeDay(boolean shortSleep) {
        note(teto.togetherTicks >= TetoEntity.DAY_TICKS ? "long_day" : "evening");
        note(shortSleep ? "short_sleep" : "slept");
        String summary = (teto.daysTogether + 1) + ":" + String.join(",", today);
        if (sealed) {
            if (pendingDays.size() >= LIMIT * BACKLOG) pendingDays.removeFirst();
            pendingDays.add(summary);
        } else if (pages.size() < LIMIT) {
            pages.add(summary);
            if (pages.size() == LIMIT) sealed = true;
        }
        today.clear();
        dirty = true;
    }

    private static RawFilteredPair<Text> page(String entry) {
        String[] fields = entry.split(":", 2);
        var text = Text.translatable("diary.tetogotchi.day", fields[0]);
        for (String event : fields[1].split(",")) {
            if (!event.isBlank()) text.append("\n").append(Text.translatable("diary.tetogotchi." + event));
        }
        return RawFilteredPair.of(text);
    }

    private void update(ItemStack stack) {
        List<RawFilteredPair<Text>> content = new ArrayList<>();
        if (!sealed) content.add(page((teto.daysTogether + 1) + ":" + String.join(",", today)));
        for (int i = exchanges.size() - 1; i >= 0; i--) content.add(conversation(exchanges.get(i)));
        for (int i = pages.size() - 1; i >= 0; i--) content.add(page(pages.get(i)));
        stack.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, new WrittenBookContentComponent(
                RawFilteredPair.of("Teto"), "Teto", 2, content, true));
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("diary.tetogotchi.volume", volume));
        dirty = false;
    }

    private ItemStack create() {
        token = UUID.randomUUID().toString();
        return localizedBook();
    }

    void restoreBook() {
        if (!token.isEmpty() && book().isEmpty()) teto.tetoInventory().insertBackpack(localizedBook());
    }

    private ItemStack localizedBook() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        NbtCompound tag = new NbtCompound();
        tag.putString(MARK, token);
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
        update(stack);
        return stack;
    }

    private boolean carried(ServerPlayerEntity owner) {
        if (owns(owner.currentScreenHandler.getCursorStack()) || owns(owner.getOffHandStack())) return true;
        for (int i = 0; i < owner.getInventory().size(); i++) {
            if (owns(owner.getInventory().getStack(i))) return true;
        }
        return false;
    }

    boolean inspect(ServerPlayerEntity owner, int id) {
        if (!teto.isOwner(owner) || !waiting() || id != request) return false;
        if (!book().isEmpty()) privacy.returned();
        else react(owner, privacy.inspect(true, carried(owner)));
        return true;
    }

    private void react(ServerPlayerEntity owner, DiaryPrivacy.Result result) {
        if (result == DiaryPrivacy.Result.NONE) return;
        if (result == DiaryPrivacy.Result.LOST) {
            TetoDialogue.tell(owner, "lost");
            return;
        }
        boolean timeout = result == DiaryPrivacy.Result.TIMEOUT;
        teto.offendedTicks = TetoEntity.OFFENDED_TICKS;
        teto.addEmotion(-18, 12, 75, timeout ? 40 : 50);
        if (!timeout) {
            teto.setDiaryBlush(true);
            teto.setShyness(Math.max(70, teto.shyness + 30));
        }
        if (!teto.isSleeping() && teto.getTarget() == null && !teto.isEscapingFluid()) {
            teto.setVisualAction(TetoAction.ANGRY, 60);
        }
        TetoDialogue.tell(owner, timeout ? "timeout" : "caught");
        exchange(timeout ? "timeout" : "privacy", timeout ? "talk.tetogotchi.timeout" : "talk.tetogotchi.caught");
        note("privacy");
        teto.syncToOwner(owner);
    }

    private static boolean unusedBook(ItemStack stack) {
        return stack.isOf(Items.WRITABLE_BOOK) && stack.getCount() == 1
                && stack.getOrDefault(DataComponentTypes.LORE, net.minecraft.component.type.LoreComponent.DEFAULT).lines().isEmpty()
                && !stack.contains(DataComponentTypes.CUSTOM_NAME) && !stack.contains(DataComponentTypes.CUSTOM_DATA)
                && stack.getOrDefault(DataComponentTypes.WRITABLE_BOOK_CONTENT,
                        net.minecraft.component.type.WritableBookContentComponent.DEFAULT).pages().isEmpty();
    }

    private static long dayOf(String record) {
        return Long.parseLong(record.substring(0, record.indexOf(':')));
    }

    private void nextVolume(ServerPlayerEntity owner) {
        var bag = teto.tetoInventory();
        for (int slot = TetoInventory.BACKPACK_START; slot < TetoInventory.SIZE; slot++) {
            ItemStack blank = bag.getStack(slot);
            if (!unusedBook(blank)) continue;
            // The old book stays in its slot, with its old token and frozen contents.
            pages.clear();
            exchanges.clear();
            // A conversation precedes the summary of the same day.
            while (pages.size() < LIMIT && (!pending.isEmpty() || !pendingDays.isEmpty())) {
                if (pending.isEmpty() || !pendingDays.isEmpty() && dayOf(pendingDays.getFirst()) < dayOf(pending.getFirst())) {
                    pages.add(pendingDays.removeFirst());
                } else {
                    if (exchanges.size() == EXCHANGES) break;
                    exchanges.add(pending.removeFirst());
                }
            }
            volume++;
            sealed = pages.size() == LIMIT || !pending.isEmpty() || !pendingDays.isEmpty();
            asked = false;
            bag.setStack(slot,create());
            bag.markDirty();
            return;
        }
        if (!asked && !teto.isSleeping() && !teto.isOffended() && !teto.isFrightened()
                && !teto.dialogue.busy() && owner.getEntityWorld() == teto.getEntityWorld()
                && teto.squaredDistanceTo(owner) <= 64 && teto.canSee(owner)) {
            TetoDialogue.tell(owner,"next_volume");
            asked = true;
            teto.dialogue.pause();
        }
    }

    void tick(ServerPlayerEntity owner) {
        if (token.isEmpty()) {
            if ((!teto.dialogue.personal() && !teto.solitude.active()) || teto.tetoInventory().freeBackpackSlots() == 0) return;
            note("first");
            teto.tetoInventory().insertBackpack(create());
        }
        ItemStack stack = book();
        if (!stack.isEmpty()) {
            if (missingTicks > 0) {
                privacy.returned();
                dirty = true;
                if (offended()) TetoDialogue.tell(owner, "apology");
            }
            missingTicks = 0;
            if (dirty) {
                update(stack);
                teto.tetoInventory().markDirty();
            }
            if (sealed && teto.age % 20 == 0) nextVolume(owner);
            return;
        }
        missingTicks = Math.min(1200, missingTicks + 1);
        boolean awake = !teto.isSleeping() && owner.getEntityWorld() == teto.getEntityWorld();
        boolean held = owns(owner.getMainHandStack()) || owns(owner.getOffHandStack());
        boolean seen = held && DiaryPrivacy.saw(awake, teto.canSee(owner), teto.squaredDistanceTo(owner));
        boolean present = held || ((waiting() || privacy.resolved()) && carried(owner));
        react(owner, privacy.tick(seen, present, false));
        if (privacy.resolved()) {
            if (present || !awake || teto.age % 20 != 0) return;
            ItemStack blank = teto.tetoInventory().findBackpack(TetoDiary::unusedBook);
            if (!blank.isEmpty()) {
                for (int slot = TetoInventory.BACKPACK_START; slot < TetoInventory.SIZE; slot++) {
                    if (teto.tetoInventory().getStack(slot) == blank) {
                        note("restored");
                        teto.tetoInventory().setStack(slot, create());
                        privacy.returned();
                        TetoDialogue.tell(owner, "restored");
                        break;
                    }
                }
            }
        } else if (!waiting() && missingTicks >= 60 && awake && teto.squaredDistanceTo(owner) <= 64 && teto.canSee(owner)) {
            privacy.missing(carried(owner));
            request = teto.getRandom().nextInt(1000000000) + 1;
            prompt(owner);
        }
    }

    void prompt(ServerPlayerEntity owner) {
        teto.dialogue.pause();
        owner.sendMessage(TetoDialogue.line("check").append(TetoDialogue.button(request, "inspect", teto.getId())), false);
    }

    void write(WriteView view) {
        view.putString("DiaryId", token);
        view.putInt("DiaryVolume",volume);
        view.putBoolean("DiarySealed",sealed);
        view.putBoolean("DiaryAsked",asked);
        view.putInt("DiaryPendingDays",pendingDays.size());
        for (int i=0; i<pendingDays.size(); i++) view.putString("DiaryPendingDay"+i,pendingDays.get(i));
        view.putInt("DiaryPending",pending.size());
        for (int i=0; i<pending.size(); i++) view.putString("DiaryPending"+i,pending.get(i));
        view.putInt("DiaryState", privacy.snapshot());
        if (teto.diaryBlush()) view.putBoolean("DiaryBlush", true);
        view.putInt("DiaryRequest", request);
        view.putInt("DiaryMissing", missingTicks);
        view.putString("DiaryToday", String.join(",", today));
        view.putInt("DiaryPages", pages.size());
        view.putInt("DiaryExchanges", exchanges.size());
        for (int i = 0; i < exchanges.size(); i++) view.putString("DiaryExchange" + i, exchanges.get(i));
        for (int i = 0; i < pages.size(); i++) view.putString("DiaryPage" + i, pages.get(i));
    }
    void read(ReadView view) {
        token = view.getString("DiaryId", "");
        volume = Math.clamp(view.getInt("DiaryVolume",1),1,1000000);
        sealed = view.getBoolean("DiarySealed",false);
        asked = view.getBoolean("DiaryAsked",false);
        pendingDays.clear();
        for (int i=0; i<Math.min(view.getInt("DiaryPendingDays",0),LIMIT * BACKLOG); i++) {
            String entry = view.getString("DiaryPendingDay"+i,"");
            if (entry.matches("[0-9]{1,10}:[a-z_,]{1,180}")) pendingDays.add(entry);
        }
        pending.clear();
        for (int i=0; i<Math.min(view.getInt("DiaryPending",0),EXCHANGES * BACKLOG); i++) {
            String entry = view.getString("DiaryPending"+i,"");
            if (ENTRY.matcher(entry).matches()) pending.add(entry);
        }
        privacy.restore(view.getInt("DiaryState", 0));
        teto.setDiaryBlush(privacy.offended() && view.getBoolean("DiaryBlush", false));
        request = view.getInt("DiaryRequest", 0);
        missingTicks = Math.clamp(view.getInt("DiaryMissing", 0), 0, 1200);
        today.clear();
        pages.clear();
        exchanges.clear();
        for (int i = 0; i < Math.min(view.getInt("DiaryExchanges", 0), EXCHANGES); i++) {
            String entry = view.getString("DiaryExchange" + i, "");
            if (ENTRY.matcher(entry).matches()) exchanges.add(entry);
        }
        for (String event : view.getString("DiaryToday", "").split(",", 7)) note(event);
        for (int i = 0; i < Math.min(view.getInt("DiaryPages", 0), LIMIT); i++) {
            String entry = view.getString("DiaryPage" + i, "");
            if (entry.matches("[0-9]{1,10}:[a-z_,]{1,180}")) pages.add(entry);
        }
        sealed |= pages.size() == LIMIT || !pending.isEmpty() || !pendingDays.isEmpty();
        dirty = true;
    }
}
