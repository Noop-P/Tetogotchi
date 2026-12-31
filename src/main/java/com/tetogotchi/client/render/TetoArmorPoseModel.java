package com.tetogotchi.client.render;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;

/**
 * Armor layer model that copies the animated pose (root hop/twirl/tilt, body, arms, legs and head)
 * from the main {@link TetoEntityModel}, so vanilla armor pieces move together with Teto's
 * keyframe clips instead of staying on the plain player pose. The pose is re-evaluated from the
 * render state when the queued armor command is flushed, so it never depends on batch order or on
 * another companion rendered earlier in the frame.
 */
public final class TetoArmorPoseModel extends PlayerEntityModel {
    private TetoEntityModel source;

    public TetoArmorPoseModel(ModelPart root) {
        super(root, false);
    }

    /** Selects the Teto model whose pose is mirrored on the next {@link #setAngles} call. */
    public void follow(TetoEntityModel source) {
        this.source = source;
    }

    @Override
    public void setAngles(PlayerEntityRenderState state) {
        super.setAngles(state);
        if (this.source == null || !(state instanceof TetoEntityRenderState teto)) {
            return;
        }
        this.source.setAngles(teto);
        copy(this.source.getRootPart(), this.getRootPart());
        copy(this.source.head, this.head);
        copy(this.source.hat, this.hat);
        copy(this.source.body, this.body);
        copy(this.source.rightArm, this.rightArm);
        copy(this.source.leftArm, this.leftArm);
        copy(this.source.rightLeg, this.rightLeg);
        copy(this.source.leftLeg, this.leftLeg);
    }

    private static void copy(ModelPart from, ModelPart to) {
        to.originX = from.originX;
        to.originY = from.originY;
        to.originZ = from.originZ;
        to.pitch = from.pitch;
        to.yaw = from.yaw;
        to.roll = from.roll;
        to.xScale = from.xScale;
        to.yScale = from.yScale;
        to.zScale = from.zScale;
    }
}
