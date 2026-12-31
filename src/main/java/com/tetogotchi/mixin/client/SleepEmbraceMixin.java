package com.tetogotchi.mixin.client;

import com.tetogotchi.client.render.SleepEmbrace;
import com.tetogotchi.client.render.TetoEntityRenderState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntityModel.class)
abstract class SleepEmbraceMixin {
    @Inject(method = "setAngles(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;)V", at = @At("TAIL"))
    private void tetogotchi$embrace(PlayerEntityRenderState state, CallbackInfo ci) {
        if (state instanceof TetoEntityRenderState || !state.isInPose(EntityPose.SLEEPING)) return;
        var world = MinecraftClient.getInstance().world;
        if (world != null && world.getEntityById(state.id) instanceof PlayerEntity player) {
            SleepEmbrace.player((PlayerEntityModel)(Object)this, player, state.age);
        }
    }
}
