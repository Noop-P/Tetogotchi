package com.tetogotchi.entity;

import com.tetogotchi.screen.TetoInventoryScreenHandler;

import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityEquipment;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.resource.featuretoggle.FeatureSet;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentStateManager;
import net.minecraft.world.World;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static net.minecraft.screen.slot.SlotActionType.*;

/** Fabric applies the production mixins. Stub only the world, player and companion lifecycle. */
public final class DiaryClickCheck {
    private static final UUID OWNER = UUID.randomUUID(), COMPANION = UUID.randomUUID();
    private static final int OUTSIDE = ScreenHandler.EMPTY_SPACE_SLOT_INDEX;
    private final List<String> failures = new ArrayList<>();
    private final Player player;
    private final Companion teto;
    private final DiaryPrivacy privacy;
    private final ItemStack book;
    private ScreenHandler handler;
    private int checks, mutations;

    // Avoid starting server threads, opening a save or connecting a network client in checkTeto.
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Level extends ServerWorld {
        MinecraftServer server;
        PersistentStateManager states;
        Companion teto;
        private Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public MinecraftServer getServer() { return server; }
        @Override public PersistentStateManager getPersistentStateManager() { return states; }
        @Override public Entity getEntity(UUID id) { return COMPANION.equals(id) ? teto : null; }
        @Override public Entity getEntityById(int id) { return id == 42 ? teto : null; }
        @Override public FeatureSet getEnabledFeatures() { return FeatureFlags.DEFAULT_ENABLED_FEATURES; }
    }

    private static final class Player extends ServerPlayerEntity {
        Level level;
        PlayerInventory inventory;
        int drops, messages;
        private Player() { super(null, null, null, null); }
        @Override public UUID getUuid() { return OWNER; }
        @Override public ServerWorld getEntityWorld() { return level; }
        @Override public PlayerInventory getInventory() { return inventory; }
        @Override public boolean isInCreativeMode() { return true; }
        @Override public void onEquipStack(EquipmentSlot slot, ItemStack oldStack, ItemStack newStack) { }
        @Override public ItemEntity dropItem(ItemStack stack, boolean retain) { drops++; return null; }
        @Override public void sendMessage(Text message, boolean overlay) { messages++; }
    }

    private static final class Companion extends TetoEntity {
        private boolean flushed;
        private Companion() { super(null, null); }
        @Override public boolean diaryBlush() { return flushed; }
        @Override void setDiaryBlush(boolean value) { flushed = value; }
        @Override void setShyness(int value) { shyness = Math.clamp(value, 0, 100); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isOwner(LivingEntity entity) { return OWNER.equals(entity.getUuid()); }
        @Override public boolean isSleeping() { return true; }
        @Override void addEmotion(int joy, int sadness, int offense, int anger) { }
        @Override public void syncToOwner(ServerPlayerEntity player) { }
    }

    private DiaryClickCheck() throws ReflectiveOperationException {
        var level = allocate(Level.class);
        level.server = allocate(IntegratedServer.class);
        var worlds = MinecraftServer.class.getDeclaredField("worlds");
        worlds.setAccessible(true);
        worlds.set(level.server, Map.of(World.OVERWORLD, level));
        level.states = new PersistentStateManager(Path.of("build/iteration10/diary-state"), null, null);
        var registry = new TetoRegistryState();
        registry.setCompanion(OWNER, COMPANION, World.OVERWORLD, BlockPos.ORIGIN);
        level.states.set(TetoRegistryState.TYPE, registry);
        player = allocate(Player.class);
        player.level = level;
        teto = level.teto = allocate(Companion.class);
        var inventory = TetoEntity.class.getDeclaredField("inventory");
        inventory.setAccessible(true);
        inventory.set(teto, new TetoInventory());
        var diary = TetoEntity.class.getDeclaredField("diary");
        diary.setAccessible(true);
        diary.set(teto, new TetoDiary(teto));
        var create = TetoDiary.class.getDeclaredMethod("create");
        create.setAccessible(true);
        book = (ItemStack) create.invoke(teto.diary);
        // Bootstrap initializes items without loading the world's item tags.
        var entry = book.getRegistryEntry();
        var tags = entry.getClass().getDeclaredField("tags");
        tags.setAccessible(true);
        if (tags.get(entry) == null) tags.set(entry, java.util.Set.of());
        var state = TetoDiary.class.getDeclaredField("privacy");
        state.setAccessible(true);
        privacy = (DiaryPrivacy) state.get(teto.diary);
        if (!teto.diary.owns(book) || TetoCompanionManager.loaded(player) != teto) throw new AssertionError("Diary fixture");
    }

    private void reset(boolean chest) {
        teto.setDiaryBlush(false);
        teto.setShyness(0);
        privacy.returned();
        privacy.apologize(true);
        privacy.missing(true);
        player.messages = player.drops = 0;
        player.inventory = new PlayerInventory(player, new EntityEquipment());
        handler = chest ? GenericContainerScreenHandler.createGeneric9x3(1, player.inventory)
                : new PlayerScreenHandler(player.inventory, true, player);
        player.currentScreenHandler = handler;
    }

    private void click(int slot, int button, SlotActionType action) {
        handler.onSlotClick(slot, button, action, player);
    }

    private void check(String name, boolean ok) {
        checks++;
        if (!ok) failures.add(name);
    }

    private void blocked(String name, int slot, int button, SlotActionType action) {
        var before = handler.getStacks().stream().map(ItemStack::copy).toList();
        var cursor = handler.getCursorStack().copy();
        var offhand = player.inventory.getStack(PlayerInventory.OFF_HAND_SLOT).copy();
        click(slot, button, action);
        boolean unchanged = ItemStack.areEqual(cursor, handler.getCursorStack()) && player.drops == 0
                && ItemStack.areEqual(offhand, player.inventory.getStack(PlayerInventory.OFF_HAND_SLOT));
        for (int i = 0; i < before.size(); i++) unchanged &= ItemStack.areEqual(before.get(i), handler.getSlot(i).getStack());
        if (!unchanged) mutations++;
        check(name, unchanged && privacy.waiting() && privacy.offended() && player.messages == 1
                && teto.diaryBlush() && teto.shyness >= 70);
    }

    private void exercise() {
        reset(false);
        handler = player.currentScreenHandler = new TetoInventoryScreenHandler(2, player.inventory, 42);
        player.inventory.setStack(9, book.copy());
        blocked("locked pickup in companion screen", TetoInventory.SIZE, 0, PICKUP);
        handler.setCursorStack(ItemStack.EMPTY);
        player.inventory.setStack(9, book.copy());
        for (int i = TetoInventory.BACKPACK_START; i < TetoInventory.SIZE; i++) {
            teto.inventory.setStack(i, new ItemStack(Items.APPLE));
        }
        blocked("full backpack fallback", TetoInventory.SIZE, 0, QUICK_MOVE);
        teto.inventory.setStack(TetoInventory.BACKPACK_START, ItemStack.EMPTY);
        click(TetoInventory.SIZE, 0, QUICK_MOVE);
        check("return by shift click", teto.diary.owns(teto.inventory.getStack(TetoInventory.BACKPACK_START))
                && player.inventory.getStack(9).isEmpty());
        teto.inventory.clear();
        for (boolean chest : new boolean[]{false, true}) {
            int slot = chest ? 27 : 9;
            String prefix = chest ? "chest/" : "player/";
            for (var action : List.of(PICKUP, QUICK_MOVE, THROW, CLONE, PICKUP_ALL)) {
                reset(chest);
                player.inventory.setStack(9, book.copy());
                blocked(prefix + action, slot, action == CLONE ? 2 : 0, action);
            }
            for (int key : new int[]{3, PlayerInventory.OFF_HAND_SLOT}) {
                for (boolean reverse : new boolean[]{false, true}) {
                    reset(chest);
                    var other = new ItemStack(Items.APPLE);
                    handler.getSlot(chest ? 0 : slot).setStack(reverse ? other : book.copy());
                    player.inventory.setStack(key, reverse ? book.copy() : other);
                    blocked(prefix + "swap/" + key + "/" + reverse, chest ? 0 : slot, key, SWAP);
                }
            }
        }
        reset(true);
        privacy.returned();
        privacy.missing(false);
        handler.getSlot(0).setStack(book.copy());
        blocked("from chest", 0, 1, QUICK_MOVE);
        privacy.tick(false, false, false);
        blocked("from chest next tick", 0, 1, QUICK_MOVE);
        reset(true);
        handler.setCursorStack(book.copy());
        blocked("cursor to chest", 0, 0, PICKUP);
        blocked("cursor drop", OUTSIDE, 1, PICKUP);
        reset(true);
        handler.setCursorStack(book.copy());
        handler.getSlot(2).setStack(book.copy());
        blocked("collect from other slot", 0, 0, PICKUP_ALL);
        reset(true);
        handler.setCursorStack(book.copy());
        blocked("drag start", OUTSIDE, 0, QUICK_CRAFT);
        blocked("drag add", 0, 1, QUICK_CRAFT);
        blocked("drag finish", OUTSIDE, 2, QUICK_CRAFT);
        reset(true);
        handler.setCursorStack(new ItemStack(Items.APPLE, 2));
        handler.getSlot(2).setStack(book.copy());
        click(OUTSIDE, 0, QUICK_CRAFT);
        click(0, 1, QUICK_CRAFT);
        blocked("drag over diary", 2, 1, QUICK_CRAFT);
        blocked("cancel pending drag", OUTSIDE, 2, QUICK_CRAFT);

        reset(true);
        player.inventory.setStack(9, book.copy());
        player.inventory.setStack(10, new ItemStack(Items.APPLE, 4));
        click(28, 0, QUICK_MOVE);
        check("ordinary shift click", handler.getSlot(0).getStack().getCount() == 4 && !privacy.offended());
        click(0, 0, PICKUP);
        click(OUTSIDE, 0, QUICK_CRAFT);
        click(1, 1, QUICK_CRAFT);
        click(2, 1, QUICK_CRAFT);
        click(OUTSIDE, 2, QUICK_CRAFT);
        check("ordinary drag", handler.getSlot(1).getStack().getCount() == 2 && handler.getSlot(2).getStack().getCount() == 2
                && handler.getCursorStack().isEmpty() && !privacy.offended());
        click(1, 0, PICKUP);
        click(0, 0, PICKUP_ALL);
        check("ordinary collect", handler.getCursorStack().getCount() == 4 && !privacy.offended());
        reset(false);
        var other = book.copy();
        other.remove(DataComponentTypes.CUSTOM_DATA);
        player.inventory.setStack(9, other.copy());
        click(9, 0, PICKUP);
        check("other written book", ItemStack.areEqual(handler.getCursorStack(), other) && !privacy.offended());
        reset(false);
        privacy.returned();
        player.inventory.setStack(9, book.copy());
        click(9, 0, PICKUP);
        check("unlocked", teto.diary.owns(handler.getCursorStack()) && !privacy.offended());
        reset(true);
        player.inventory.setStack(9, book.copy());
        handler.getSlot(0).setStack(new ItemStack(Items.APPLE));
        click(0, 3, SWAP);
        check("ordinary swap", player.inventory.getStack(3).isOf(Items.APPLE) && !privacy.offended());
        click(57, 2, CLONE);
        check("ordinary clone", handler.getCursorStack().isOf(Items.APPLE) && !privacy.offended());
        handler.setCursorStack(ItemStack.EMPTY);
        click(57, 1, THROW);
        check("ordinary throw", player.drops == 1 && player.inventory.getStack(3).isEmpty() && !privacy.offended());
        reset(true);
        player.inventory.setStack(9, book.copy());
        var state = TetoRegistryState.get(player.level.server);
        var dying = new TetoEntity(net.minecraft.entity.EntityType.WOLF, null);
        dying.setOwnerUuid(OWNER);
        state.setCompanion(OWNER, dying.getUuid(), World.OVERWORLD, BlockPos.ORIGIN);
        var out = net.minecraft.storage.NbtWriteView.create(net.minecraft.util.ErrorReporter.EMPTY);
        teto.diary.write(out);
        dying.diary.read(net.minecraft.storage.NbtReadView.create(net.minecraft.util.ErrorReporter.EMPTY,
                net.minecraft.registry.DynamicRegistryManager.EMPTY, out.getNbt()));
        if (!state.markDead(OWNER, dying)) throw new AssertionError("death fixture");
        click(27, 0, QUICK_MOVE);
        click(27, 0, QUICK_MOVE);
        var revived = new TetoEntity(net.minecraft.entity.EntityType.WOLF, null);
        revived.setOwnerUuid(OWNER);
        TetoCompanionManager.restorePendingProgression(revived, state.record(OWNER));
        check("locked during death", revived.diary.waiting() && revived.diary.offended() && player.messages == 1
                && revived.diary.owns(player.inventory.getStack(9)));
    }

    public static void run() throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var test = new DiaryClickCheck();
        test.exercise();
        System.out.println("DiaryClickCheck: " + test.checks + " checks, failures=" + test.failures.size()
                + ", forbidden mutations=" + test.mutations);
        if (!test.failures.isEmpty()) throw new AssertionError(test.failures);
    }
}
