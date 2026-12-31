package com.tetogotchi.mixin.client;

import com.tetogotchi.client.render.PartnerDance;
import com.tetogotchi.client.render.ReunionPartner;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class DanceCameraMixin {
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPos(net.minecraft.util.math.Vec3d pos);
    @Shadow protected abstract void moveBy(float surge, float heave, float sway);
    @Shadow public abstract float getYaw();
    @Shadow public abstract float getPitch();

    @Inject(method = "update", at = @At("TAIL"))
    private void tetogotchi$follow(World world, Entity focus, boolean thirdPerson, boolean inverse, float delta, CallbackInfo ci) {
        if (net.minecraft.client.MinecraftClient.getInstance().currentScreen instanceof com.tetogotchi.client.screen.DreamScreen dream) {
            setPos(dream.cameraPosition());
            setRotation(180, 5);
            return;
        }
        if (!thirdPerson) {
            // Both sleepers render in first person. Frame the two pillows from the foot of the beds.
            if (focus instanceof net.minecraft.entity.player.PlayerEntity sleeper && sleeper.isSleeping()
                    && sleeper == net.minecraft.client.MinecraftClient.getInstance().player
                    && world.getEntityById(com.tetogotchi.client.ClientTetoState.companionEntityId()) instanceof com.tetogotchi.entity.TetoEntity partner
                    && partner.isSleeping() && partner.sleepPartner() == sleeper.getId() && partner.isOwner(sleeper)) {
                var facing = sleeper.getSleepingDirection();
                if (facing != null && partner.getSleepingDirection() == facing) {
                    var center = sleeper.getEntityPos().lerp(partner.getEntityPos(), .5);
                    var eye = center.add(-1.34 * facing.getOffsetX(), 1.33, -1.34 * facing.getOffsetZ());
                    var pos = net.minecraft.util.math.BlockPos.ofFloored(eye);
                    if (world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) {
                        setPos(eye);
                        setRotation(facing.getPositiveHorizontalDegrees(), 57);
                        return;
                    }
                }
            }
            if (focus == net.minecraft.client.MinecraftClient.getInstance().player
                    && world.getEntityById(com.tetogotchi.client.ClientTetoState.companionEntityId()) instanceof com.tetogotchi.entity.TetoEntity pet
                    && pet.visualAction() == com.tetogotchi.entity.TetoAction.BURN_WATCH && pet.isOwner((net.minecraft.entity.player.PlayerEntity) focus)
                    && pet.squaredDistanceTo(focus) < 36 && !focus.isSneaking()) {
                float t = pet.actionTotalTicks() - pet.actionTicks() + delta;
                float lift = MathHelper.clamp((t-12)/22,0F,1F);
                float weight = MathHelper.clamp(Math.min(t/9,(56-t)/13),0F,1F);
                weight *= weight*(3-2*weight);
                var aim = pet.fireworkPad().subtract(focus.getCameraPosVec(delta));
                float yaw = (float)Math.toDegrees(Math.atan2(-aim.x,aim.z));
                float pitch = (float)-Math.toDegrees(Math.atan2(aim.y+.24+lift*lift*16,aim.horizontalLength()));
                setRotation(MathHelper.lerpAngleDegrees(weight,getYaw(),yaw),MathHelper.lerp(weight,getPitch(),pitch));
                return;
            }
            float offset = com.tetogotchi.client.render.WinterPartner.camera(focus, delta);
            if (offset != 0) moveBy(0, offset, 0);
            var treatment = com.tetogotchi.client.render.WinterPartner.treatment(focus, delta);
            if (treatment!=null && treatment.look()>0 && treatment.action()!=com.tetogotchi.entity.TetoAction.BURN_RETURN
                    && world.getEntityById(com.tetogotchi.client.ClientTetoState.companionEntityId()) instanceof com.tetogotchi.entity.TetoEntity pet) {
                var target = pet.fireworkPad().add(0,.35,0).subtract(focus.getCameraPosVec(delta).add(0,offset,0));
                float yaw=(float)Math.toDegrees(Math.atan2(-target.x,target.z));
                float pitch=(float)-Math.toDegrees(Math.atan2(target.y,target.horizontalLength()));
                setRotation(MathHelper.lerpAngleDegrees(treatment.look(),getYaw(),yaw), MathHelper.lerp(treatment.look(),getPitch(),pitch));
            }
        }
        boolean dancing = PartnerDance.update(focus, thirdPerson, delta);
        var kiss = ReunionPartner.update(focus, thirdPerson, delta);
        if (kiss != null) {
            setRotation(getYaw(), MathHelper.clamp(getPitch() + kiss.pitch(), -90, 90));
            moveBy(kiss.surge(), kiss.lift(), kiss.side());
            return;
        }
        if (!dancing) return;
        setRotation(getYaw() + PartnerDance.yaw(), MathHelper.clamp(getPitch() + PartnerDance.pitch(), -90, 90));
        moveBy(0, PartnerDance.lift(), PartnerDance.side());
    }
}
