package com.tetogotchi.progression;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable progression definition loaded from {@code data/tetogotchi/progression/tree.json}.
 * The server validates every claim against this definition; the client only renders it.
 */
public final class ProgressTree {
    private static final Gson GSON = new Gson();
    private static final String RESOURCE = "/data/tetogotchi/progression/tree.json";
    private static final Set<String> ALLOWED_UNLOCKS = Set.of(TetogotchiData.UNLOCK_SONIC_TIER_1, TetogotchiData.UNLOCK_SONIC_TIER_2,
            TetogotchiData.UNLOCK_DOUBLE_JUMP, TetogotchiData.UNLOCK_HYPER_JUMP, TetogotchiData.UNLOCK_FLIGHT,
            TetogotchiData.UNLOCK_ROMANCE, TetogotchiData.UNLOCK_WEDDING, TetogotchiData.UNLOCK_JUDGEMENT_CUT);
    private static volatile ProgressTree instance;

    private final Map<String, ProgressNode> nodes;
    private final Map<SkillBranch, List<ProgressNode>> byBranch;

    private ProgressTree(Map<String, ProgressNode> nodes) {
        this.nodes = Collections.unmodifiableMap(nodes);
        EnumMap<SkillBranch, List<ProgressNode>> grouped = new EnumMap<>(SkillBranch.class);
        for (SkillBranch branch : SkillBranch.values()) {
            grouped.put(branch, new ArrayList<>());
        }
        for (ProgressNode node : nodes.values()) {
            grouped.get(node.branch()).add(node);
        }
        EnumMap<SkillBranch, List<ProgressNode>> frozen = new EnumMap<>(SkillBranch.class);
        for (Map.Entry<SkillBranch, List<ProgressNode>> entry : grouped.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.byBranch = frozen;
    }

    public static ProgressTree get() {
        ProgressTree current = instance;
        if (current == null) {
            synchronized (ProgressTree.class) {
                current = instance;
                if (current == null) {
                    current = load();
                    instance = current;
                }
            }
        }
        return current;
    }

    private static ProgressTree load() {
        InputStream stream = ProgressTree.class.getResourceAsStream(RESOURCE);
        if (stream == null) {
            throw new IllegalStateException("Missing progression tree resource: " + RESOURCE);
        }
        TreeFile file;
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            file = GSON.fromJson(reader, TreeFile.class);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read progression tree", exception);
        }
        if (file == null || file.nodes == null || file.nodes.isEmpty()) {
            throw new IllegalStateException("Progression tree has no nodes");
        }

        Map<String, ProgressNode> parsed = new LinkedHashMap<>();
        for (NodeDto dto : file.nodes) {
            ProgressNode node = parseNode(dto);
            if (parsed.put(node.id(), node) != null) {
                throw new IllegalStateException("Duplicate progression node id: " + node.id());
            }
        }
        for (ProgressNode node : parsed.values()) {
            for (String requirement : node.requires()) {
                if (!parsed.containsKey(requirement)) {
                    throw new IllegalStateException("Node " + node.id() + " requires unknown node " + requirement);
                }
                if (requirement.equals(node.id())) {
                    throw new IllegalStateException("Node " + node.id() + " requires itself");
                }
            }
        }
        return new ProgressTree(parsed);
    }

    private static ProgressNode parseNode(NodeDto dto) {
        if (dto == null || dto.id == null || !dto.id.matches("[a-z0-9_]+")) {
            throw new JsonParseException("Invalid progression node id");
        }
        SkillBranch branch = SkillBranch.byId(dto.branch);
        if (branch == null) {
            throw new JsonParseException("Unknown branch '" + dto.branch + "' in node " + dto.id);
        }
        if (dto.mission == null) {
            throw new JsonParseException("Missing mission in node " + dto.id);
        }
        StatType missionType = StatType.byId(dto.mission.type);
        if (missionType == null || dto.mission.target <= 0) {
            throw new JsonParseException("Invalid mission in node " + dto.id);
        }
        if (!Double.isFinite(dto.x) || !Double.isFinite(dto.y)) {
            throw new JsonParseException("Invalid coordinates in node " + dto.id);
        }

        List<String> requires = dto.requires == null ? List.of() : List.copyOf(new LinkedHashSet<>(dto.requires));
        EnumMap<SkillBranch, Integer> xpRewards = new EnumMap<>(SkillBranch.class);
        Map<Identifier, Integer> itemRewards = new LinkedHashMap<>();
        List<String> unlocks = dto.rewards == null || dto.rewards.unlocks == null ? List.of() : List.copyOf(dto.rewards.unlocks);
        if (dto.rewards != null) {
            if (dto.rewards.xp != null) {
                for (Map.Entry<String, Integer> entry : dto.rewards.xp.entrySet()) {
                    SkillBranch rewardBranch = SkillBranch.byId(entry.getKey());
                    if (rewardBranch == null || entry.getValue() == null || entry.getValue() <= 0) {
                        throw new JsonParseException("Invalid XP reward in node " + dto.id);
                    }
                    xpRewards.put(rewardBranch, entry.getValue());
                }
            }
            if (dto.rewards.items != null) {
                for (Map.Entry<String, Integer> entry : dto.rewards.items.entrySet()) {
                    Identifier itemId = Identifier.tryParse(entry.getKey());
                    if (itemId == null || entry.getValue() == null || entry.getValue() <= 0 || entry.getValue() > 64) {
                        throw new JsonParseException("Invalid item reward in node " + dto.id);
                    }
                    itemRewards.put(itemId, entry.getValue());
                }
            }
            for (String unlock : unlocks) {
                if (!ALLOWED_UNLOCKS.contains(unlock)) {
                    throw new JsonParseException("Unknown unlock '" + unlock + "' in node " + dto.id);
                }
            }
        }
        return new ProgressNode(dto.id, branch, dto.x, dto.y, requires, missionType, dto.mission.target,
                Collections.unmodifiableMap(xpRewards), Collections.unmodifiableMap(itemRewards), unlocks);
    }

    public ProgressNode node(String id) {
        return nodes.get(id);
    }

    public Map<String, ProgressNode> nodes() {
        return nodes;
    }

    public List<ProgressNode> nodesForBranch(SkillBranch branch) {
        return byBranch.getOrDefault(branch, List.of());
    }

    public boolean requirementsMet(TetogotchiData data, ProgressNode node) {
        for (String requirement : node.requires()) {
            if (!data.isCompleted(requirement)) {
                return false;
            }
        }
        return true;
    }

    public boolean isAvailable(TetogotchiData data, ProgressNode node) {
        if (node.branch().isSecret() && !data.isRomanceUnlocked()) {
            return false;
        }
        return !data.isCompleted(node.id()) && !data.isReady(node.id()) && requirementsMet(data, node)
                && (node.missionType() != StatType.WEDDING_PLANS || data.isMarried());
    }

    public boolean isClaimable(TetogotchiData data, ProgressNode node) {
        return data.isReady(node.id());
    }

    public int progress(TetogotchiData data, ProgressNode node) {
        return data.isCompleted(node.id()) || data.isReady(node.id()) ? node.missionTarget()
                : Math.min(data.getStat(node.missionType()), node.missionTarget());
    }

    private static final class TreeFile {
        List<NodeDto> nodes;
    }

    private static final class NodeDto {
        String id;
        String branch;
        double x;
        double y;
        List<String> requires;
        MissionDto mission;
        RewardsDto rewards;
    }

    private static final class MissionDto {
        String type;
        int target;
    }

    private static final class RewardsDto {
        Map<String, Integer> xp;
        Map<String, Integer> items;
        List<String> unlocks;
    }
}
