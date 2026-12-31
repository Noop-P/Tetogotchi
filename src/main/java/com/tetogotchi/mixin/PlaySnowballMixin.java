package com.tetogotchi.mixin;

import com.tetogotchi.entity.WinterGames;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SnowballEntity.class)
abstract class PlaySnowballMixin {
    @Inject(method = "onCollision", at = @At("HEAD"), cancellable = true)
    private void tetogotchi$playHit(HitResult hit, CallbackInfo ci) {
        if (WinterGames.collision((SnowballEntity)(Object)this, hit)) ci.cancel();
    }
}
