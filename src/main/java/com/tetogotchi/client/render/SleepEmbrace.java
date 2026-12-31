package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

/** Both sleepers keep their vanilla positions. Mirror the reach across the seam between beds. */
public final class SleepEmbrace {
    private SleepEmbrace() { }

    static int side(LivingEntity sleeper, LivingEntity other) {
        var direction = sleeper.getSleepingDirection();
        var pos = sleeper.getSleepingPosition().orElse(null);
        var partner = other.getSleepingPosition().orElse(null);
        if (direction == null || pos == null || partner == null || direction != other.getSleepingDirection()) return 0;
        if (pos.offset(direction.rotateYClockwise()).equals(partner)) return 1;
        return pos.offset(direction.rotateYCounterclockwise()).equals(partner) ? -1 : 0;
    }

    public static void player(PlayerEntityModel model, PlayerEntity player, float age) {
        if (!player.isSleeping()) return;
        for (var pet : player.getEntityWorld().getEntitiesByClass(TetoEntity.class, player.getBoundingBox().expand(2),
                t -> t.isSleeping() && t.sleepPartner() == player.getId() && t.isOwner(player))) {
            pose(model, side(player, pet), age);
            return;
        }
    }

    static void pose(PlayerEntityModel model, int side, float age) {
        if (side == 0) return;
        float breath = (float)Math.sin(age * 0.07F);
        var root = model.getRootPart();
        root.originX += side * 2.2F;
        root.yaw = -side * 0.56F;
        model.head.yaw = -side * (0.49F + 0.03F * breath);
        model.head.pitch = 0.14F;
        model.body.yaw = -side * 0.12F;
        var near = side > 0 ? model.leftArm : model.rightArm;
        var far = side > 0 ? model.rightArm : model.leftArm;
        near.setAngles(-1.17F, -side * (0.65F + breath * 0.04F), -side * 0.28F);
        far.setAngles(-1.51F, -side * 0.79F, side * 0.14F);
    }
}
