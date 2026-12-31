package com.tetogotchi.registry;

import com.tetogotchi.Tetogotchi;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;

public final class TetogotchiTags {
    public static final TagKey<Item> UPGRADE_ORES = TagKey.of(RegistryKeys.ITEM, Tetogotchi.id("upgrade_ores"));
    public static final TagKey<Item> WEAPONS = TagKey.of(RegistryKeys.ITEM, Tetogotchi.id("weapons"));
    public static final TagKey<Item> HUSBANDRY_GOODS = TagKey.of(RegistryKeys.ITEM, Tetogotchi.id("husbandry_goods"));
    public static final TagKey<Item> GARDEN_GOODS = TagKey.of(RegistryKeys.ITEM, Tetogotchi.id("garden_goods"));

    private TetogotchiTags() {
    }
}
