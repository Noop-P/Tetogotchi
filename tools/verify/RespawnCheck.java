package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Exercise death and restore across a persistent-state codec round trip. */
public final class RespawnCheck {
    private static TetoEntity companion(UUID owner) {
        // The probe has no world. Use vanilla tameable attributes for the real Teto subsystems.
        TetoEntity teto = new TetoEntity(EntityType.WOLF, null);
        teto.setOwnerUuid(owner);
        return teto;
    }

    private static TetoRegistryState reload(TetoRegistryState state) {
        var codec = TetoRegistryState.TYPE.codec();
        var saved = codec.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
        return codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    private static NbtCompound history(TetoEntity teto) {
        var out = NbtWriteView.create(ErrorReporter.EMPTY);
        teto.writeRespawnData(out);
        return out.getNbt();
    }

    private static void expect(boolean condition, String scenario) {
        if (!condition) throw new AssertionError("Respawn: " + scenario);
    }

    public static void run() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        UUID owner = UUID.randomUUID();
        var state = new TetoRegistryState();
        var old = companion(owner);
        state.setCompanion(owner, old.getUuid(), World.OVERWORLD, BlockPos.ORIGIN);
        var data = old.progression();
        data.setSkillXp(SkillBranch.FRIENDSHIP, 730);
        data.setStat(StatType.ROMANCE_HOME, 1);
        data.complete(TetogotchiData.ROMANCE_READY_NODE);
        data.complete(TetogotchiData.ROMANCE_WEDDING_NODE);
        data.markReady("combat_stance");
        data.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        data.addUnlock(TetogotchiData.UNLOCK_WEDDING);
        data.setSonicTier(2);
        var lock = new DiaryPrivacy();
        lock.missing(true);
        lock.attempt();
        var talk = new Conversation();
        int id = talk.ask(Conversation.Topic.GARDEN);
        talk.answer(true, id, "later");
        for (int i = 0; i < 599; i++) talk.tick(true);
        var seed = new NbtCompound();
        seed.putString("DiaryId", UUID.randomUUID().toString());
        seed.putInt("DiaryState", lock.snapshot());
        seed.putInt("DiaryRequest", 51);
        seed.putInt("DiaryMissing", 83);
        seed.putString("DiaryToday", "flower");
        seed.putInt("DiaryPages", 1);
        seed.putString("DiaryPage0", "7:wedding,slept");
        seed.putString("Conversation", talk.snapshot());
        seed.putString("TetoReply_garden", "kept");
        seed.putString("TetoReply_mine", "no");
        seed.putString("TetoReply_heart_25", "yes");
        var place = net.minecraft.util.math.GlobalPos.create(World.OVERWORLD, new BlockPos(-45, 72, 14));
        seed.put("TetoFavoriteSpot", net.minecraft.util.math.GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, place).getOrThrow());
        seed.put("TetoHome", net.minecraft.util.math.GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, place).getOrThrow());
        seed.put("TetoRoom", net.minecraft.util.math.GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE,
                net.minecraft.util.math.GlobalPos.create(World.OVERWORLD, place.pos().east())).getOrThrow());
        seed.putBoolean("TetoRoomAsked", true);
        seed.putString("Experience0", "wedding");
        seed.putInt("ExperienceLeft0", 321);
        seed.putLong("TetoLastSleep", 168000L);
        seed.putString("TetoMood", "GARDEN");
        seed.putString("TetoPromise", "hug");
        seed.putInt("TetoPromiseAge", 54);
        seed.putString("TetoMemory", "flower");
        seed.putInt("TetoMemoryAge", 61);
        seed.putInt("TetoDaysTogether", 7);
        seed.putInt("TetoTogetherTicks", 534);
        old.age = 120;
        old.readRespawnData(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, seed));
        old.tetoInventory().setStack(TetoInventory.BACKPACK_START, new ItemStack(Items.DIAMOND));
        var book = new ItemStack(Items.WRITTEN_BOOK);
        var marker = new NbtCompound();
        marker.putString("TetogotchiJournal", seed.getString("DiaryId", ""));
        book.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(marker));

        expect(!state.markDead(owner, companion(owner)), "duplicate replaced living companion");
        expect(state.markDead(owner, old), "registered death rejected");
        state = reload(state);
        expect(!state.markDead(owner, companion(owner)), "second death overwrote pending data");
        var foreign = companion(UUID.randomUUID());
        TetoCompanionManager.restorePendingProgression(foreign, state.record(owner));
        expect(!foreign.progression().isMarried() && !foreign.diary.owns(book), "history leaked to another owner");
        var fresh = companion(owner);
        TetoCompanionManager.restorePendingProgression(fresh, state.record(owner));
        var actual = history(fresh);
        List<String> lost = new ArrayList<>();
        for (String key : seed.getKeys()) if (!seed.get(key).equals(actual.get(key))) lost.add(key);
        var restored = fresh.progression();
        if (!restored.isMarried() || restored.getStat(StatType.ROMANCE_HOME) != 1) lost.add("marriage/home");
        if (!restored.completedNodes().equals(data.completedNodes()) || !restored.isReady("combat_stance")) lost.add("milestones");
        if (restored.getXp(SkillBranch.FRIENDSHIP) != 730 || restored.sonicTier() != 2) lost.add("progression");
        var reminder = Conversation.restore(actual.getString("Conversation", ""));
        if (reminder.tick(true) != Conversation.Topic.GARDEN || !reminder.repeated() || reminder.id() == id) lost.add("Later");
        System.out.println("Respawn: " + lost.size() + "/" + (seed.getKeys().size() + 4) + " lost: " + lost);
        if (!lost.isEmpty()) throw new AssertionError("Lost respawn state: " + lost);
        expect(fresh.diary.owns(book) && fresh.diary.waiting() && fresh.diary.offended(), "book ID or lock changed");
        expect(fresh.tetoInventory().isEmpty() && fresh.isAlive(), "copied inventory or death state");
        state.setCompanion(owner, fresh.getUuid(), World.NETHER, BlockPos.ORIGIN);
        var active = reload(state).record(owner);
        expect(!active.needsRespawn() && fresh.getUuid().equals(active.companionUuid())
                && active.progressionSnapshot() == null && active.respawnSnapshot() == null, "snapshot not consumed");
        var legacy = new TetoRegistryState();
        legacy.markDead(owner, data);
        var migrated = companion(owner);
        TetoCompanionManager.restorePendingProgression(migrated, reload(legacy).record(owner));
        expect(migrated.progression().isMarried() && migrated.progression().sonicTier() == 2
                && !migrated.diary.waiting(), "legacy progression-only record");
        var atHome = companion(owner);
        seed.putInt("DiaryState", 0);
        seed.putInt("DiaryMissing", 0);
        atHome.readRespawnData(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, seed));
        atHome.inventory.setStack(TetoInventory.BACKPACK_START, book.copy());
        state.setCompanion(owner, atHome.getUuid(), World.OVERWORLD, BlockPos.ORIGIN);
        expect(state.markDead(owner, atHome), "death with diary");
        var back = companion(owner);
        TetoCompanionManager.restorePendingProgression(back, reload(state).record(owner));
        expect(back.diary.owns(back.inventory.getStack(TetoInventory.BACKPACK_START)) && !back.diary.waiting(),
                "personal book missing after death");
        System.out.println("Respawn: duplicate deaths, owner, diary, inventory, consumption and legacy OK");
    }
}
