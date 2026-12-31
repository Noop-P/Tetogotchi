package com.tetogotchi.mixin.client;

import com.tetogotchi.client.render.PartnerDance;
import com.tetogotchi.client.render.ReunionPartner;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.state.BipedEntityRenderState;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BipedEntityModel.class)
abstract class DanceModelMixin {
    @Inject(method = "setAngles(Lnet/minecraft/client/render/entity/state/BipedEntityRenderState;)V", at = @At("TAIL"))
    private void tetogotchi$pose(BipedEntityRenderState state, CallbackInfo ci) {
        if (state instanceof PlayerEntityRenderState player) {
            var model = (BipedEntityModel<?>)(Object)this;
            var kiss = ReunionPartner.forModel(player);
            if (kiss != null) kiss.pose(model);
            else PartnerDance.pose(model, player);
            com.tetogotchi.client.render.WinterPartner.pose(model, player);
        }
    }
}
