package com.tetogotchi.progression;

import org.jetbrains.annotations.Nullable;

public enum StatType {
    DEFEAT_HOSTILES("defeat_hostiles"),
    ORES_MINED("ores_mined"),
    TETO_ORES_MINED("teto_ores_mined"),
    COLLECT_HUSBANDRY("collect_husbandry"),
    GATHER_HAY("gather_hay"),
    BREED_ANIMALS("breed_animals"),
    BUILD_PENS("build_pens"),
    HARVEST_CROPS("harvest_crops"),
    TILL_SOIL("till_soil"),
    PLANT_SEEDS("plant_seeds"),
    PET_COMPANION("pet_companion"),
    FEED_BREAD("feed_bread"),
    SLEEP_TOGETHER("sleep_together"),
    APOLOGIES("apologies"),
    ORE_UPGRADES("ore_upgrades"),
    SONIC_BOOSTS("sonic_boosts"),
    SONIC_DISTANCE("sonic_distance"),
    MOUNT_JUMPS("mount_jumps"),
    DOUBLE_JUMPS("double_jumps"),
    HYPER_JUMPS("hyper_jumps"),
    FLIGHT_DISTANCE("flight_distance"),
    FLOWERS_GIVEN("flowers_given"),
    ROMANCE_MOMENTS("romance_moments"),
    ROMANCE_GIFTS("romance_gifts"),
    ROMANCE_KISSES("romance_kisses"),
    ROMANCE_HOME("romance_home"),
    WEDDING_PLANS("wedding_plans");

    private final String id;

    StatType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    @Nullable
    public static StatType byId(String id) {
        for (StatType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }
}
