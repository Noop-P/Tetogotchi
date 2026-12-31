package com.tetogotchi.progression;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public enum SkillBranch {
    MINING("mining", Items.DIAMOND_PICKAXE, true, Formatting.AQUA, false),
    HUSBANDRY("husbandry", Items.EGG, true, Formatting.YELLOW, false),
    GARDENING("gardening", Items.WHEAT, true, Formatting.GREEN, false),
    COMBAT("combat", Items.IRON_SWORD, true, Formatting.RED, false),
    FRIENDSHIP("friendship", Items.GOLDEN_APPLE, true, Formatting.LIGHT_PURPLE, false),
    SONIC("sonic", Items.WIND_CHARGE, false, Formatting.DARK_AQUA, false),
    /** Secret branch: hidden from every list until the companion unlocks it. */
    ROMANCE("romance", Items.PINK_TULIP, false, Formatting.LIGHT_PURPLE, true);

    public static final int MAX_LEVEL = 10;

    private final String id;
    private final Item icon;
    private final boolean oreUpgradeable;
    private final Formatting color;
    private final boolean secret;

    SkillBranch(String id, Item icon, boolean oreUpgradeable, Formatting color, boolean secret) {
        this.id = id;
        this.icon = icon;
        this.oreUpgradeable = oreUpgradeable;
        this.color = color;
        this.secret = secret;
    }

    public boolean isSecret() {
        return secret;
    }

    public boolean isVisible(TetogotchiData data) {
        return !secret || data.isRomanceUnlocked();
    }

    /** Branches the player may see for the given snapshot; secret branches stay hidden until unlocked. */
    public static List<SkillBranch> visibleBranches(TetogotchiData data) {
        List<SkillBranch> visible = new ArrayList<>();
        for (SkillBranch branch : values()) {
            if (branch.isVisible(data)) {
                visible.add(branch);
            }
        }
        return visible;
    }

    public String id() {
        return id;
    }

    public Item icon() {
        return icon;
    }

    public boolean isOreUpgradeable() {
        return oreUpgradeable;
    }

    public Formatting color() {
        return color;
    }

    public String translationKey() {
        return "branch.tetogotchi." + id;
    }

    public String descriptionKey() {
        return "branch.tetogotchi." + id + ".desc";
    }

    public Text displayName() {
        return Text.translatable(translationKey());
    }

    /** Total XP required to reach {@code level}. Quadratic curve: level 1 = 50 XP, level 10 = 2750 XP. */
    public int xpForLevel(int level) {
        int clamped = Math.clamp(level, 0, MAX_LEVEL);
        return 25 * clamped * (clamped + 1);
    }

    public int maxXp() {
        return xpForLevel(MAX_LEVEL);
    }

    public int levelFromXp(int xp) {
        int level = 0;
        while (level < MAX_LEVEL && xp >= xpForLevel(level + 1)) {
            level++;
        }
        return level;
    }

    public int xpIntoLevel(int xp) {
        return xp - xpForLevel(levelFromXp(xp));
    }

    public int xpForNextLevel(int xp) {
        int level = levelFromXp(xp);
        if (level >= MAX_LEVEL) {
            return 0;
        }
        return xpForLevel(level + 1) - xpForLevel(level);
    }

    @Nullable
    public static SkillBranch byId(String id) {
        for (SkillBranch branch : values()) {
            if (branch.id.equals(id)) {
                return branch;
            }
        }
        return null;
    }
}
