package com.tetogotchi.progression;

import com.tetogotchi.registry.TetogotchiTags;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts ore items from the {@code tetogotchi:upgrade_ores} tag into branch XP.
 * New items can be added to the tag; unknown tagged items fall back to {@link #DEFAULT_XP}.
 */
public final class OreUpgradeTable {
    public static final int DEFAULT_XP = 15;
    private static final Map<Item, Integer> VALUES = new LinkedHashMap<>();

    static {
        register(Items.NETHERITE_SCRAP, 320);
        register(Items.ANCIENT_DEBRIS, 320);
        register(Items.DIAMOND, 180);
        register(Items.EMERALD, 140);
        register(Items.RAW_GOLD, 60);
        register(Items.LAPIS_LAZULI, 55);
        register(Items.QUARTZ, 45);
        register(Items.AMETHYST_SHARD, 40);
        register(Items.RAW_IRON, 38);
        register(Items.REDSTONE, 35);
        register(Items.RAW_COPPER, 22);
        register(Items.COAL, 12);
    }

    private OreUpgradeTable() {
    }

    private static void register(Item item, int xp) {
        VALUES.put(item, xp);
    }

    public static int xpFor(ItemStack stack) {
        if (stack.isEmpty() || !stack.isIn(TetogotchiTags.UPGRADE_ORES)) {
            return 0;
        }
        return VALUES.getOrDefault(stack.getItem(), DEFAULT_XP);
    }

    @Nullable
    public static OreChoice findBest(PlayerInventory inventory) {
        List<SlotView> slots = collectSlots(inventory);
        return slots.stream()
                .filter(view -> xpFor(view.stack()) > 0)
                .max(Comparator.comparingInt(view -> xpFor(view.stack())))
                .map(view -> new OreChoice(view.slot(), view.stack().getItem(), xpFor(view.stack())))
                .orElse(null);
    }

    private static List<SlotView> collectSlots(PlayerInventory inventory) {
        List<SlotView> result = new ArrayList<>();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isEmpty() && stack.isIn(TetogotchiTags.UPGRADE_ORES)) {
                result.add(new SlotView(slot, stack));
            }
        }
        return result;
    }

    public record OreChoice(int slot, Item item, int xp) {
    }

    private record SlotView(int slot, ItemStack stack) {
    }
}
