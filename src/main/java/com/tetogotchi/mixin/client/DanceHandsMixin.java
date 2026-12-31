package com.tetogotchi.mixin.client;

import com.tetogotchi.client.render.PartnerDance;
import com.tetogotchi.client.render.ReunionPartner;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
abstract class DanceHandsMixin {
    @Shadow protected abstract void renderArmHoldingItem(MatrixStack matrices, OrderedRenderCommandQueue queue,
            int light, float equipProgress, float swingProgress, Arm arm);

    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"), cancellable = true)
    private void tetogotchi$hands(AbstractClientPlayerEntity player, float delta, float pitch, Hand hand, float swing,
            ItemStack item, float equip, MatrixStack matrices, OrderedRenderCommandQueue queue, int light, CallbackInfo ci) {
        if(hand==Hand.OFF_HAND && com.tetogotchi.item.WinterWear.color(item,true)!=null) {
            ci.cancel();
            return;
        }
        var treatment = com.tetogotchi.client.render.WinterPartner.treatment(player,delta);
        if (treatment != null && !player.isInvisible() && !player.isUsingItem()) {
            Arm arm = hand == Hand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
            if (!item.isEmpty()) {
                treatment.hand(matrices,arm);
                return;
            }
            matrices.push();
            treatment.hand(matrices,arm);
            renderArmHoldingItem(matrices,queue,light,equip,0,arm);
            matrices.pop();
            ci.cancel();
            return;
        }
        var kiss = ReunionPartner.hands(player);
        if (kiss == null && !PartnerDance.hands(player)) return;
        if (!item.isEmpty() || player.isInvisible() || player.isUsingItem() || !player.getMainHandStack().isEmpty()) return;
        if (!player.getOffHandStack().isEmpty()
                && (kiss == null || com.tetogotchi.item.WinterWear.color(player.getOffHandStack(), true) == null)) return;
        if (hand == Hand.MAIN_HAND) {
            for (int i = 0; i < 2; i++) {
                Arm arm = i == 0 ? Arm.RIGHT : Arm.LEFT;
                matrices.push();
                if (kiss != null) kiss.hand(matrices, arm, player.getMainArm());
                else PartnerDance.hand(matrices, arm);
                renderArmHoldingItem(matrices, queue, light, equip, kiss != null && arm == player.getMainArm() ? swing : 0, arm);
                matrices.pop();
            }
        }
        ci.cancel();
    }
}
