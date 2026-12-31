package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.util.math.MathHelper;

import static com.tetogotchi.client.render.TetoPoseAnimator.*;

/** Timings use the server's throw, shovel, pour, delivery and recovery phases. */
final class WinterActivityPose {
    private WinterActivityPose() {}

    static void apply(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress, w = env(u, .2F, .22F);
        var root = m.getRootPart();
        switch (s.action) {
            case SNOW_THROW -> {
                float draw = pulse(u, .02F, .36F, .57F), snap = pulse(u, .37F, 14F/24, .83F);
                float step = pulse(u, .18F, .53F, .87F);
                lean(root, -.115F*draw + .21F*snap);
                tilt(root, .11F*draw - .06F*step);
                m.body.yaw += .44F*draw - .32F*snap;
                m.head.pitch += .13F*draw - .21F*snap;
                m.leftLeg.pitch -= .34F*step;
                m.rightLeg.pitch += .17F*step;
                m.rightArm.originZ -= 1.5F*snap;
                blendArm(m.rightArm, -.62F-2.38F*draw-1.13F*snap, -.12F+.23F*draw, .73F*draw+.14F*snap, w);
                blendArm(m.leftArm, -1.13F*draw+.32F*snap, .26F, -.38F, w);
                d.swayAdd += .22F*(draw-snap);
            }
            case SNOW_SCOOP -> {
                float crouch=window(u,.01F,.27F,.35F,.58F),draw=pulse(u,.36F,.56F,.72F),release=pulse(u,.55F,23F/32,.93F);
                lean(root,.59F*crouch-.15F*draw+.23F*release);
                root.originY+=5.6F*crouch;
                m.body.yaw+=.27F*crouch+.54F*draw-.39F*release;
                m.head.pitch+=.44F*crouch-.18F*release;
                m.leftLeg.pitch-=.96F*crouch+.32F*release;
                m.rightLeg.pitch+=.99F*crouch+.28F*release;
                m.rightArm.originY+=2.6F*crouch;
                m.rightArm.originZ-=2.1F*(release+crouch);
                blendArm(m.rightArm,-.13F-.46F*crouch-2.96F*draw-1.46F*release,-.23F+.38F*draw,.52F*draw,w);
                blendArm(m.leftArm,-.96F*crouch-1.31F*draw+.24F*release,.38F,-.58F*crouch-.24F*draw,w);
                d.swayAdd+=.23F*(crouch-release);
            }
            case SNOW_DODGE -> {
                float load=pulse(u,0,.13F,.31F),duck=window(u,.11F,.34F,.64F,.96F),land=pulse(u,.54F,.76F,1);
                tilt(root,.14F*load-.43F*duck+.18F*land);
                lean(root,.3F*duck+.15F*land);
                root.originY+=1.32F*load+1.9F*duck+1.16F*land;
                m.head.roll+=.24F*duck;
                m.leftLeg.roll-=.69F*duck;
                m.rightLeg.roll+=.47F*land-.22F*duck;
                m.leftLeg.pitch-=.36F*land;
                m.rightLeg.pitch+=.47F*duck;
                blendArm(m.leftArm,-.31F-.83F*duck,.32F,-.55F*land-.47F*duck,w);
                blendArm(m.rightArm,-.72F+.51F*duck,-.24F,1.33F*duck,w);
                d.liftAdd+=.35F*land;
                d.swayAdd-=.4F*duck;
            }
            case SNOW_RUN_THROW -> {
                float stride=MathHelper.sin(4*6.283185F*u),draw=pulse(u,.08F,.39F,.64F),throwing=pulse(u,.4F,14F/22,.9F);
                lean(root,.21F*w+.18F*throwing);
                tilt(root,.15F*draw-.12F*throwing);
                root.originY-=.76F*Math.abs(stride)*w;
                m.body.yaw+=.58F*draw-.36F*throwing;
                m.leftLeg.pitch=.89F*stride*w;
                m.rightLeg.pitch=-.89F*stride*w;
                m.rightArm.originZ-=2.3F*throwing;
                blendArm(m.rightArm,-.81F-2.15F*draw-.96F*throwing,-.4F+.35F*draw,.76F*draw,w);
                blendArm(m.leftArm,-.46F-.61F*stride+.51F*throwing,.24F,-.4F,w);
                d.swayAdd+=.24F*(draw-throwing);
            }
            case SNOW_TUMBLE -> {
                tumble(m, u);
                d.spread += .25F*pulse(u, .12F, .38F, .83F);
                d.liftAdd += .26F*pulse(u, .25F, .51F, .89F);
            }
            case RINK_SHOVEL -> {
                float scoop = window(u, .09F, .42F, .51F, .82F), toss = pulse(u, .47F, .73F, .98F);
                lean(root, .32F*scoop - .07F*toss);
                root.originY += 2.25F*scoop;
                m.head.pitch += .36F*scoop;
                m.body.yaw += .26F*scoop - .32F*toss;
                m.rightLeg.pitch -= .48F*scoop;
                m.leftLeg.pitch += .46F*scoop;
                blendArm(m.rightArm, -.91F+.48F*scoop-1.1F*toss, -.32F-.39F*toss, .04F, w);
                blendArm(m.leftArm, -.68F-.18F*scoop-.73F*toss, .65F, -.23F, w);
                d.liftAdd -= .16F*scoop;
            }
            case RINK_BUILD -> {
                float stride=MathHelper.sin(u*6.283185F),pick=.5F+.5F*stride,reach=1-pick;
                lean(root,.16F+.12F*reach);
                root.originY+=.64F*reach;
                m.body.yaw+=.28F*(pick-reach);
                m.head.pitch+=.16F*pick+.32F*reach;
                m.leftLeg.roll-=.52F*stride;
                m.rightLeg.roll+=.52F*stride;
                m.rightArm.originZ-=1.8F*reach;
                blendArm(m.rightArm,-.65F-.72F*reach,-.4F+.3F*reach,.23F,1);
                blendArm(m.leftArm,-.52F-.76F*pick,.55F,-.22F,1);
                d.swayAdd+=.12F*(pick-reach);
            }
            case RINK_POUR -> {
                float lift = window(u, .02F, .3F, .65F, .98F), pour = pulse(u, .21F, 20F/36, .89F);
                lean(root, .18F*pour);
                tilt(root, -.07F*lift);
                m.body.yaw -= .14F*pour;
                m.head.pitch += .3F*pour;
                m.leftLeg.pitch -= .17F*lift;
                m.rightArm.originZ -= 1.8F*pour;
                blendArm(m.rightArm, -.43F-.92F*lift+.38F*pour, -.45F+.26F*pour, .98F*pour, w);
                blendArm(m.leftArm, -.36F-.61F*lift, .53F, -.45F*pour, w);
                d.swayAdd -= .14F*pour;
            }
            case SKATE_PAIR, SKATE_SOLO -> {
                if(s.standingOnSkates) {
                    root.originY-=2.26F;
                    m.leftLeg.yaw-=.2F;
                    m.rightLeg.yaw+=.2F;
                    break;
                }
                boolean pair = s.action == TetoAction.SKATE_PAIR;
                glide(m, u, pair, false);
                d.swayAdd += (pair ? .15F : .23F)*MathHelper.sin(u*6.283185F);
            }
            case LANTERN_WELCOME -> {
                float hold = window(u, .02F, .28F, .71F, .99F), step = pulse(u, .03F, .25F, .58F);
                tilt(root, -.08F*hold);
                m.head.roll += .125F*hold;
                m.rightLeg.pitch -= .21F*step;
                m.rightLeg.originY -= .75F*step;
                m.rightArm.originX -= .5F*hold;
                blendArm(m.rightArm, -.48F-.68F*hold, .52F, .41F*hold, w);
                blendArm(m.leftArm, -2.19F*hold, -.22F, -.54F-.19F*MathHelper.sin(u*22)*hold, w);
                d.liftAdd += .19F*step;
            }
            case SHARE_COCOA -> {
                float toast = pulse(u,.015F,.22F,.44F), sip = window(u,.29F,.51F,.68F,.92F);
                float swallow = pulse(u,.58F,.69F,.80F), settle = pulse(u,.69F,.82F,.98F);
                lean(root,.10F*toast-.045F*sip);
                tilt(root,.045F*w-.075F*settle);
                m.head.pitch += .16F*toast-.24F*sip+.12F*swallow;
                m.head.roll += .07F*toast-.08F*settle;
                m.rightArm.originY -= .7F*toast+1.92F*sip;
                m.rightArm.originZ -= .94F*toast;
                m.leftArm.originY -= 1.14F*sip;
                blendArm(m.rightArm,-1.02F-.42F*toast-.91F*sip,-.47F+.21F*toast,.13F+.1F*sip,w);
                blendArm(m.leftArm,-.89F-.36F*toast-.72F*sip,.50F,-.19F,w);
                m.leftLeg.roll -= .05F*toast;
                d.swayAdd -= .09F*(toast-settle);
                d.spinMul -= .54F*w;
            }
            case PACK_LUNCH -> {
                float check = pulse(u, .01F, .19F, .41F), hand = pulse(u, .2F, .54F, .85F);
                lean(root, .13F*check+.15F*hand);
                m.body.yaw += .18F*check;
                m.head.pitch += .34F*check-.11F*hand;
                m.leftLeg.pitch -= .22F*hand;
                blendArm(m.rightArm, -.62F-.36F*check-.84F*hand, -.26F-.35F*check, .11F, w);
                blendArm(m.leftArm, -.46F-.65F*check-.34F*hand, .46F, -.19F, w);
                d.liftAdd -= .13F*check;
            }
            default -> throw new IllegalArgumentException(s.action.name());
        }
    }

    static void tumble(BipedEntityModel<?> m, float u) {
        float drop = window(u, .06F, .34F, .6F, .99F), catchUp = pulse(u, .5F, .73F, .97F);
        float flail = pulse(u, .01F, .22F, .49F);
        var root = m.getRootPart();
        root.originY += 10.1F*drop;
        tilt(root, .11F*flail);
        m.body.pitch -= .22F*drop-.29F*catchUp;
        m.head.pitch += .27F*drop;
        m.leftLeg.pitch -= 1.43F*drop;
        m.rightLeg.pitch -= 1.27F*drop;
        m.leftLeg.yaw -= .22F*drop;
        m.rightLeg.yaw += .28F*drop;
        m.leftArm.pitch += .45F*drop-1.98F*flail-.88F*catchUp;
        m.rightArm.pitch += .72F*drop-2.22F*flail-1.21F*catchUp;
        m.rightArm.roll += .82F*flail+.19F*drop;
        m.leftArm.roll -= .72F*flail+.27F*drop;
    }

    static void glide(BipedEntityModel<?> m, float u, boolean pair, boolean owner) {
        float beat = MathHelper.sin(u*6.283185F), sweep = MathHelper.cos(u*6.283185F);
        var root = m.getRootPart();
        root.originY-=2.26F;
        lean(root, pair ? .105F : .17F);
        tilt(root, .075F*beat);
        m.head.pitch -= .08F;
        m.body.yaw += .13F*beat;
        m.leftLeg.pitch = .37F*beat;
        m.rightLeg.pitch = -.37F*beat;
        m.leftLeg.roll = -.28F*Math.max(0, sweep);
        m.rightLeg.roll = .28F*Math.max(0, -sweep);
        m.leftLeg.originY -= .82F*Math.max(0, beat);
        m.rightLeg.originY += .82F*Math.min(0, beat);
        blendArm(m.leftArm, -.54F+.32F*beat, .25F, pair && owner ? -1.26F : -.79F-.22F*sweep, 1);
        blendArm(m.rightArm, -.54F-.32F*beat, -.25F, pair && !owner ? 1.26F : .79F-.22F*sweep, 1);
    }
}
