package com.tetogotchi.progression;

import net.minecraft.util.Identifier;

import java.util.List;
import java.util.Map;

public record ProgressNode(
        String id,
        SkillBranch branch,
        double x,
        double y,
        List<String> requires,
        StatType missionType,
        int missionTarget,
        Map<SkillBranch, Integer> xpRewards,
        Map<Identifier, Integer> itemRewards,
        List<String> unlocks
) {
    public String nameKey() {
        return "node.tetogotchi." + id + ".name";
    }

    public String descriptionKey() {
        return "node.tetogotchi." + id + ".desc";
    }

    public String missionKey() {
        return "node.tetogotchi." + id + ".mission";
    }
}
