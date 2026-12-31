package com.tetogotchi.entity;

import com.tetogotchi.network.DeparturePage;

import com.mojang.serialization.Codec;
import com.tetogotchi.Tetogotchi;
import com.tetogotchi.progression.TetogotchiData;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.Identifier;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateManager;
import net.minecraft.world.PersistentStateType;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent per-player companion registry stored in the overworld data folder.
 * Guarantees "one player = one Teto": remembers the companion UUID, last known dimension/position,
 * death-pending flag, respawn history, or the full archive of a companion who left.
 */
public final class TetoRegistryState extends PersistentState {
    private static final String DATA_NAME = "tetogotchi_companions";
    private static final Codec<TetoRegistryState> CODEC = NbtCompound.CODEC.xmap(
            TetoRegistryState::fromNbt, TetoRegistryState::toNbt);
    public static final PersistentStateType<TetoRegistryState> TYPE = new PersistentStateType<>(
            DATA_NAME, TetoRegistryState::new, CODEC, DataFixTypes.LEVEL);

    private final Map<UUID, CompanionRecord> records = new LinkedHashMap<>();

    public static TetoRegistryState get(net.minecraft.server.MinecraftServer server) {
        PersistentStateManager manager = server.getOverworld().getPersistentStateManager();
        return manager.getOrCreate(TYPE);
    }

    @Nullable
    public CompanionRecord record(UUID owner) {
        return this.records.get(owner);
    }

    public CompanionRecord getOrCreateRecord(UUID owner, RegistryKey<World> dimension, BlockPos pos) {
        CompanionRecord record = this.records.computeIfAbsent(owner, CompanionRecord::new);
        if (record.dimension == null) {
            record.dimension = dimension;
        }
        if (record.lastPos == null) {
            record.lastPos = pos.toImmutable();
        }
        return record;
    }

    public void setCompanion(UUID owner, UUID companionUuid, RegistryKey<World> dimension, BlockPos pos) {
        CompanionRecord record = this.records.computeIfAbsent(owner, CompanionRecord::new);
        if (record.hasDeparture()) return;
        boolean changed = !companionUuid.equals(record.companionUuid) || !dimension.equals(record.dimension)
                || !pos.equals(record.lastPos) || record.needsRespawn || record.progressionSnapshot != null;
        record.companionUuid = companionUuid;
        record.dimension = dimension;
        record.lastPos = pos.toImmutable();
        record.needsRespawn = false;
        record.progressionSnapshot = null;
        record.respawnSnapshot = null;
        if (changed) {
            this.markDirty();
        }
    }

    public void updatePosition(UUID owner, RegistryKey<World> dimension, BlockPos pos) {
        CompanionRecord record = this.records.get(owner);
        if (record == null || record.hasDeparture()) {
            return;
        }
        boolean changed = false;
        if (!dimension.equals(record.dimension)) {
            record.dimension = dimension;
            changed = true;
        }
        if (record.lastPos == null || !record.lastPos.equals(pos)) {
            record.lastPos = pos.toImmutable();
            changed = true;
        }
        if (changed) {
            this.markDirty();
        }
    }

    boolean blockPendingDiary(ServerPlayerEntity owner, ItemStack stack) {
        var record = records.get(owner.getUuid());
        if (record == null || !record.needsRespawn || record.respawnSnapshot == null) return false;
        var history = record.respawnSnapshot;
        if (!TetoDiary.matches(stack, history.getString("DiaryId", ""))) return false;
        var privacy = new DiaryPrivacy();
        privacy.restore(history.getInt("DiaryState", 0));
        if (!privacy.waiting()) return false;
        if (privacy.attempt() == DiaryPrivacy.Result.CAUGHT) {
            history.putInt("DiaryState", privacy.snapshot());
            markDirty();
            TetoDialogue.tell(owner, "caught");
        }
        return true;
    }

    public boolean markDead(UUID owner, TetoEntity companion) {
        if (!companion.isOwnerUuid(owner)) return false;
        CompanionRecord record = this.records.computeIfAbsent(owner, CompanionRecord::new);
        if (record.hasDeparture() || record.needsRespawn || (record.companionUuid != null
                && !record.companionUuid.equals(companion.getUuid()))) return false;
        var view = NbtWriteView.create(ErrorReporter.EMPTY);
        companion.writeRespawnData(view);
        view.putBoolean("ReturnDiary", !companion.tetoInventory().findBackpack(companion::personalBook).isEmpty());
        markDead(record, companion.progression(), view.getNbt());
        return true;
    }

    public void markDead(UUID owner, TetogotchiData progression) {
        CompanionRecord record = this.records.computeIfAbsent(owner, CompanionRecord::new);
        if (!record.hasDeparture() && !record.needsRespawn) markDead(record, progression, null);
    }

    private void markDead(CompanionRecord record, TetogotchiData progression, @Nullable NbtCompound history) {
        record.companionUuid = null;
        record.needsRespawn = true;
        record.progressionSnapshot = progression.toNbt();
        record.respawnSnapshot = history;
        this.markDirty();
    }

    private boolean registered(CompanionRecord record, TetoEntity teto) {
        return record != null && !record.departed && !record.needsRespawn && teto.isOwnerUuid(record.owner)
                && teto.getUuid().equals(record.companionUuid) && teto.bond.leaving() && !teto.isRemoved()
                && teto.getEntityWorld() instanceof ServerWorld world && world.getServer().isOnThread()
                && world.getRegistryKey().equals(record.dimension) && world.getEntity(teto.getUuid()) == teto;
    }

    boolean canRespond(TetoEntity teto) {
        var record = records.get(teto.getOwnerUuid());
        return registered(record, teto) && record.leaving && !record.canArchive() && teto.isAlive()
                && teto.progression.romanceRejected();
    }

    /** Commit on the server thread, keeping the original UUID, entity and inventory in place. */
    boolean cancelDeparture(TetoEntity teto) {
        if (!canRespond(teto) || !teto.bond.paused()) return false;
        var record = records.get(teto.getOwnerUuid());
        record.leaving = false;
        record.departureSnapshot = null;
        record.lastPos = teto.getBlockPos().toImmutable();
        markDirty();
        return true;
    }

    /** Only the registered, still present companion may replace her checkpoint. Never feed it to respawn. */
    boolean saveDeparture(TetoEntity teto) {
        var record = records.get(teto.getOwnerUuid());
        if (!registered(record, teto)) return false;
        // Keep the reservation even if a modded item fails to encode. The live entity must survive a failed save.
        record.leaving = true;
        markDirty();
        try (var errors = new ErrorReporter.Logging(Tetogotchi.LOGGER)) {
            var out = NbtWriteView.create(errors, teto.getEntityWorld().getRegistryManager());
            if (!teto.saveSelfData(out) || !errors.isEmpty()) return false;
            var snapshot = out.getNbt();
            int tick = snapshot.getInt("TetoLeaveTicks", -1);
            if (tick < 0 || tick < record.departureTick()) return false;
            record.departureSnapshot = snapshot;
            record.lastPos = teto.getBlockPos().toImmutable();
            return true;
        } catch (RuntimeException error) {
            Tetogotchi.LOGGER.error("Could not archive departing Teto {}", teto.getUuid(), error);
            return false;
        }
    }

    boolean finishDeparture(UUID owner) {
        var record = records.get(owner);
        if (record == null || !record.canArchive()) return false;
        record.leaving = false;
        record.departed = true;
        record.page = new DeparturePage(record.departureSnapshot.getBoolean("TetoCruelDeparture", false), 0);
        record.companionUuid = null;
        record.needsRespawn = false;
        record.progressionSnapshot = record.respawnSnapshot = null;
        markDirty();
        return true;
    }

    public void acknowledgeDeparture(UUID owner, DeparturePage page) {
        var record = records.get(owner);
        if (record == null || !record.departed || !page.equals(record.page) || page.equals(page.next())) return;
        record.page = page.next();
        markDirty();
    }

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        NbtList list = new NbtList();
        for (Map.Entry<UUID, CompanionRecord> entry : this.records.entrySet()) {
            CompanionRecord record = entry.getValue();
            NbtCompound tag = new NbtCompound();
            tag.put("Owner", Uuids.INT_STREAM_CODEC, entry.getKey());
            if(record.surprise!=0) tag.putInt("LastSurprise2027",record.surprise);
            if(record.surpriseReminder>0) tag.putLong("LastSurpriseReminder",record.surpriseReminder);
            if (record.companionUuid != null) {
                tag.put("Companion", Uuids.INT_STREAM_CODEC, record.companionUuid);
            }
            if (record.dimension != null && record.lastPos != null) {
                tag.putString("Dimension", record.dimension.getValue().toString());
                tag.putInt("X", record.lastPos.getX());
                tag.putInt("Y", record.lastPos.getY());
                tag.putInt("Z", record.lastPos.getZ());
            }
            tag.putBoolean("NeedsRespawn", record.needsRespawn);
            if (record.leaving) tag.putBoolean("Leaving", true);
            if (record.departed) {
                tag.putBoolean("Departed", true);
                tag.putBoolean("CruelDeparture", record.page.cruelty());
                tag.putInt("DeparturePage", record.page.index());
            }
            if (record.departureSnapshot != null) tag.put("Departure", record.departureSnapshot.copy());
            if (record.progressionSnapshot != null) {
                tag.put("Progression", record.progressionSnapshot.copy());
            }
            if (record.respawnSnapshot != null) {
                tag.put("Personal", record.respawnSnapshot.copy());
            }
            list.add(tag);
        }
        nbt.put("Records", list);
        return nbt;
    }

    private static TetoRegistryState fromNbt(NbtCompound nbt) {
        TetoRegistryState state = new TetoRegistryState();
        NbtList list = nbt.getListOrEmpty("Records");
        for (int index = 0; index < list.size(); index++) {
            NbtCompound tag = list.getCompound(index).orElse(null);
            if (tag == null) {
                continue;
            }
            UUID owner = tag.get("Owner", Uuids.INT_STREAM_CODEC).orElse(null);
            if (owner == null) {
                continue;
            }
            CompanionRecord record = new CompanionRecord(owner);
            record.surprise=Math.clamp(tag.getInt("LastSurprise2027",0),0,LastSurprise.PHOTO);
            record.surpriseReminder=Math.max(0,tag.getLong("LastSurpriseReminder",0L));
            record.companionUuid = tag.get("Companion", Uuids.INT_STREAM_CODEC).orElse(null);
            Identifier dimensionId = Identifier.tryParse(tag.getString("Dimension", ""));
            if (dimensionId != null) {
                record.dimension = RegistryKey.of(RegistryKeys.WORLD, dimensionId);
                record.lastPos = new BlockPos(tag.getInt("X", 0), tag.getInt("Y", 0), tag.getInt("Z", 0));
            }
            record.departureSnapshot = tag.getCompound("Departure").map(NbtCompound::copy).orElse(null);
            if (tag.getBoolean("Departed", false) || tag.getBoolean("Leaving", false) || record.departureSnapshot != null) {
                record.departed = tag.getBoolean("Departed", false) || record.companionUuid == null;
                record.leaving = !record.departed;
                if (record.departed) {
                    record.companionUuid = null;
                    record.page = new DeparturePage(tag.getBoolean("CruelDeparture", false), tag.getInt("DeparturePage", 0));
                }
            } else {
                record.needsRespawn = tag.getBoolean("NeedsRespawn", false);
                record.progressionSnapshot = tag.getCompound("Progression").map(NbtCompound::copy).orElse(null);
                if (record.needsRespawn) {
                    record.respawnSnapshot = tag.getCompound("Personal").map(NbtCompound::copy).orElse(null);
                }
            }
            state.records.put(owner, record);
        }
        return state;
    }

    public static final class CompanionRecord {
        final UUID owner;
        int surprise;
        long surpriseReminder;

        private CompanionRecord(UUID owner) {
            this.owner = owner;
        }

        @Nullable
        UUID companionUuid;
        @Nullable
        RegistryKey<World> dimension;
        @Nullable
        BlockPos lastPos;
        boolean needsRespawn;
        @Nullable
        NbtCompound progressionSnapshot;
        @Nullable
        private NbtCompound respawnSnapshot;
        private boolean leaving;
        private boolean departed;
        private DeparturePage page;
        DeparturePage page() { return page; }
        @Nullable
        private NbtCompound departureSnapshot;

        boolean hasDeparture() { return leaving || departed; }

        int departureTick() {
            return departureSnapshot == null ? -1 : departureSnapshot.getInt("TetoLeaveTicks", -1);
        }

        boolean canArchive() { return leaving && departureTick() >= TetoLeave.WINDOW; }

        public boolean departed() { return departed; }

        @Nullable
        public NbtCompound departureSnapshot() {
            return departureSnapshot == null ? null : departureSnapshot.copy();
        }

        @Nullable
        public UUID companionUuid() {
            return this.companionUuid;
        }

        @Nullable
        public RegistryKey<World> dimension() {
            return this.dimension;
        }

        @Nullable
        public BlockPos lastPos() {
            return this.lastPos;
        }

        public boolean needsRespawn() {
            return this.needsRespawn;
        }

        @Nullable
        public NbtCompound progressionSnapshot() {
            return this.progressionSnapshot == null ? null : this.progressionSnapshot.copy();
        }

        @Nullable
        public NbtCompound respawnSnapshot() {
            return this.respawnSnapshot == null ? null : this.respawnSnapshot.copy();
        }
    }
}
