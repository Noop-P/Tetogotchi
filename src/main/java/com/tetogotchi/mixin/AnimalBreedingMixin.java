package com.tetogotchi.mixin;

import com.tetogotchi.entity.TetoBreeding;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnimalEntity.class)
abstract class AnimalBreedingMixin {
    @Inject(method = "breed(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/entity/passive/AnimalEntity;Lnet/minecraft/entity/passive/PassiveEntity;)V", at = @At("TAIL"))
    private void tetogotchi$bred(ServerWorld world, AnimalEntity mate, PassiveEntity baby, CallbackInfo ci) {
        TetoBreeding.onBred(world, (AnimalEntity) (Object) this, mate);
    }
}
