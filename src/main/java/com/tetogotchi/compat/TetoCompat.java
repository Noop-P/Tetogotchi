package com.tetogotchi.compat;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Soft compatibility layer for mods verified on Minecraft 1.21.11: Farmer's Delight Refabricated
 * (mod id {@code farmersdelight}) and Just Potion Rings (mod id {@code justpotionrings}).
 * No compile-time dependency: every check reads mod presence through the Fabric loader and item
 * ids and data components at runtime, so the mod still builds and plays fine when neither is installed.
 */
public final class TetoCompat {
    public static final String FARMERS_DELIGHT_ID = "farmersdelight";
    public static final String JUST_POTION_RINGS_ID = "justpotionrings";

    private static final Set<String> FD_NAMESPACES = Set.of("farmersdelight", "farmers_delight", "farmersdelightrefabricated");
    private static final Set<String> RAW_FD_PATHS = Set.of(
            "cabbage", "tomato", "onion", "rice", "cabbage_leaf", "pumpkin_slice", "straw",
            "wheat_dough", "raw_pasta", "pie_crust", "minced_beef", "chicken_cuts", "cod_slice",
            "salmon_slice", "bacon", "mutton_chops", "ham");
    private static final Pattern RAW_FD_SUFFIX = Pattern.compile(".*(_cuts|_slice|_chops|_dough|_crust|_pasta|_patty)$");
    private static final Set<String> SWEET_FD_KEYWORDS = Set.of(
            "cake", "pie", "custard", "cocoa", "cider", "juice", "sweet", "honey", "dessert", "pudding", "ice_cream", "milkshake");

    private TetoCompat() {
    }

    public static boolean hasFarmersDelight() {
        FabricLoader loader = FabricLoader.getInstance();
        return loader.isModLoaded(FARMERS_DELIGHT_ID) || loader.isModLoaded("farmers_delight")
                || loader.isModLoaded("farmersdelightrefabricated");
    }

    public static boolean hasJustPotionRings() {
        return FabricLoader.getInstance().isModLoaded(JUST_POTION_RINGS_ID);
    }

    /** Logs which optional mods were found so the integration is easy to verify in logs. */
    public static void logDetectedCompat() {
        Tetogotchi.LOGGER.info("Tetogotchi soft compat: justpotionrings={}, farmersdelight={}",
                hasJustPotionRings(), hasFarmersDelight());
    }

    private static Identifier idOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return Registries.ITEM.getId(stack.getItem());
    }

    public static boolean isFarmerDelightItem(ItemStack stack) {
        Identifier id = idOf(stack);
        return id != null && FD_NAMESPACES.contains(id.getNamespace().toLowerCase(Locale.ROOT));
    }

    /** Raw cuts, vegetables or dough from Farmer's Delight: Teto dislikes these and gets angry. */
    public static boolean isRawFarmerDelight(ItemStack stack) {
        if (!isFarmerDelightItem(stack)) {
            return false;
        }
        Identifier id = idOf(stack);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (path.startsWith("cooked_") || path.startsWith("smoked_") || path.startsWith("roasted_")) {
            return false;
        }
        return path.startsWith("raw_") || RAW_FD_PATHS.contains(path) || RAW_FD_SUFFIX.matcher(path).matches();
    }

    /** Cooked Farmer's Delight dishes (anything with a food component that is not a raw ingredient). */
    public static boolean isFarmerDelightDish(ItemStack stack) {
        return isFarmerDelightItem(stack) && !isRawFarmerDelight(stack) && stack.contains(DataComponentTypes.FOOD);
    }

    /** Sweet Farmer's Delight dishes still count as sweets while Teto has temporary diabetes. */
    public static boolean isSweetFarmerDelight(ItemStack stack) {
        Identifier id = idOf(stack);
        if (id == null) {
            return false;
        }
        String path = id.getPath().toLowerCase(Locale.ROOT);
        for (String keyword : SWEET_FD_KEYWORDS) {
            if (path.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Any ring from Just Potion Rings: {@code justpotionrings:potion_ring} (the golden base ring)
     * or {@code justpotionrings:ring} (a potion-infused ring). Detected by item id only.
     */
    public static boolean isPotionRing(ItemStack stack) {
        Identifier id = idOf(stack);
        if (id == null || !JUST_POTION_RINGS_ID.equals(id.getNamespace().toLowerCase(Locale.ROOT))) {
            return false;
        }
        String path = id.getPath().toLowerCase(Locale.ROOT);
        return path.equals("potion_ring") || path.equals("ring");
    }

    /** The plain golden band of Just Potion Rings, preferred for a wedding and worth a bigger bonus. */
    public static boolean isGoldenRing(ItemStack stack) {
        Identifier id = idOf(stack);
        return id != null && isPotionRing(stack)
                && "potion_ring".equals(id.getPath().toLowerCase(Locale.ROOT));
    }

    /**
     * Wedding ring check: with Just Potion Rings installed any of its rings counts (the golden
     * {@code potion_ring} is preferred for a bonus), otherwise a plain gold ingot is the fallback.
     */
    public static boolean isWeddingRing(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (hasJustPotionRings()) {
            return isPotionRing(stack);
        }
        return stack.isOf(Items.GOLD_INGOT);
    }
}
