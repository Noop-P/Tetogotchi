package com.tetogotchi.mixin;

import com.tetogotchi.entity.DiaryGuard;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenHandler.class)
abstract class DiaryScreenHandlerMixin {
    @Shadow protected abstract void endQuickCraft();

    @Inject(method = "onSlotClick", at = @At("HEAD"), cancellable = true)
    private void tetogotchi$click(int slot, int button, SlotActionType action, PlayerEntity player, CallbackInfo ci) {
        if (!(player instanceof ServerPlayerEntity owner)) return;
        ScreenHandler handler = (ScreenHandler) (Object) this;
        if (!DiaryGuard.click(owner, handler, slot, button, action)) return;
        endQuickCraft();
        handler.syncState();
        // Container screens do not include the offhand slot in their updates.
        if (action == SlotActionType.SWAP && button == PlayerInventory.OFF_HAND_SLOT
                && owner.playerScreenHandler != null && owner.playerScreenHandler != handler) {
            owner.playerScreenHandler.syncState();
        }
        ci.cancel();
    }
}
