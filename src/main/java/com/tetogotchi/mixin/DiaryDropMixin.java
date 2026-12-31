package com.tetogotchi.mixin;

import com.tetogotchi.entity.DiaryGuard;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayerEntity.class)
abstract class DiaryDropMixin {
    @Inject(method = "dropSelectedItem", at = @At("HEAD"), cancellable = true)
    private void tetogotchi$drop(boolean all, CallbackInfo ci) {
        var player = (ServerPlayerEntity) (Object) this;
        if (DiaryGuard.block(player, player.getMainHandStack())) {
            player.currentScreenHandler.syncState();
            ci.cancel();
        }
    }
}
