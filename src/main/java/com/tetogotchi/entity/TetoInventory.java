package com.tetogotchi.entity;

import com.tetogotchi.registry.TetogotchiTags;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * 32-slot companion inventory: slot 0 is the held weapon, slots 1..4 are the four armor pieces
 * (head, chest, legs, feet) and slots 5..31 are the 27-slot transport backpack.
 */
public final class TetoInventory extends SimpleInventory {
    public static final int WEAPON_SLOT = 0;
    public static final int ARMOR_START = 1;
    public static final int ARMOR_SIZE = 4;
    public static final int BACKPACK_START = ARMOR_START + ARMOR_SIZE;
    public static final int BACKPACK_SIZE = 27;
    public static final int SIZE = BACKPACK_START + BACKPACK_SIZE;

    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    public TetoInventory() {
        super(SIZE);
    }

    /** A creative inventory can report success after discarding the item. Check the slot itself. */
    static boolean giveOne(ServerPlayerEntity owner, ItemStack item) {
        if (item.getCount() != 1) return false;
        var inventory = owner.getInventory();
        int slot = inventory.getOccupiedSlotWithRoomForStack(item);
        if (slot < 0) slot = inventory.getEmptySlot();
        if (slot < 0) return false;
        int before = inventory.getStack(slot).getCount();
        if (!inventory.insertStack(slot, item.copy())) return false;
        var received = inventory.getStack(slot);
        return received.getCount() == before + 1 && ItemStack.areItemsAndComponentsEqual(received, item);
    }

    public ItemStack getWeapon() {
        return getStack(WEAPON_SLOT);
    }

    public void setWeapon(ItemStack stack) {
        setStack(WEAPON_SLOT, stack);
    }

    public static boolean isArmorSlot(EquipmentSlot slot) {
        return slot != null && armorSlotIndex(slot) >= 0;
    }

    public static EquipmentSlot armorSlot(int index) {
        int offset = index - ARMOR_START;
        return offset >= 0 && offset < ARMOR_SLOTS.length ? ARMOR_SLOTS[offset] : null;
    }

    public static int armorSlotIndex(EquipmentSlot slot) {
        for (int index = 0; index < ARMOR_SLOTS.length; index++) {
            if (ARMOR_SLOTS[index] == slot) {
                return ARMOR_START + index;
            }
        }
        return -1;
    }

    /** Returns the equipment slot an item is meant for, or null when it is not equippable. */
    public static EquipmentSlot equipmentSlotFor(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        return equippable == null ? null : equippable.slot();
    }

    public ItemStack getArmor(EquipmentSlot slot) {
        int index = armorSlotIndex(slot);
        return index < 0 ? ItemStack.EMPTY : getStack(index);
    }

    public void setArmor(EquipmentSlot slot, ItemStack stack) {
        int index = armorSlotIndex(slot);
        if (index >= 0) {
            setStack(index, stack);
        }
    }

    /** Moves up to a full stack into the backpack; returns the remainder that did not fit. */
    public ItemStack insertBackpack(ItemStack input) {
        if (input.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = input.copy();
        for (int slot = BACKPACK_START; slot < SIZE && !remaining.isEmpty(); slot++) {
            ItemStack existing = getStack(slot);
            if (!existing.isEmpty() && ItemStack.areItemsAndComponentsEqual(existing, remaining)) {
                int limit = Math.min(getMaxCount(), existing.getMaxCount());
                int space = limit - existing.getCount();
                if (space > 0) {
                    int moved = Math.min(space, remaining.getCount());
                    existing.increment(moved);
                    remaining.decrement(moved);
                }
            }
        }
        for (int slot = BACKPACK_START; slot < SIZE && !remaining.isEmpty(); slot++) {
            if (getStack(slot).isEmpty()) {
                setStack(slot, remaining.copy());
                remaining.setCount(0);
            }
        }
        markDirty();
        return remaining;
    }

    public int countBackpackItems() {
        int total = 0;
        for (int slot = BACKPACK_START; slot < SIZE; slot++) {
            total += getStack(slot).getCount();
        }
        return total;
    }

    public int freeBackpackSlots() {
        int free = 0;
        for (int slot = BACKPACK_START; slot < SIZE; slot++) {
            if (getStack(slot).isEmpty()) {
                free++;
            }
        }
        return free;
    }

    private static int getMaxCount() {
        return 64;
    }

    /** First non-empty backpack stack matching the filter, or an empty stack. */
    public ItemStack findBackpack(java.util.function.Predicate<ItemStack> filter) {
        for (int slot = BACKPACK_START; slot < SIZE; slot++) {
            ItemStack stack = getStack(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** Total count of a specific item in the backpack. */
    public int countBackpack(net.minecraft.item.Item item) {
        int total = 0;
        for (int slot = BACKPACK_START; slot < SIZE; slot++) {
            ItemStack stack = getStack(slot);
            if (stack.isOf(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** Total count of items matching a tag in the backpack. */
    public int countBackpackInTag(net.minecraft.registry.tag.TagKey<net.minecraft.item.Item> tag) {
        int total = 0;
        for (int slot = BACKPACK_START; slot < SIZE; slot++) {
            ItemStack stack = getStack(slot);
            if (!stack.isEmpty() && stack.isIn(tag)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** Removes up to {@code amount} items from the backpack; returns how many were actually removed. */
    public int removeBackpack(java.util.function.Predicate<ItemStack> filter, int amount) {
        int remaining = amount;
        for (int slot = BACKPACK_START; slot < SIZE && remaining > 0; slot++) {
            ItemStack stack = getStack(slot);
            if (stack.isEmpty() || !filter.test(stack)) {
                continue;
            }
            int moved = Math.min(remaining, stack.getCount());
            stack.decrement(moved);
            remaining -= moved;
            if (stack.isEmpty()) {
                setStack(slot, ItemStack.EMPTY);
            }
        }
        if (remaining != amount) {
            markDirty();
        }
        return amount - remaining;
    }

    public static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty() && stack.isIn(TetogotchiTags.WEAPONS);
    }

    /** Tools accepted by the hand slot in addition to weapons: pickaxes, axes, shovels, hoes and shears. */
    public static boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        // Every item with a tool component (pickaxes, axes, shovels, hoes, shears, modded tools)
        // plus shears/flint and steel explicitly, so hoes and modded tools are never rejected.
        return stack.get(DataComponentTypes.TOOL) != null
                || stack.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES)
                || stack.isIn(net.minecraft.registry.tag.ItemTags.AXES)
                || stack.isIn(net.minecraft.registry.tag.ItemTags.SHOVELS)
                || stack.isIn(net.minecraft.registry.tag.ItemTags.HOES)
                || stack.isOf(net.minecraft.item.Items.SHEARS)
                || stack.isOf(net.minecraft.item.Items.FLINT_AND_STEEL);
    }

    /** Everything the companion may hold in her hand slot: weapons, all tools and placeable blocks. */
    public static boolean isHoldable(ItemStack stack) {
        return !stack.isEmpty() && (isWeapon(stack) || isTool(stack) || stack.getItem() instanceof net.minecraft.item.BlockItem);
    }

    /** First non-empty stack in the hand slot or the backpack matching the filter, or an empty stack. */
    public ItemStack findCarried(java.util.function.Predicate<ItemStack> filter) {
        ItemStack hand = getWeapon();
        if (!hand.isEmpty() && filter.test(hand)) {
            return hand;
        }
        return findBackpack(filter);
    }

    /** Total count of a specific item carried in the hand slot or the backpack. */
    public int countCarried(net.minecraft.item.Item item) {
        int total = countBackpack(item);
        if (getWeapon().isOf(item)) {
            total += getWeapon().getCount();
        }
        return total;
    }

    /** Total count of items matching a tag carried in the hand slot or the backpack. */
    public int countCarriedInTag(net.minecraft.registry.tag.TagKey<net.minecraft.item.Item> tag) {
        int total = countBackpackInTag(tag);
        if (!getWeapon().isEmpty() && getWeapon().isIn(tag)) {
            total += getWeapon().getCount();
        }
        return total;
    }

    /** Removes up to {@code amount} matching items from the hand slot and backpack; returns how many were removed. */
    public int removeCarried(java.util.function.Predicate<ItemStack> filter, int amount) {
        int remaining = amount;
        ItemStack hand = getWeapon();
        if (!hand.isEmpty() && filter.test(hand)) {
            int moved = Math.min(remaining, hand.getCount());
            hand.decrement(moved);
            remaining -= moved;
            if (hand.isEmpty()) {
                setWeapon(ItemStack.EMPTY);
            }
        }
        if (remaining > 0) {
            remaining -= removeBackpack(filter, remaining);
        }
        markDirty();
        return amount - remaining;
    }
}
