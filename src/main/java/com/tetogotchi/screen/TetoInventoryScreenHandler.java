package com.tetogotchi.screen;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoInventory;
import com.tetogotchi.registry.TetogotchiScreenHandlers;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;

public class TetoInventoryScreenHandler extends ScreenHandler {
    public static final int COMPANION_SLOTS = TetoInventory.SIZE;
    public static final int PLAYER_INVENTORY_START = COMPANION_SLOTS;
    public static final int PLAYER_INVENTORY_END = PLAYER_INVENTORY_START + 36;

    private final TetoInventory companionInventory;
    private final TetoEntity teto;
    private final int entityId;

    public TetoInventoryScreenHandler(int syncId, PlayerInventory playerInventory, int entityId) {
        super(TetogotchiScreenHandlers.TETO_INVENTORY, syncId);
        this.entityId = entityId;
        Entity entity = playerInventory.player.getEntityWorld().getEntityById(entityId);
        this.teto = entity instanceof TetoEntity found ? found : null;
        this.companionInventory = this.teto != null ? this.teto.tetoInventory() : new TetoInventory();

        this.addSlot(new Slot(companionInventory, TetoInventory.WEAPON_SLOT, 10, 20) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return TetoInventory.isHoldable(stack);
            }

            @Override
            public int getMaxItemCount() {
                return 64;
            }
        });
        for (int index = 0; index < TetoInventory.ARMOR_SIZE; index++) {
            EquipmentSlot equipmentSlot = TetoInventory.armorSlot(TetoInventory.ARMOR_START + index);
            this.addSlot(new Slot(companionInventory, TetoInventory.ARMOR_START + index, 34 + index * 18, 20) {
                @Override
                public boolean canInsert(ItemStack stack) {
                    return TetoInventoryScreenHandler.this.teto != null
                            && TetoInventoryScreenHandler.this.teto.canEquip(stack, equipmentSlot);
                }

                @Override
                public void setStack(ItemStack stack, ItemStack previousStack) {
                    if (TetoInventoryScreenHandler.this.teto != null) {
                        TetoInventoryScreenHandler.this.teto.onEquipStack(equipmentSlot, previousStack, stack);
                    }
                    super.setStack(stack, previousStack);
                }

                @Override
                public int getMaxItemCount() {
                    return 1;
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                int inventoryIndex = TetoInventory.BACKPACK_START + column + row * 9;
                this.addSlot(new Slot(companionInventory, inventoryIndex, 16 + column * 18, 50 + row * 18));
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                this.addSlot(new Slot(playerInventory, column + row * 9 + 9, 16 + column * 18, 128 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            this.addSlot(new Slot(playerInventory, column, 16 + column * 18, 188));
        }
    }

    public TetoEntity teto() {
        return this.teto;
    }

    public int entityId() {
        return this.entityId;
    }

    @Override
    public boolean canUse(PlayerEntity player) {
        if (this.teto == null || !this.teto.isAlive() || !this.teto.isOwner(player)) {
            return false;
        }
        return player.squaredDistanceTo(this.teto) <= 144.0D;
    }

    @Override
    public ItemStack quickMove(PlayerEntity player, int slotIndex) {
        ItemStack result = ItemStack.EMPTY;
        Slot slot = this.slots.get(slotIndex);
        if (!slot.hasStack()) {
            return result;
        }
        ItemStack stack = slot.getStack();
        result = stack.copy();
        if (slotIndex < COMPANION_SLOTS) {
            if (!this.insertItem(stack, PLAYER_INVENTORY_START, PLAYER_INVENTORY_END, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            EquipmentSlot equipmentSlot = TetoInventory.equipmentSlotFor(stack);
            int armorIndex = TetoInventory.armorSlotIndex(equipmentSlot);
            boolean moved = false;
            if (armorIndex >= 0 && this.teto != null && this.teto.canEquip(stack, equipmentSlot)
                    && !this.slots.get(armorIndex).hasStack()) {
                moved = this.insertItem(stack, armorIndex, armorIndex + 1, false);
            }
            if (!moved && TetoInventory.isHoldable(stack) && !this.slots.get(TetoInventory.WEAPON_SLOT).hasStack()) {
                moved = this.insertItem(stack, TetoInventory.WEAPON_SLOT, TetoInventory.WEAPON_SLOT + 1, false);
            }
            if (!moved) {
                if (!this.insertItem(stack, TetoInventory.BACKPACK_START, TetoInventory.SIZE, false)
                        && !this.insertItem(stack, PLAYER_INVENTORY_START, PLAYER_INVENTORY_END, false)) {
                    return ItemStack.EMPTY;
                }
            }
        }
        if (stack.isEmpty()) {
            slot.setStack(ItemStack.EMPTY);
        } else {
            slot.markDirty();
        }
        return result;
    }

    @Override
    public void onClosed(PlayerEntity player) {
        super.onClosed(player);
        this.companionInventory.markDirty();
    }

    public static boolean isAllowedWeapon(ItemStack stack) {
        return TetoInventory.isHoldable(stack);
    }
}
