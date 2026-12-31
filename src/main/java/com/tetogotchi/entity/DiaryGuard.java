package com.tetogotchi.entity;

import com.tetogotchi.screen.TetoInventoryScreenHandler;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;

public final class DiaryGuard {
    private DiaryGuard() { }

    static void register() {
        UseBlockCallback.EVENT.register((p, world, hand, hit) -> p instanceof ServerPlayerEntity owner
                && block(owner, p.getStackInHand(hand)) ? ActionResult.FAIL : ActionResult.PASS);
        UseEntityCallback.EVENT.register((p, world, hand, target, hit) -> p instanceof ServerPlayerEntity owner
                && !(target instanceof TetoEntity teto && teto.isOwner(owner)) && block(owner, p.getStackInHand(hand))
                ? ActionResult.FAIL : ActionResult.PASS);
    }

    public static boolean block(ServerPlayerEntity player, ItemStack stack) {
        if (!stack.isOf(Items.WRITTEN_BOOK)) return false;
        var teto = TetoCompanionManager.loaded(player);
        if (teto == null) return TetoRegistryState.get(player.getEntityWorld().getServer()).blockPendingDiary(player, stack);
        if (!teto.diary.waiting() || !teto.diary.owns(stack)) return false;
        teto.diary.attempted(player);
        return true;
    }

    public static boolean click(ServerPlayerEntity player, ScreenHandler handler, int slot, int button, SlotActionType type) {
        ItemStack cursor = handler.getCursorStack();
        ItemStack clicked = slot >= 0 && slot < handler.slots.size() ? handler.getSlot(slot).getStack() : ItemStack.EMPTY;
        // A full backpack makes quickMove fall back to rearranging the player's inventory.
        if (handler instanceof TetoInventoryScreenHandler bag && bag.teto() != null && bag.teto().isOwner(player)) {
            if (type == SlotActionType.QUICK_MOVE && slot >= TetoInventory.SIZE && cursor.isEmpty()
                    && bag.teto().diary.owns(clicked) && bag.teto().tetoInventory().freeBackpackSlots() > 0) return false;
            if (type == SlotActionType.PICKUP && slot >= TetoInventory.BACKPACK_START && slot < TetoInventory.SIZE
                    && bag.teto().diary.owns(cursor)) return block(player, clicked);
        }
        if (block(player, clicked) || block(player, cursor)) return true;
        return type == SlotActionType.SWAP && (PlayerInventory.isValidHotbarIndex(button) || button == PlayerInventory.OFF_HAND_SLOT)
                && block(player, player.getInventory().getStack(button));
    }
}
