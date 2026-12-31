package com.tetogotchi.mixin.client;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only pace voluntary forward input while actually walking alongside Teto. */
@Mixin(ClientPlayerEntity.class)
abstract class FireworkWalkMixin {
    @Inject(method="applyMovementSpeedFactors",at=@At("RETURN"),cancellable=true)
    private void tetogotchi$pace(Vec2f movement, CallbackInfoReturnable<Vec2f> cir) {
        var client=MinecraftClient.getInstance();
        var player=client.player;
        if (player==null || player!=(Object)this || movement.y<=0 || player.isSneaking() || player.hurtTime>0
                || client.world==null || !(client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet)
                || pet.visualAction()!=TetoAction.BURN_RETURN || !pet.isOwner(player) || pet.squaredDistanceTo(player)>4) return;
        var dir=Vec3d.fromPolar(0,pet.fireworkYaw());
        if (Vec3d.fromPolar(0,player.getYaw()).dotProduct(dir)<.75) return;
        var step=cir.getReturnValue();
        double ahead=player.getEntityPos().subtract(pet.getEntityPos()).dotProduct(dir);
        float factor=ahead<-.12 ? .4F : ahead>.28 ? .13F : .215F;
        cir.setReturnValue(new Vec2f(step.x,step.y*factor));
    }
}
