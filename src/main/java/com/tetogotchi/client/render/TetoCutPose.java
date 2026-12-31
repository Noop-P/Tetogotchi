package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;
import net.minecraft.client.model.ModelPart;
import net.minecraft.util.math.MathHelper;

/** Weight transfer, blade arc and delayed twintails share the tracked action clock. */
final class TetoCutPose {
    private TetoCutPose() {}

    private static float ramp(float t, float a, float b) {
        float u = Math.clamp((t - a) / (b - a), 0F, 1F);
        return u * u * (3 - 2 * u);
    }

    private static float pulse(float t, float a, float peak, float b) {
        return ramp(t, a, peak) - ramp(t, peak, b);
    }

    static void pose(TetoEntityModel m, TetoEntityRenderState s, TetoPoseAnimator.Drill d) {
        float t = s.actionProgress;
        if (s.action == TetoAction.GUARDIAN) {
            // Check the owner, pat the chest with the free hand, then offer a small bow.
            float glance = pulse(t, 0, 0.14F, 0.38F);
            float proud = ramp(t, 0.06F, 0.30F) - ramp(t, 0.52F, 0.86F);
            float tap = pulse(t, 0.25F, 0.34F, 0.44F) + pulse(t, 0.44F, 0.51F, 0.61F);
            float bow = pulse(t, 0.54F, 0.73F, 1);
            float smile = pulse(t, 0.20F, 0.48F, 0.82F);
            m.head.yaw += 0.32F * glance - 0.15F * proud;
            m.head.pitch += 0.18F * glance - 0.22F * proud + 0.19F * bow;
            m.head.roll += 0.23F * smile;
            m.body.pitch += 0.26F * bow - 0.08F * proud + 0.04F * tap;
            m.body.roll -= 0.09F * proud;
            m.leftArm.pitch -= 1.22F * proud + 1.03F * bow;
            m.leftArm.yaw += 0.93F * proud + 0.23F * tap - 0.34F * bow;
            m.leftArm.roll += 0.28F * proud - 0.68F * bow;
            m.rightArm.roll += 0.36F * proud + 0.15F * bow;
            m.rightArm.pitch += 0.21F * bow;
            m.leftLeg.pitch -= 0.22F * proud;
            m.leftLeg.roll -= 0.18F * proud;
            m.getRootPart().originX -= 0.92F * proud;
            m.mouth.visible = smile > 0.05F;
            m.mouth.xScale = 1.45F * smile;
            m.mouth.yScale = 0.55F * smile;
            d.swayAdd += 0.15F * pulse(t, 0.20F, 0.52F, 0.91F);
            d.liftAdd += 0.24F * pulse(t, 0.62F, 0.81F, 1) - 0.08F * tap;
            return;
        }

        // Draw across the waist, cut outwards at tick six, reverse high, then lower the blade.
        float load = pulse(t, 0, 0.13F, 0.24F);
        float first = pulse(t, 0.12F, 0.25F, 0.43F);
        float back = pulse(t, 0.28F, 0.44F, 0.68F);
        float hold = ramp(t, 0.45F, 0.62F) - ramp(t, 0.77F, 1);
        float stance = ramp(t, 0, 0.13F) - ramp(t, 0.67F, 1);
        float turn = -0.56F * load + 0.86F * first - 0.65F * back - 0.19F * hold;
        float drive = 0.32F * first + 0.13F * load + 0.18F * back;
        var root = m.getRootPart();
        root.originX += -0.8F * load + 1.18F * first - 0.54F * back;
        root.originZ -= 1.36F * first + 0.45F * back;
        m.body.pitch += drive;
        m.body.yaw += turn;
        m.head.yaw -= 0.46F * turn;
        m.head.pitch += 0.3F * load - 0.19F * first + 0.11F * hold;
        m.head.roll -= 0.17F * first - 0.13F * back;
        shoulder(m.rightArm, -5, turn);
        shoulder(m.leftArm, 5, turn);
        m.rightArm.pitch -= 0.68F * stance + 0.55F * load + 0.96F * first + 1.52F * back + 0.30F * hold;
        m.rightArm.yaw += -1.03F * load + 0.76F * first - 0.77F * back - 0.81F * hold;
        m.rightArm.roll += 1.33F * first - 0.35F * load + 0.33F * back;
        m.leftArm.pitch += -0.67F * load + 0.59F * first - 0.92F * back - 0.52F * hold;
        m.leftArm.roll -= 0.39F * stance + 0.69F * first;
        m.leftArm.yaw += 0.63F * load + 0.34F * hold;
        m.leftLeg.pitch -= 0.21F * stance + 0.31F * first;
        m.rightLeg.pitch += 0.2F * stance + 0.31F * back;
        m.rightLeg.roll += 0.18F * stance;
        m.leftLeg.roll -= 0.18F * stance;
        root.originY += 0.42F * stance;
        d.swayAdd += -0.34F * pulse(t, 0.19F, 0.33F, 0.50F) + 0.29F * pulse(t, 0.4F, 0.56F, 0.83F);
        d.liftAdd += 0.41F * pulse(t, 0.12F, 0.31F, 0.68F);
        d.spread += 0.36F * first + 0.25F * back;
        d.spinRate += 0.54F * first - 0.37F * back;
    }

    private static void shoulder(ModelPart arm, float offset, float turn) {
        arm.originX += offset * (MathHelper.cos(turn) - 1);
        arm.originZ -= offset * MathHelper.sin(turn);
    }
}
