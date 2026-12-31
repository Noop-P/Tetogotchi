package com.tetogotchi.progression;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * All companion progression lives on the server and is persisted in the entity NBT.
 * The client only ever receives a serialized snapshot for rendering.
 */
public final class TetogotchiData {
    public static final String UNLOCK_SONIC_TIER_1 = "sonic_tier_1";
    public static final String UNLOCK_SONIC_TIER_2 = "sonic_tier_2";
    public static final String UNLOCK_DOUBLE_JUMP = "double_jump";
    public static final String UNLOCK_HYPER_JUMP = "hyper_jump";
    public static final String UNLOCK_FLIGHT = "flight";
    public static final String UNLOCK_JUDGEMENT_CUT = "judgement_cut";
    public static final String UNLOCK_ROMANCE = "romance_unlocked";
    private static final String REJECTED = "proposal_declined";
    private static final String DEEP_BOND = "deep_bond";
    public static final String UNLOCK_WEDDING = "wedding";
    public static final String ROMANCE_READY_NODE = "romance_home";
    public static final String ROMANCE_WEDDING_NODE = "romance_wedding";

    private final EnumMap<SkillBranch, Integer> xp = new EnumMap<>(SkillBranch.class);
    private final EnumMap<StatType, Integer> stats = new EnumMap<>(StatType.class);
    private final Set<String> completedNodes = new LinkedHashSet<>();
    /** Nodes whose mission is done and whose companion reward was already granted automatically. */
    private final Set<String> readyNodes = new LinkedHashSet<>();
    private final Set<String> unlocks = new LinkedHashSet<>();
    private boolean levelUpPending;

    public TetogotchiData() {
        for (SkillBranch branch : SkillBranch.values()) {
            xp.put(branch, 0);
        }
        for (StatType type : StatType.values()) {
            stats.put(type, 0);
        }
    }

    public int getXp(SkillBranch branch) {
        return xp.getOrDefault(branch, 0);
    }

    public int getLevel(SkillBranch branch) {
        return branch.levelFromXp(getXp(branch));
    }

    public boolean addSkillXp(SkillBranch branch, int amount) {
        if (amount <= 0 || branch == SkillBranch.ROMANCE && romanceRejected()) {
            return false;
        }
        int before = getXp(branch);
        int after = (int) Math.min(branch.maxXp(), (long) before + amount);
        xp.put(branch, after);
        boolean leveled = branch.levelFromXp(after) > branch.levelFromXp(before);
        levelUpPending |= leveled;
        return leveled;
    }

    /** Multiple rewards in a single server tick share one reaction. Loading XP stays silent. */
    public boolean consumeLevelUp() {
        boolean pending = levelUpPending;
        levelUpPending = false;
        return pending;
    }

    public void setSkillXp(SkillBranch branch, int value) {
        xp.put(branch, Math.clamp(value, 0, branch.maxXp()));
    }

    public int getStat(StatType type) {
        return stats.getOrDefault(type, 0);
    }

    public void addStat(StatType type, int amount) {
        if (amount <= 0) {
            return;
        }
        long next = (long) getStat(type) + amount;
        stats.put(type, (int) Math.min(1_000_000L, next));
    }

    public void setStat(StatType type, int value) {
        stats.put(type, Math.clamp(value, 0, 1_000_000));
    }

    /** Makes the persisted snapshot authoritative before re-applying it (entity reload / /data modify). */
    public void resetForLoad() {
        levelUpPending = false;
        for (SkillBranch branch : SkillBranch.values()) {
            xp.put(branch, 0);
        }
        for (StatType type : StatType.values()) {
            stats.put(type, 0);
        }
        completedNodes.clear();
        readyNodes.clear();
        unlocks.clear();
    }

    public boolean isCompleted(String nodeId) {
        return completedNodes.contains(nodeId);
    }

    public boolean complete(String nodeId) {
        this.readyNodes.remove(nodeId);
        return completedNodes.add(nodeId);
    }

    public boolean isReady(String nodeId) {
        return this.readyNodes.contains(nodeId);
    }

    public boolean markReady(String nodeId) {
        return !this.isCompleted(nodeId) && this.readyNodes.add(nodeId);
    }

    public boolean hasUnlock(String unlock) {
        return unlocks.contains(unlock);
    }

    public void addUnlock(String unlock) {
        if (romanceRejected() && (UNLOCK_ROMANCE.equals(unlock) || UNLOCK_WEDDING.equals(unlock))) return;
        unlocks.add(unlock);
    }

    public Set<String> completedNodes() {
        return Set.copyOf(completedNodes);
    }

    public Set<String> readyNodes() {
        return java.util.Collections.unmodifiableSet(new LinkedHashSet<>(readyNodes));
    }

    public Set<String> unlocks() {
        return Set.copyOf(unlocks);
    }

    public boolean isRomanceUnlocked() {
        return hasUnlock(UNLOCK_ROMANCE) && !romanceRejected();
    }

    public boolean romanceRejected() { return hasUnlock(REJECTED) && !isMarried(); }

    public boolean hasDeepBond() { return hasUnlock(DEEP_BOND); }

    /** Keep partial friendship XP. Completing the first bloom directly skips its reward and stats. */
    public boolean deepenBond() {
        if (romanceRejected() || !unlocks.add(DEEP_BOND)) return false;
        SkillBranch friends = SkillBranch.FRIENDSHIP;
        int level = getLevel(friends);
        addSkillXp(friends, friends.xpForLevel(level + 2) - friends.xpForLevel(level));
        addUnlock(UNLOCK_ROMANCE);
        addSkillXp(SkillBranch.ROMANCE, SkillBranch.ROMANCE.xpForLevel(2) - getXp(SkillBranch.ROMANCE));
        complete("romance_first_bloom");
        return true;
    }

    public void declineProposal() {
        if (!isWeddingReady()) return;
        unlocks.remove(UNLOCK_ROMANCE);
        unlocks.add(REJECTED);
        readyNodes.removeIf(id -> id.startsWith("romance_"));
        setSkillXp(SkillBranch.ROMANCE, 0);
    }

    /** A reconciliation restores earned XP. It never signs the old letter or issues rewards again. */
    public void reconcile(int friendship, int romance) {
        if (!romanceRejected()) return;
        unlocks.remove(REJECTED);
        unlocks.add(UNLOCK_ROMANCE);
        setSkillXp(SkillBranch.FRIENDSHIP, Math.max(friendship, getXp(SkillBranch.FRIENDSHIP)));
        setSkillXp(SkillBranch.ROMANCE, romance);
    }

    public boolean isMarried() {
        return hasUnlock(UNLOCK_WEDDING);
    }

    /** True once the relationship and the "build a home" milestone are complete, before the wedding is signed. */
    public boolean isWeddingReady() {
        return isRomanceUnlocked() && isCompleted(ROMANCE_READY_NODE) && !isMarried();
    }

    public boolean hasDoubleJump() {
        return hasUnlock(UNLOCK_DOUBLE_JUMP);
    }

    public boolean hasHyperJump() {
        return hasUnlock(UNLOCK_HYPER_JUMP);
    }

    public boolean hasJudgementCut() {
        return hasUnlock(UNLOCK_JUDGEMENT_CUT) || isReady("combat_legend") || isCompleted("combat_legend");
    }

    public boolean hasFlight() {
        return hasUnlock(UNLOCK_FLIGHT);
    }

    /** 0 = locked, 1 = Mach 1 sonic dash, 2 = stylized Mach 2 boost. */
    public int sonicTier() {
        if (hasUnlock(UNLOCK_SONIC_TIER_2)) {
            return 2;
        }
        if (hasUnlock(UNLOCK_SONIC_TIER_1)) {
            return 1;
        }
        return 0;
    }

    public void setSonicTier(int tier) {
        if (tier >= 1) {
            unlocks.add(UNLOCK_SONIC_TIER_1);
        }
        if (tier >= 2) {
            unlocks.add(UNLOCK_SONIC_TIER_2);
        }
        if (tier <= 0) {
            unlocks.remove(UNLOCK_SONIC_TIER_1);
            unlocks.remove(UNLOCK_SONIC_TIER_2);
        }
        if (tier == 1) {
            unlocks.remove(UNLOCK_SONIC_TIER_2);
        }
    }

    public NbtCompound toNbt() {
        NbtCompound root = new NbtCompound();

        NbtCompound skillsTag = new NbtCompound();
        for (Map.Entry<SkillBranch, Integer> entry : xp.entrySet()) {
            skillsTag.putInt(entry.getKey().id(), entry.getValue());
        }
        root.put("Skills", skillsTag);

        NbtCompound statsTag = new NbtCompound();
        for (Map.Entry<StatType, Integer> entry : stats.entrySet()) {
            statsTag.putInt(entry.getKey().id(), entry.getValue());
        }
        root.put("Stats", statsTag);

        NbtList completedTag = new NbtList();
        for (String node : completedNodes) {
            completedTag.add(NbtString.of(node));
        }
        root.put("Completed", completedTag);

        NbtList readyTag = new NbtList();
        for (String node : readyNodes) {
            readyTag.add(NbtString.of(node));
        }
        root.put("Ready", readyTag);

        NbtList unlocksTag = new NbtList();
        for (String unlock : unlocks) {
            unlocksTag.add(NbtString.of(unlock));
        }
        root.put("Unlocks", unlocksTag);
        return root;
    }

    public static TetogotchiData fromNbt(NbtCompound root) {
        TetogotchiData data = new TetogotchiData();
        NbtCompound skillsTag = root.getCompoundOrEmpty("Skills");
        for (String key : skillsTag.getKeys()) {
            SkillBranch branch = SkillBranch.byId(key);
            if (branch != null) {
                data.setSkillXp(branch, skillsTag.getInt(key, 0));
            }
        }
        NbtCompound statsTag = root.getCompoundOrEmpty("Stats");
        for (String key : statsTag.getKeys()) {
            StatType type = StatType.byId(key);
            if (type != null) {
                int value = Math.clamp(statsTag.getInt(key, 0), 0, 1_000_000);
                data.stats.put(type, value);
            }
        }
        NbtList completedTag = root.getListOrEmpty("Completed");
        for (int index = 0; index < completedTag.size(); index++) {
            completedTag.getString(index).ifPresent(data.completedNodes::add);
        }
        NbtList readyTag = root.getListOrEmpty("Ready");
        for (int index = 0; index < readyTag.size(); index++) {
            readyTag.getString(index).ifPresent(node -> {
                if (!data.completedNodes.contains(node)) {
                    data.readyNodes.add(node);
                }
            });
        }
        NbtList unlocksTag = root.getListOrEmpty("Unlocks");
        for (int index = 0; index < unlocksTag.size(); index++) {
            unlocksTag.getString(index).ifPresent(data.unlocks::add);
        }
        // Companion rewards are issued as soon as the node is ready, even in pre-Cut saves.
        if (data.hasJudgementCut()) data.addUnlock(UNLOCK_JUDGEMENT_CUT);
        // Old dev grants could leave unsigned wedding progress. Preserve existing marriages.
        if (!data.isMarried()) {
            data.stats.remove(StatType.WEDDING_PLANS);
            data.readyNodes.remove(ROMANCE_WEDDING_NODE);
            data.completedNodes.remove(ROMANCE_WEDDING_NODE);
        }
        return data;
    }
}
