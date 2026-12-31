package com.tetogotchi.client.render;

import net.minecraft.client.model.ModelPart;
import net.minecraft.util.math.MathHelper;

/** Sixteen counts. Foot targets are in model pixels relative to the stage, not the hips. */
final class TetoDance {
    private static final float TAU = (float) (Math.PI * 2);
    private static final float DEG = (float) Math.PI / 180;

    // Side, close, side, cross; unwind on the right foot; reverse, kick, tap and settle.
    private static final float[] HIP = {0,-2,-3,-4,-3,0,0,0,0, 2,3,4,3,1,-1,0,0};
    private static final float[] RIGHT_X = {-2,-6,-6,-8,-8,-2,-2,-2,-2, -2,1,1,4,0,0,-2,-2};
    private static final float[] RIGHT_Z = {0,0,0,0,0,0,0,0,0, 0,0,0,-4,0,0,0,0};
    private static final float[] LEFT_X = {2,2,0,0,-4,2,2,2,2, 6,6,8,8,5,5,2,2};
    private static final float[] LEFT_Z = {0,0,0,0,-4,0,0,0,0, 0,0,0,0,0,-7,0,0};
    private static final float[] SHOULDERS = {0,-19,12,-22,28,0,0,0,0, 18,-12,24,-26,13,-27,15,0};
    // Unwrapped angles give a full arm circle without snapping across +/- pi.
    private static final float[] ROLL_R = {0,78,43,104,30,67,128,98,32, 24,62,25,70,128,210,315,360};
    private static final float[] ROLL_L = {0,-22,-56,-12,-81,-117,-29,-55,-93, -82,-36,-112,-43,-15,-55,-23,0};
    private static final float[] PITCH_R = {0,-20,-72,-29,-83,-14,-33,-38,-74, -65,-4,-73,-22,-10,-46,-58,0};
    private static final float[] PITCH_L = {0,-63,-11,-74,-21,-34,-78,-33,-19, -9,-63,-22,-80,-118,-26,-43,0};

    private TetoDance() {}

    private static float ease(float t) {
        t = Math.clamp(t, 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    private static float curve(float[] track, float beat) {
        int i = Math.clamp((int) beat, 0, 15);
        float t = Math.clamp(beat - i, 0F, 1F);
        float a = track[i], b = track[i + 1];
        float v0 = i == 0 ? 0 : (b - track[i - 1]) * 0.5F;
        float v1 = i == 15 ? 0 : (track[i + 2] - a) * 0.5F;
        return a + (b - a) * ease(t) + t * (1 - t) * ((1 - t) * v0 - t * v1);
    }

    static void pose(TetoEntityModel m, float progress, TetoPoseAnimator.Drill hair) {
        float beat = progress * 16;
        int count = Math.min(15, (int) beat);
        float t = beat - count;
        float weight = ease(beat * 2) * ease((16 - beat) * 2);
        float turn = ease((beat - 5) / 3);
        float yaw = TAU * turn;
        float spin = MathHelper.sin((float) Math.PI * turn);
        float sway = beat >= 5 && beat <= 8 ? 0 : curve(HIP, beat);
        float down = (1 - MathHelper.cos(TAU * t)) * 0.24F * weight;
        ModelPart root = m.getRootPart();
        // Pivot about the planted foot; the other leg folds back for the spin.
        root.yaw = yaw;
        root.originX = sway + 2 * (MathHelper.cos(yaw) - 1);
        root.originZ = -2 * MathHelper.sin(yaw);
        root.originY = down;
        float twist = DEG * curve(SHOULDERS, beat);
        m.body.yaw = twist;
        m.body.roll = -0.033F * sway;
        m.head.yaw = m.head.yaw * (1 - weight) - twist * 0.6F + 0.58F * MathHelper.sin(yaw);
        m.head.pitch = m.head.pitch * (1 - weight) + 0.14F * down - 0.16F * spin;
        m.head.roll = 0.045F * curve(HIP, beat - 0.25F) * weight;
        arm(m.rightArm, -1, twist, curve(PITCH_R, beat), curve(ROLL_R, beat), weight);
        arm(m.leftArm, 1, twist, curve(PITCH_L, beat), curve(ROLL_L, beat), weight);
        foot(m.rightLeg, RIGHT_X, RIGHT_Z, count, t, sway, down, 0);
        foot(m.leftLeg, LEFT_X, LEFT_Z, count, t, sway, down, spin);
        hair.swayAdd = -0.06F * curve(HIP, beat - 0.32F) - 0.32F * spin;
        hair.spread = 0.48F * spin + 0.09F * down;
        hair.liftAdd = 0.18F * spin;
    }

    private static void arm(ModelPart arm, int side, float twist, float pitch, float roll, float weight) {
        arm.originX = side * 5 * MathHelper.cos(twist);
        arm.originZ = -side * 5 * MathHelper.sin(twist);
        arm.pitch = arm.pitch * (1 - weight) + pitch * DEG;
        arm.yaw = twist + side * 0.38F * MathHelper.sin(-pitch * DEG);
        arm.roll = arm.roll * (1 - weight) + roll * DEG;
    }

    private static void foot(ModelPart leg, float[] x, float[] z, int i, float t, float sway, float down, float spin) {
        boolean stepping = x[i] != x[i + 1] || z[i] != z[i + 1];
        float lift = stepping ? 1.65F * MathHelper.sin(t * (float) Math.PI) : 0;
        float dx = MathHelper.lerp(ease(t), x[i], x[i + 1]) - sway - leg.originX;
        float dz = MathHelper.lerp(ease(t), z[i], z[i + 1]) + spin * 6;
        float dy = 12 - down - lift - 2.5F * spin;
        float horizontal = MathHelper.sqrt(dx * dx + dy * dy);
        leg.pitch = (float) Math.atan2(dz, horizontal);
        leg.roll = (float) -Math.atan2(dx, dy);
        leg.yaw = 0;
        leg.yScale = MathHelper.sqrt(horizontal * horizontal + dz * dz) / 12;
    }
}
