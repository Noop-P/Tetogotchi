package com.tetogotchi.entity;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import com.tetogotchi.Tetogotchi;
import com.tetogotchi.compat.TetoCompat;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeMatcher;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.ServerRecipeManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.text.Texts;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** Server recipes only. A data pack reload installs a new recipe manager. */
final class TetoRecipes {
    private static final Identifier COOKING = Identifier.of(TetoCompat.FARMERS_DELIGHT_ID, "cooking");
    private static final Map<ServerRecipeManager, List<Dish>> CACHE = new WeakHashMap<>();
    private static final List<Dish> GRILL = List.of(grill(Items.POTATO, Items.BAKED_POTATO),
            grill(Items.BEEF, Items.COOKED_BEEF), grill(Items.CHICKEN, Items.COOKED_CHICKEN),
            grill(Items.PORKCHOP, Items.COOKED_PORKCHOP), grill(Items.COD, Items.COOKED_COD),
            grill(Items.SALMON, Items.COOKED_SALMON), grill(Items.MUTTON, Items.COOKED_MUTTON),
            grill(Items.RABBIT, Items.COOKED_RABBIT));

    private TetoRecipes() {}

    private static Dish grill(Item input, Item result) {
        return new Dish(false, result, 1, input.getName(), List.of(Ingredient.ofItem(input)), Items.AIR);
    }

    static synchronized List<Dish> all(ServerWorld world) {
        if (!TetoCompat.hasFarmersDelight()) return GRILL;
        return CACHE.computeIfAbsent(world.getRecipeManager(), manager -> {
            var dishes = new ArrayList<>(GRILL);
            manager.values().stream().filter(e -> e.id().getValue().getNamespace().equals(COOKING.getNamespace()))
                    .sorted(Comparator.comparing(e -> e.id().getValue())).forEach(entry -> {
                        var recipe = entry.value();
                        boolean pot = COOKING.equals(Registries.RECIPE_TYPE.getId(recipe.getType()));
                        if (!pot && recipe.getType() != RecipeType.CAMPFIRE_COOKING) return;
                        try {
                            dishes.add(read(world, recipe, pot));
                        } catch (RuntimeException ex) {
                            Tetogotchi.LOGGER.warn("Skipping unsupported kitchen recipe {}", entry.id().getValue(), ex);
                        }
                    });
            return List.copyOf(dishes);
        });
    }

    private static Dish read(ServerWorld world, Recipe<?> recipe, boolean pot) {
        // Keep the loaded predicates (including Fabric's any-of). The server codec exposes FD's
        // result and optional container without loading FD classes or consulting recipe displays.
        var inputs = new ArrayList<>(recipe.getIngredientPlacement().getIngredients());
        var ops = world.getRegistryManager().getOps(JsonOps.INSTANCE);
        var data = Recipe.CODEC.encodeStart(ops, recipe).getOrThrow().getAsJsonObject();
        var output = ItemStack.CODEC.parse(ops, data.get("result")).getOrThrow();
        if (output.isEmpty() || output.getCount() > output.getMaxCount() || !output.isItemEnabled(world.getEnabledFeatures())
                || !output.getComponentChanges().isEmpty()) throw new IllegalArgumentException("Unsupported result");

        var parts = pot ? data.getAsJsonArray("ingredients").asList() : List.of(data.get("ingredient"));
        if (parts.isEmpty() || parts.size() != inputs.size()) throw new IllegalArgumentException("Missing ingredients");
        var amounts = new LinkedHashMap<JsonElement, Integer>();
        for (var part : parts) amounts.merge(part, 1, Integer::sum);
        var labels = new ArrayList<Text>();
        amounts.forEach((part, amount) -> labels.add(quantity(label(part), amount)));

        ItemStack container = ItemStack.EMPTY;
        if (pot) {
            container = data.has("container") ? ItemStack.CODEC.parse(ops, data.get("container")).getOrThrow()
                    : output.getRecipeRemainder();
            if (!container.isEmpty()) {
                if (container.getCount() != 1 || !container.getComponentChanges().isEmpty())
                    throw new IllegalArgumentException("Unsupported serving container");
                for (int i = 0; i < output.getCount(); i++) inputs.add(Ingredient.ofItem(container.getItem()));
                labels.add(quantity(container.getItem().getName(), output.getCount()));
            }
        }
        return new Dish(pot, output.getItem(), output.getCount(), Texts.join(labels, Text.literal(", ")),
                List.copyOf(inputs), container.getItem());
    }

    private static Text quantity(Text name, int count) {
        return count == 1 ? name : Text.literal(count + "× ").append(name);
    }

    private static Text label(JsonElement part) {
        if (part.isJsonPrimitive()) {
            String id = part.getAsString();
            if (!id.startsWith("#")) return Registries.ITEM.getOptionalValue(Identifier.of(id)).orElseThrow().getName();
            var tag = TagKey.of(RegistryKeys.ITEM, Identifier.of(id.substring(1)));
            var choices = Registries.ITEM.getOrThrow(tag);
            if (choices.size() <= 3) return Texts.join(choices.stream().map(e -> e.value().getName()).toList(), Text.literal("/"));
            return Text.translatableWithFallback(tag.getTranslationKey(), "%s…", choices.get(0).value().getName());
        }
        if (part.isJsonObject() && "fabric:any".equals(part.getAsJsonObject().get("fabric:type").getAsString()))
            part = part.getAsJsonObject().get("ingredients");
        return Texts.join(part.getAsJsonArray().asList(), Text.literal("/"), TetoRecipes::label);
    }

    record Dish(boolean pot, Item result, int count, Text ingredients, List<Ingredient> inputs, Item container) {
        boolean available(TetoInventory bag) {
            return match(bag, null);
        }

        // Match by slot so repeated and overlapping ingredients compete for actual stack counts.
        private boolean match(TetoInventory bag, RecipeMatcher.ItemCallback<Integer> selected) {
            var matcher = new RecipeMatcher<Integer>();
            for (int slot = TetoInventory.BACKPACK_START; slot < TetoInventory.SIZE; slot++) {
                var stack = bag.getStack(slot);
                if (!stack.isEmpty()) matcher.add(slot, stack.getCount());
            }
            var requirements = new ArrayList<RecipeMatcher.RawIngredient<Integer>>(inputs.size());
            for (var input : inputs) requirements.add(slot -> input.test(bag.getStack(slot)));
            return matcher.match(requirements, 1, selected);
        }

        boolean consume(TetoInventory bag, ServerPlayerEntity owner, boolean burnt) {
            return all(owner.getEntityWorld()).contains(this) && take(bag, burnt, owner.getInventory()::offerOrDrop);
        }

        boolean take(TetoInventory bag, boolean burnt, Consumer<ItemStack> giveBack) {
            int[] used = new int[TetoInventory.SIZE];
            if (!match(bag, slot -> used[slot]++)) return false;
            var returns = new ArrayList<ItemStack>();
            for (int slot = TetoInventory.BACKPACK_START; slot < used.length; slot++) {
                for (int n = 0; n < used[slot]; n++) {
                    var remainder = bag.getStack(slot).copyWithCount(1).getRecipeRemainder();
                    if (!remainder.isEmpty()) returns.add(remainder.copy());
                }
            }
            if (burnt && container != Items.AIR) returns.add(new ItemStack(container, count));

            // Publish one inventory change only after the complete assignment and returns are known.
            for (int slot = TetoInventory.BACKPACK_START; slot < used.length; slot++) {
                if (used[slot] == 0) continue;
                var stack = bag.getStack(slot);
                stack.decrement(used[slot]);
                if (stack.isEmpty()) bag.getHeldStacks().set(slot, ItemStack.EMPTY);
            }
            bag.markDirty();
            returns.forEach(giveBack);
            return true;
        }
    }
}
