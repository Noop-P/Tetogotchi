package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.registry.TetogotchiItems;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;

import static com.tetogotchi.client.render.TetoPoseAnimator.*;

/** Both models sample the same one-shot clock, in ticks including the render fraction. */
final class ReunionKiss {
    static final int TICKS = 104;
    static final float CONTACT = TetoAction.REUNION_KISS.contact() * TICKS;

    private ReunionKiss() {}

    static int eyelids(float progress) {
        float t = progress * TICKS;
        if (t >= 62 && t < 70 || t >= 84 && t < 86) return 2;
        if (t >= 9 && t < CONTACT || t >= 58 && t < 73 || t >= 82 && t < 88) return 1;
        return 0;
    }

    static boolean blushing(float progress) {
        return progress >= 58F / TICKS && progress < 1;
    }

    // Both rigs use the same scale. Leave room for two four-pixel faces and their skin layers.
    static float travel(float distance) {
        return partnerReach(distance, .49F, 17.5F);
    }

    static float playerTravel(float travel) {
        return MathHelper.clamp(1.35F + .68F * travel, .35F, 7);
    }

    /** Owner's elevation relative to Teto in model pixels, including the lift from WinterPartner. */
    static float height(PlayerEntity owner, double dy) {
        float skates = owner.getEquippedStack(EquipmentSlot.FEET).isOf(TetogotchiItems.ICE_SKATES) ? 2.26F : 0;
        return MathHelper.clamp((float) dy * 16 / TetoEntityRenderer.BASE_SCALE + skates, -3.2F, 3.2F);
    }

    // Let the taller partner bend more than the shorter one stretches, keeping the soles planted.
    static void matchHeight(BipedEntityModel<?> m, float above, float weight) {
        float bend = above * (above > 0 ? .75F : .25F) * weight;
        m.getRootPart().originY += bend;
        m.leftLeg.yScale -= bend / 12;
        m.rightLeg.yScale -= bend / 12;
    }

    static void pose(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float t = s.actionProgress * TICKS;
        float ready = window(t, 0, 14, 91, TICKS);
        float wait = pulse(t, 0, 10, CONTACT);
        float startle = pulse(t, CONTACT, 27, 34);
        float still = window(t, CONTACT, 29, 54, 64);
        float answer = window(t, 55, 64, 69, 78);
        float shy = window(t, 70, 80, 88, 102);
        float peek = pulse(t, 85, 93, TICKS);
        float touch = window(t, 72, 82, 89, 103);
        float sleeve = window(t, 56, 64, 73, 92);
        float near = window(t, 13, CONTACT, 69, 83);

        // Wait for the player's step. The second lean is hers, after the held breath.
        float travel = travel(s.partnerDistance);
        partnerStep(m, travel - playerTravel(travel), false, window(t, 9, 20, 82, 101),
                window(t, 15, CONTACT, 71, 91));
        matchHeight(m, -s.reunionHeight, near);
        var root = m.getRootPart();
        lean(root, -.024F * wait - .024F * startle + .056F * answer - .031F * shy);
        tilt(root, .043F * wait - .016F * near + .047F * shy - .026F * peek);
        root.originY += .31F * wait - .33F * startle - .18F * answer + .46F * shy;
        m.leftLeg.yaw -= .18F * ready;
        m.rightLeg.roll += .095F * shy;
        m.body.yaw += .12F * wait - .055F * still + .11F * answer - .23F * shy;
        m.body.pitch += .041F * wait - .052F * startle + .085F * shy;
        m.head.pitch = mix(m.head.pitch, -.08F - root.pitch, near) + .18F * wait - .13F * startle
                - .048F * still - .047F * answer + .31F * shy - .14F * peek;
        m.head.yaw = mix(m.head.yaw, .035F, near) - .17F * wait + .38F * shy - .15F * peek;
        m.head.roll += -.09F * wait - .07F * near + .06F * startle - .19F * answer + .19F * shy - .1F * peek;

        // The raised hand hesitates, finds the shoulder, then folds back to her lips.
        m.rightArm.originY -= .81F * startle + .32F * still + .4F * sleeve;
        m.rightArm.originZ += .86F * touch - .56F * sleeve;
        m.rightArm.yScale -= .22F * touch;
        blendArm(m.rightArm, -.42F - .56F * still - .33F * startle - 1.08F * sleeve,
                -.52F + .68F * still + .28F * sleeve, .16F + .42F * still + .17F * startle, ready);
        blendArm(m.rightArm, -1.94F, -.54F, .07F, touch);
        m.leftArm.originY -= .49F * startle + .29F * still;
        m.leftArm.originZ -= .68F * answer;
        blendArm(m.leftArm, -.32F - .37F * still - .25F * startle - .95F * answer - .5F * shy,
                .34F - .48F * still + .34F * shy, -.14F - .33F * still - .22F * startle + .23F * shy, ready);

        float gasp = window(t, CONTACT - 2, CONTACT, 31, 55);
        float smile = window(t, 69, 76, 92, 102);
        float speak = pulse(t, 74, 77, 80) + .7F * pulse(t, 80, 82, 86);
        m.mouth.visible = gasp + answer + smile > .01F;
        m.mouth.xScale = .62F * gasp + .73F * answer + 1.48F * smile;
        m.mouth.yScale = (.61F + .28F * startle) * gasp + .41F * answer + .26F * smile + .38F * speak;

        // Cancel idle spin only over the pause; the offset unwinds with the answering nod.
        d.spinRate -= (t - 42) * .035F / 4 * still;
        d.swayMul -= .96F * still;
        d.spread += .26F * pulse(t, 25, 30, 36) + .065F * still + .13F * pulse(t, 72, 78, 86);
        d.liftAdd += .23F * startle - .17F * answer - .14F * shy;
        d.swayAdd += .09F * wait - .11F * pulse(t, 64, 73, 81) + .12F * peek;
    }
}
