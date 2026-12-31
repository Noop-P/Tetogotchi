package com.tetogotchi.mixin;

import com.tetogotchi.entity.TetoFireworks;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FireworkRocketEntity.class)
abstract class CelebrationRocketMixin {
    // The client explosion status precedes this separate damage pass.
    @Inject(method="explode", at=@At("HEAD"), cancellable=true)
    private void tetogotchi$harmless(ServerWorld world, CallbackInfo ci) {
        if (((FireworkRocketEntity)(Object)this).getCommandTags().contains(TetoFireworks.TAG)) ci.cancel();
    }
}
