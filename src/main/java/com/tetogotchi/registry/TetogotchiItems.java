package com.tetogotchi.registry;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.item.TetoSpawnEggItem;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;

public final class TetogotchiItems {
    private static final RegistryKey<Item> TETO_SPAWN_EGG_KEY =
            RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("teto_spawn_egg"));
    private static final RegistryKey<Item> TEA_KEY = RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("honey_tea"));
    private static final RegistryKey<Item> COMPRESS_KEY = RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("compress"));
    private static final RegistryKey<Item> BANDAGE_KEY = RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("bandage"));
    public static final Item BANDAGE = Registry.register(Registries.ITEM, BANDAGE_KEY,
            new Item(new Item.Settings().registryKey(BANDAGE_KEY).maxCount(16)));
    public static final Item HONEY_TEA = Registry.register(Registries.ITEM, TEA_KEY,
            new Item(new Item.Settings().registryKey(TEA_KEY).maxCount(1)
                    .food(net.minecraft.component.type.FoodComponents.HONEY_BOTTLE,net.minecraft.component.type.ConsumableComponents.DRINK)
                    .useRemainder(net.minecraft.item.Items.BOWL)));
    public static final Item COMPRESS = Registry.register(Registries.ITEM, COMPRESS_KEY,
            new Item(new Item.Settings().registryKey(COMPRESS_KEY).maxCount(16)));
    private static final RegistryKey<Item> COCOA_KEY = RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("hot_chocolate"));
    private static final RegistryKey<Item> SKATES_KEY = RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("ice_skates"));
    public static final Item ICE_SKATES = Registry.register(Registries.ITEM, SKATES_KEY,
            new Item(new Item.Settings().registryKey(SKATES_KEY).maxCount(1).equippable(net.minecraft.entity.EquipmentSlot.FEET)));
    public static final Item HOT_CHOCOLATE = Registry.register(Registries.ITEM, COCOA_KEY,
            new com.tetogotchi.item.HotChocolateItem(new Item.Settings().registryKey(COCOA_KEY).maxCount(1)
                    .food(net.minecraft.component.type.FoodComponents.HONEY_BOTTLE, net.minecraft.component.type.ConsumableComponents.DRINK)
                    .useRemainder(net.minecraft.item.Items.BOWL)));

    public static final Item TETO_SPAWN_EGG = Registry.register(
            Registries.ITEM,
            TETO_SPAWN_EGG_KEY,
            new TetoSpawnEggItem(new Item.Settings().spawnEgg(TetogotchiEntities.TETO).registryKey(TETO_SPAWN_EGG_KEY))
    );

    private TetogotchiItems() {
    }

    public static void initialize() {
        com.tetogotchi.item.WinterWear.register();
        java.util.Objects.requireNonNull(SurpriseTree.ITEM);
        TetoRecords.initialize();
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FOOD_AND_DRINK).register(entries -> {
            entries.add(HONEY_TEA);
            entries.add(HOT_CHOCOLATE);
        });
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.INGREDIENTS).register(entries -> {
            entries.add(COMPRESS);
            entries.add(BANDAGE);
        });
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> entries.add(ICE_SKATES));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.SPAWN_EGGS).register(entries -> entries.add(TETO_SPAWN_EGG));
    }
}
