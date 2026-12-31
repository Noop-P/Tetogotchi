package com.tetogotchi.mixin;

import com.tetogotchi.entity.DiaryGuard;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
abstract class DiaryClickMixin {
    @Shadow public ServerPlayerEntity player;

    @Inject(method = "onCreativeInventoryAction", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/network/packet/c2s/play/CreativeInventoryActionC2SPacket;slot()S"), cancellable = true)
    private void tetogotchi$creative(CreativeInventoryActionC2SPacket packet, CallbackInfo ci) {
        int slot = packet.slot();
        var handler = player.playerScreenHandler;
        if (DiaryGuard.block(player, packet.stack()) || slot >= 0 && slot < handler.slots.size()
                && DiaryGuard.block(player, handler.getSlot(slot).getStack())) {
            handler.syncState();
            ci.cancel();
        }
    }
}
