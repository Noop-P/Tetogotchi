package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Server-to-client progression snapshot, sent only to the owner for rendering the two GUIs. */
public record SyncTetoDataPayload(
        int entityId,
        String companionName,
        Map<SkillBranch, Integer> skillXp,
        Map<StatType, Integer> stats,
        Set<String> completedNodes,
        Set<String> readyNodes,
        Set<String> unlocks,
        int hunger,
        int sonicTier
) implements CustomPayload {
    public static final Id<SyncTetoDataPayload> ID = new CustomPayload.Id<>(Tetogotchi.id("sync_data"));
    public static final PacketCodec<RegistryByteBuf, SyncTetoDataPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, SyncTetoDataPayload::entityId,
            PacketCodecs.STRING, SyncTetoDataPayload::companionName,
            PacketCodecs.NBT_COMPOUND, SyncTetoDataPayload::toNbt,
            (entityId, name, nbt) -> fromNbt(entityId, name, nbt)
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private NbtCompound toNbt() {
        NbtCompound root = new NbtCompound();
        NbtCompound xpTag = new NbtCompound();
        this.skillXp.forEach((branch, xp) -> xpTag.putInt(branch.id(), xp));
        root.put("SkillXp", xpTag);
        NbtCompound statTag = new NbtCompound();
        this.stats.forEach((type, count) -> statTag.putInt(type.id(), count));
        root.put("Stats", statTag);
        NbtList completed = new NbtList();
        this.completedNodes.forEach(node -> completed.add(NbtString.of(node)));
        root.put("Completed", completed);
        NbtList ready = new NbtList();
        this.readyNodes.forEach(node -> ready.add(NbtString.of(node)));
        root.put("Ready", ready);
        NbtList unlockList = new NbtList();
        this.unlocks.forEach(unlock -> unlockList.add(NbtString.of(unlock)));
        root.put("Unlocks", unlockList);
        root.putInt("Hunger", this.hunger);
        root.putInt("SonicTier", this.sonicTier);
        return root;
    }

    private static SyncTetoDataPayload fromNbt(int entityId, String name, NbtCompound root) {
        EnumMap<SkillBranch, Integer> xp = new EnumMap<>(SkillBranch.class);
        for (SkillBranch branch : SkillBranch.values()) {
            xp.put(branch, 0);
        }
        NbtCompound xpTag = root.getCompoundOrEmpty("SkillXp");
        for (SkillBranch branch : SkillBranch.values()) {
            xp.put(branch, Math.max(0, xpTag.getInt(branch.id(), 0)));
        }
        EnumMap<StatType, Integer> stats = new EnumMap<>(StatType.class);
        for (StatType type : StatType.values()) {
            stats.put(type, 0);
        }
        NbtCompound statTag = root.getCompoundOrEmpty("Stats");
        for (StatType type : StatType.values()) {
            stats.put(type, Math.max(0, statTag.getInt(type.id(), 0)));
        }
        Set<String> completed = new LinkedHashSet<>();
        NbtList completedList = root.getListOrEmpty("Completed");
        for (int index = 0; index < completedList.size(); index++) {
            completedList.getString(index).ifPresent(completed::add);
        }
        Set<String> ready = new LinkedHashSet<>();
        NbtList readyList = root.getListOrEmpty("Ready");
        for (int index = 0; index < readyList.size(); index++) {
            readyList.getString(index).ifPresent(ready::add);
        }
        Set<String> unlocks = new LinkedHashSet<>();
        NbtList unlockList = root.getListOrEmpty("Unlocks");
        for (int index = 0; index < unlockList.size(); index++) {
            unlockList.getString(index).ifPresent(unlocks::add);
        }
        return new SyncTetoDataPayload(entityId, name, xp, stats, completed, ready, unlocks,
                Math.clamp(root.getInt("Hunger", 0), 0, TetoEntity.MAX_HUNGER), Math.clamp(root.getInt("SonicTier", 0), 0, 2));
    }
}
