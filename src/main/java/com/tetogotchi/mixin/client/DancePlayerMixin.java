package com.tetogotchi.mixin.client;

import com.tetogotchi.client.render.PartnerDance;
import com.tetogotchi.client.render.ReunionPartner;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.PlayerLikeEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntityRenderer.class)
abstract class DancePlayerMixin {
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V", at = @At("TAIL"))
    private void tetogotchi$turn(PlayerLikeEntity player, PlayerEntityRenderState state, float delta, CallbackInfo ci) {
        var kiss = ReunionPartner.forModel(state);
        if (kiss != null) kiss.orient(state);
        else PartnerDance.orient(state);
        com.tetogotchi.client.render.WinterPartner.orient(state,delta);
        com.tetogotchi.client.render.PlayerWinterWear.prepare(player,state);
        var feet=player.getEquippedStack(net.minecraft.entity.EquipmentSlot.FEET);
        if (feet.isOf(com.tetogotchi.registry.TetogotchiItems.ICE_SKATES)) state.equippedFeetStack=feet.copy();
        else if (com.tetogotchi.client.render.WinterPartner.paired(state)) state.equippedFeetStack=net.minecraft.item.ItemStack.EMPTY;
        if (player==net.minecraft.client.MinecraftClient.getInstance().player) state.bodyYaw+=com.tetogotchi.client.SkateControls.spin(delta);
    }

    @Inject(method="renderArm",at=@At("TAIL"))
    private void tetogotchi$winterArm(net.minecraft.client.util.math.MatrixStack matrices,
            net.minecraft.client.render.command.OrderedRenderCommandQueue queue,int light,net.minecraft.util.Identifier texture,
            net.minecraft.client.model.ModelPart arm,boolean sleeve,CallbackInfo ci) {
        com.tetogotchi.client.render.PlayerWinterWear.firstPerson(matrices,queue,light,arm);
    }
}
