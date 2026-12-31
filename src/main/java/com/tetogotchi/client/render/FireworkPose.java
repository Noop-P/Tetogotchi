package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoFireworks;
import net.minecraft.util.math.MathHelper;

import static com.tetogotchi.client.render.TetoPoseAnimator.blendArm;
import static com.tetogotchi.client.render.TetoPoseAnimator.partnerStep;
import static com.tetogotchi.client.render.TetoPoseAnimator.pulse;
import static com.tetogotchi.client.render.TetoPoseAnimator.smooth;
import static com.tetogotchi.client.render.TetoPoseAnimator.window;

/** Model pixels. The rack follows the wrists until its feet reach the ground. */
final class FireworkPose {
    private FireworkPose() {}
    static final float UNIT = 16 / TetoEntityRenderer.BASE_SCALE;
    static final float FLOOR = 1.501F * 16;
    static final float BASE = FLOOR - (float)TetoFireworks.STAND * UNIT;
    static final float PAD_Z = -(float)TetoFireworks.FORWARD * UNIT;
    static final float FUSE_X = -(float)TetoFireworks.FUSE_SIDE * UNIT;
    static final float FUSE_Y = FLOOR - (float)TetoFireworks.FUSE_HEIGHT * UNIT;
    static final float GRIP = 9.35F, TIP = 13.65F;

    static float rackY(TetoEntityModel m, float tick) {
        if (tick >= 44) return BASE;
        var arm = m.rightArm;
        float hand = m.getRootPart().originY + arm.originY + GRIP * MathHelper.cos(arm.pitch);
        return MathHelper.lerp(TetoPoseAnimator.smooth((tick - 37) / 7), hand + 6.8F, BASE);
    }

    static float rackZ(TetoEntityModel m, float tick) {
        if (tick >= 44) return PAD_Z;
        var arm = m.rightArm;
        float hand = m.getRootPart().originZ + arm.originZ + GRIP * MathHelper.sin(arm.pitch);
        return MathHelper.lerp(TetoPoseAnimator.smooth((tick - 37) / 7), hand, PAD_Z);
    }

    static void apply(TetoEntityModel m, TetoEntityRenderState state, TetoPoseAnimator.Drill d) {
        float t = state.actionProgress * TetoFireworks.DURATION;
        boolean hesitate = state.fuseHand != 0;
        int mirror = state.fuseHand > 0 ? -1 : 1;
        float hold = state.fireworkScene && state.rackRemaining<TetoFireworks.COUNT ? 0 : window(t, 0, 15, 45, 59);
        float crouch = hesitate ? smooth((t-17)/27) - .12F*pulse(t,77,86,100) : window(t,17,44,78,97);
        float strike = pulse(t, 63, TetoFireworks.IGNITION, 80), light = hesitate ? smooth((t-50)/13) : window(t, 50, 63, 76, 90);
        float inspect = hesitate ? smooth((t-85)/17) : 0;
        float back = window(t, 80, 102, 153, 181), look = window(t, 108, 128, 145, 161);
        float recoil = pulse(t, 109, 114, 128) + .68F*pulse(t, 131, 138, 154);
        if (hesitate) { back = look = recoil = 0; }
        var root = m.getRootPart();
        if (t<15) partnerStep(m,-5.6F,true,1-smooth(t/8),1-smooth((t-6)/9));
        if (!hesitate && t>=94) {
            partnerStep(m, -5.6F, true, window(t, 94, 101, 182, 190), window(t, 99, 109, 176, 184));
            if (state.fireworkScene && t>=TetoFireworks.LIFT_OFF) rackSteps(m,state,d);
            root.originY -= 2*Math.abs(MathHelper.sin(m.rightLeg.pitch));
        }
        crouch(m,crouch);
        // The burst rocks the upper body around the hips without rotating the supporting boot.
        bend(m,-.073F * recoil);
        m.head.pitch += .59F*crouch - .97F*look + .16F*recoil + .26F*back*(1-look) + .17F*inspect;
        m.head.yaw -= mirror*(.26F*light - .32F*pulse(t, 149, 168, 187));
        m.head.roll += .12F*hold - .14F*look + mirror*.12F*inspect;
        blendArm(m.rightArm, -1.31F + .39F*crouch, 0, 0, hold);
        blendArm(m.leftArm, -1.31F + .39F*crouch, 0, 0, hold);
        var strikeArm = mirror==1 ? m.rightArm : m.leftArm;
        var balanceArm = mirror==1 ? m.leftArm : m.rightArm;
        // She thinks the fuse has gone out, then reaches towards the hiss with an empty hand.
        blendArm(strikeArm, -.95F + .34F*strike + .27F*inspect, mirror*.06F, mirror*.28F*(1-strike)*(1-inspect), light);
        blendArm(balanceArm, -.42F, mirror*.18F, -mirror*.48F, light);
        blendArm(m.rightArm, -.4F - .44F*recoil, -.28F, .35F, back);
        blendArm(m.leftArm, -1.08F - 1.43F*look, .27F, -.47F - .15F*recoil, back);
        d.swayAdd += mirror*(.19F*strike - .29F*recoil);
        d.liftAdd -= .27F*crouch - .31F*look;
    }

    /** The interpolated rack offset drives the feet, so the same three steps reverse on the way in. */
    private static void rackSteps(TetoEntityModel m, TetoEntityRenderState state, TetoPoseAnimator.Drill d) {
        float span = (float)TetoFireworks.RETREAT * UNIT;
        float travel = MathHelper.clamp(PAD_Z - 16*state.rackZ, 0, span);
        if (travel <= .001F) return;
        // At each change of support, the planted sole keeps its world Z while the other passes it.
        float initial = 12*MathHelper.sin(m.rightLeg.pitch);
        float first = span/4 - initial, second = first + span/2;
        boolean leftSwing = travel>first && travel<second;
        float rightZ = travel<=first ? initial+travel : leftSwing ? span/2-initial-travel : initial+travel-span;
        float phase = travel<=first ? travel/first : leftSwing ? (travel-first)/(second-first) : (travel-second)/(span-second);
        float swingHeight = MathHelper.sin((float)Math.PI*phase);
        float lift = swingHeight*swingHeight;
        float angle = (float)Math.asin(rightZ/12);
        m.getRootPart().originY += 12*(MathHelper.cos(m.rightLeg.pitch)-MathHelper.cos(angle));
        m.rightLeg.pitch = angle;
        m.leftLeg.pitch = -angle;
        var swing = leftSwing ? m.leftLeg : m.rightLeg;
        swing.originY -= 1.85F*lift;
        float shift = leftSwing ? -lift : lift;
        m.body.yaw += .085F*shift;
        d.swayAdd += .19F*shift;
    }

    static void seat(net.minecraft.client.render.entity.model.BipedEntityModel<?> m, float weight) {
        float angle = 1.54F*weight;
        m.getRootPart().originY += 12*(1-MathHelper.cos(angle))-2*MathHelper.sin(angle);
        m.leftLeg.pitch -= angle;
        m.rightLeg.pitch -= angle;
        m.leftLeg.yaw -= .21F*weight;
        m.rightLeg.yaw += .21F*weight;
        m.leftLeg.roll -= .07F*weight;
        m.rightLeg.roll += .07F*weight;
    }

    static void crouch(TetoEntityModel m, float crouch) {
        // A rigid Minecraft leg rests on the lower boot edge when inclined.
        float leg = 1.08F * crouch;
        m.getRootPart().originY += 12 * (1 - MathHelper.cos(leg)) - 2 * MathHelper.sin(leg);
        m.rightLeg.pitch += leg;
        m.leftLeg.pitch -= leg;
        bend(m,.67F * crouch);
    }

    private static void bend(TetoEntityModel m, float bend) {
        float down = 1 - MathHelper.cos(bend), reach = MathHelper.sin(bend);
        m.body.pitch += bend;
        m.body.originY += 12 * down;
        m.body.originZ -= 12 * reach;
        m.head.originY += 12 * down;
        m.head.originZ -= 12 * reach;
        m.rightArm.originY += 10 * down;
        m.leftArm.originY += 10 * down;
        m.rightArm.originZ -= 10 * reach;
        m.leftArm.originZ -= 10 * reach;
    }
}
