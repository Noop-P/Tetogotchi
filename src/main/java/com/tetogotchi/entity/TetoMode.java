package com.tetogotchi.entity;

import net.minecraft.text.Text;

public enum TetoMode {
    FOLLOW("follow"),
    STAY("stay"),
    WANDER("wander");

    private static final TetoMode[] MODES=values();
    private final String id;

    TetoMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "mode.tetogotchi." + id;
    }

    public Text displayName() {
        return Text.translatable(translationKey());
    }

    /**
     * Mode key cycle: FOLLOW and WANDER only. STAY is an explicit rare command (Stop) and is never
     * entered by accident while cycling modes.
     */
    public TetoMode next() {
        return this == WANDER ? FOLLOW : WANDER;
    }

    public static TetoMode byOrdinal(int ordinal) {
        if (ordinal < 0 || ordinal >= MODES.length) {
            return FOLLOW;
        }
        return MODES[ordinal];
    }
}
