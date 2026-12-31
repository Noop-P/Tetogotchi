package com.tetogotchi.client.render;

import com.tetogotchi.client.render.TetoPoseAnimator.Drill;
import com.tetogotchi.client.render.TetoPoseAnimator.Frame;
import com.tetogotchi.entity.TetoAction;
import net.minecraft.client.model.ModelPart;
import net.minecraft.util.math.MathHelper;

import static com.tetogotchi.client.render.TetoPoseAnimator.blendArm;
import static com.tetogotchi.client.render.TetoPoseAnimator.env;
import static com.tetogotchi.client.render.TetoPoseAnimator.lean;
import static com.tetogotchi.client.render.TetoPoseAnimator.mix;
import static com.tetogotchi.client.render.TetoPoseAnimator.partnerReach;
import static com.tetogotchi.client.render.TetoPoseAnimator.partnerStep;
import static com.tetogotchi.client.render.TetoPoseAnimator.pulse;
import static com.tetogotchi.client.render.TetoPoseAnimator.seg;
import static com.tetogotchi.client.render.TetoPoseAnimator.smooth;
import static com.tetogotchi.client.render.TetoPoseAnimator.tilt;
import static com.tetogotchi.client.render.TetoPoseAnimator.window;

/** Daily interactions use the same normalized server clock as the other one-shot clips. */
final class TetoDailyPoses {
    private static final float TAU = (float) (2 * Math.PI);

    private TetoDailyPoses() {}

    static void apply(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float hit = s.action.contact();
        // Keep the hold across beat boundaries. The renderer blends at entry and exit.
        float w = s.action.isPairDance() ? 1 : env(u, .21F, .22F);
        ModelPart root = m.getRootPart();
        switch (s.action) {
            case LEND_COAT, RETURN_COAT -> {
                boolean lending = s.action == TetoAction.LEND_COAT;
                float reach = lending ? window(u,.24F,.6F,.69F,.98F) : window(u,.02F,.2F,.4F,.72F);
                float collar = w * (1 - reach);
                root.pitch += .16F * reach;
                root.originZ -= 1.15F * reach;
                m.head.pitch += .32F * collar - .1F * reach;
                m.body.yaw += (lending ? .18F : -.13F) * collar;
                m.rightLeg.pitch -= .17F * reach;
                m.leftLeg.pitch += .14F * reach;
                blendArm(m.rightArm, -1.91F + .58F*reach, .91F - .62F*reach, -.19F, w);
                blendArm(m.leftArm, -1.68F + .4F*reach, -.78F + .5F*reach, .24F, w);
                d.swayAdd += .18F * MathHelper.sin(TAU*u) * w;
            }
            case LIGHT_FIREWORKS -> FireworkPose.apply(m, s, d);
            case BURN_FLINCH, BURN_CRADLE, BURN_WASH, BURN_WRAP, BURN_WATCH, BURN_ACHE,
                    BURN_REST, BURN_RISE, BURN_RETURN, BURN_CHEER -> {
                int mirror = s.burnHand.side > 0 ? -1 : 1;
                var hurt = mirror == 1 ? m.rightArm : m.leftArm;
                var support = mirror == 1 ? m.leftArm : m.rightArm;
                boolean flinch = s.action == TetoAction.BURN_FLINCH;
                float t = u * 46;
                float shock = flinch ? pulse(t,0,4,16) : 0;
                float catchHand = flinch ? smooth((t-7)/12) : s.fireworkScene || s.action == TetoAction.BURN_CRADLE ? 1 : w;
                float sit = switch (s.action) {
                    case BURN_FLINCH -> smooth((t-14)/9);
                    case BURN_CRADLE -> s.fireworkScene && s.rackZ < FireworkPose.PAD_Z-5 ? 1 : 0;
                    case BURN_WASH, BURN_WRAP -> s.fireworkScene ? 1 : 0;
                    case BURN_REST -> 1;
                    case BURN_RISE -> 1-smooth((u-.13F)/.83F);
                    default -> 0;
                };
                float rinse = s.action == TetoAction.BURN_WASH ? window(u,0,.28F,.75F,1) : 0;
                float wrap = s.action == TetoAction.BURN_WRAP ? w : 0;
                float turn = wrap * (float)Math.sin(u * TAU * 2);
                float sky = s.action == TetoAction.BURN_WATCH ? window(u,.22F,.63F,.84F,1) : 0;
                float ache = s.action == TetoAction.BURN_ACHE ? pulse(u,.1F,.38F,.91F) : 0;
                float shake = MathHelper.sin(s.age*1.24F) * (.095F*shock+.035F*catchHand+.055F*ache);
                if (flinch) {
                    // The last launch frame and the first startled frame share the same crouch and wrist.
                    float crouch = 1-smooth(t/4);
                    float land = pulse(t,11,14,20);
                    float air = seg(t,3,14);
                    float jump = 4*air*(1-air);
                    FireworkPose.crouch(m,crouch+.49F*land);
                    // Translation and landing height come from collision-checked entity movement.
                    root.originY -= .65F*jump;
                    m.leftLeg.pitch -= .43F*jump;
                    m.rightLeg.pitch += .64F*jump;
                    m.leftLeg.originY -= 1.2F*jump;
                    m.rightLeg.originY -= .53F*jump;
                    float recoil = window(t,0,3,8,18);
                    float brace = window(t,0,5,9,18);
                    lean(root,-.2F*jump);
                    m.head.pitch += .76F*crouch-.57F*recoil+.33F*land;
                    m.head.yaw -= mirror*.26F*crouch;
                    m.head.roll += mirror*(.12F*crouch-.14F*recoil);
                    hurt.originY -= 1.35F*recoil;
                    blendArm(hurt,-.68F-1.59F*recoil,mirror*(.06F-.4F*recoil),mirror*.48F*recoil,1);
                    blendArm(support,-.42F-.59F*brace,mirror*.18F,-mirror*(.48F+.68F*brace),1);
                    d.swayAdd += mirror*(.48F*jump-.39F*land);
                    d.liftAdd += .53F*jump-.38F*land-.27F*crouch;
                    TetoPoseAnimator.tear(m.leftTear,u,.14F,0);
                    TetoPoseAnimator.tear(m.rightTear,u,.21F,0);
                }
                lean(root,.09F*catchHand+.12F*ache-.22F*sky);
                tilt(root,-mirror*(.08F*ache+.03F*catchHand));
                m.head.pitch += .51F*catchHand-1.24F*sky+.14F*ache;
                m.head.yaw -= mirror*(.29F*catchHand-.4F*sky);
                m.head.roll += mirror*(shake-.12F*ache);
                blendArm(hurt,-1.45F+.46F*rinse+shake-.13F*ache,mirror*(-.32F+.25F*rinse),-mirror*.08F,catchHand);
                blendArm(support,-1.24F+.26F*rinse+.18F*turn+shake,mirror*(.83F-.32F*rinse),mirror*(-.24F+.24F*turn),catchHand);
                if (sit>0) {
                    float breath = MathHelper.sin(s.age*.19F);
                    FireworkPose.seat(m,sit);
                    m.head.pitch -= (.1F+.04F*breath)*sit;
                    m.head.yaw += mirror*.09F*breath*sit;
                    if (s.action==TetoAction.BURN_REST) {
                        m.head.pitch=.18F+.024F*breath;
                        m.head.yaw=.036F*MathHelper.sin(u*TAU);
                        m.head.roll=mirror*.038F*breath;
                        blendArm(support,-1.07F,mirror*.69F,-mirror*.12F,1);
                    }
                    m.body.pitch += (.07F+.025F*breath)*sit;
                    m.head.originZ -= (.74F+.22F*breath)*sit;
                    if (s.action==TetoAction.BURN_RISE) {
                        float push = pulse(u,0,.28F,.92F);
                        blendArm(support,.52F,0,-mirror*.21F,push);
                        lean(root,.24F*push);
                    }
                }
                if (s.action==TetoAction.BURN_RETURN) {
                    float stride = MathHelper.sin(u*TAU*2), lift = Math.abs(stride);
                    m.rightLeg.pitch += .53F*stride;
                    m.leftLeg.pitch -= .53F*stride;
                    m.leftLeg.originY -= 1.36F*Math.max(0,stride);
                    m.rightLeg.originY -= 1.36F*Math.max(0,-stride);
                    root.originY -= .53F*lift;
                    m.body.yaw += .1F*stride;
                    m.head.pitch -= .39F*smooth(u*3);
                    blendArm(support,-.47F-mirror*.36F*stride,0,-mirror*.26F,w);
                    if (s.handDelta!=null) WinterPartner.grip(m,s.handDelta,s.bodyYaw,mirror,u,true);
                    d.swayAdd += .28F*stride;
                }
                if (s.action==TetoAction.BURN_WATCH) {
                    float reach = window(u,0,.2F,.29F,.55F);
                    FireworkPose.crouch(m, .87F*reach);
                    blendArm(support,-.88F,mirror*.12F,-mirror*.12F,reach);
                    m.head.pitch += .27F*reach;
                    blendArm(support,-2.16F,0,-mirror*.4F,sky);
                }
                if (s.action==TetoAction.BURN_CHEER) {
                    float hop = pulse(u,.07F,.21F,.36F)+.63F*pulse(u,.39F,.52F,.67F);
                    float dip = pulse(u,0,.06F,.14F)+pulse(u,.31F,.38F,.46F)+pulse(u,.62F,.7F,.85F);
                    FireworkPose.crouch(m,.39F*dip);
                    root.originY -= 4.42F*hop;
                    m.head.pitch -= .42F*w + .69F*hop;
                    m.head.roll += mirror*.19F*hop;
                    m.leftLeg.pitch += .43F*hop;
                    m.rightLeg.pitch -= .22F*hop;
                    blendArm(support,-2.64F-.33F*hop,mirror*.12F,-mirror*.59F,w);
                    d.liftAdd += .43F*hop;
                }
                d.swayAdd += mirror*(.22F*shock + shake);
                d.liftAdd += .22F*sky-.19F*ache;
            }
            case RETCH -> {
                float bend = window(u,.04F,.32F,.72F,.99F);
                float heave = pulse(u,.24F,.39F,.55F) + .64F*pulse(u,.51F,.64F,.78F);
                float wipe = pulse(u,.68F,.83F,1);
                root.originY += 2.2F*bend + heave;
                lean(root,.52F*bend+.29F*heave);
                tilt(root,.13F*bend);
                m.leftLeg.pitch -= .33F*bend;
                m.rightLeg.pitch += .37F*bend;
                m.head.pitch += .31F*bend+.26F*heave;
                m.head.yaw += .45F*bend;
                blendArm(m.leftArm,-.54F-.3F*heave,.83F,-.35F,w);
                blendArm(m.rightArm,-1.12F-.94F*wipe+.63F*bend,-.61F+.38F*bend,.21F,w);
                d.liftAdd -= .4F*heave;
                m.mouth.visible = heave>.25F;
            }
            case REFUSE_MEAL -> {
                float push = window(u,.16F,.38F,.74F,.95F);
                lean(root,-.13F*push);
                m.body.yaw += .16F*w;
                m.head.yaw += .27F*(float)Math.sin(TAU*u*1.5F)*w;
                m.head.pitch -= .14F*w;
                m.rightLeg.pitch += .17F*push;
                blendArm(m.rightArm,-.7F-.95F*push,-.11F,.14F,w);
                blendArm(m.leftArm,-.8F,.72F,-.48F,w);
                d.swayAdd += .17F*push;
            }
            case TRIM_TREE -> {
                float bend = window(u, .12F, .42F, .59F, .87F);
                float low = bend * (1 - s.treeHeight);
                float reach = pulse(u, .21F, hit, .71F);
                float check = pulse(u, .6F, .79F, .98F);
                float tuck = pulse(u, .03F, .22F, .43F);
                root.originY += 3.9F * low;
                lean(root, .12F * bend + .26F * low - .075F * check);
                tilt(root, .075F * reach - .08F * check);
                m.head.pitch += .34F * low + .22F * tuck - .24F * check;
                m.head.roll -= .18F * check;
                m.body.yaw -= .18F * reach;
                m.rightLeg.pitch -= .63F * low + .16F * reach;
                m.leftLeg.pitch += .58F * low;
                m.leftLeg.yaw -= .18F * bend;
                m.rightArm.originZ -= 1.6F * reach;
                blendArm(m.rightArm, -.77F - .59F * tuck - .84F * reach + .98F * low, -.37F, .14F * check, w);
                blendArm(m.leftArm, -.56F - .92F * reach + .65F * low, .48F, -.48F * check, w);
                d.swayAdd += .12F * check;
                d.liftAdd -= .22F * low;
            }
            case NEW_YEAR_GIFT -> {
                float hide = pulse(u, 0, .15F, .36F);
                float give = window(u, .17F, hit, .565F, .81F);
                float nod = pulse(u, .55F, .675F, .84F);
                float smile = pulse(u, .64F, .81F, 1);
                tilt(root, -.08F * hide + .05F * smile);
                lean(root, .16F * give + .045F * nod);
                m.body.yaw += .33F * hide - .09F * give;
                m.head.pitch += .18F * hide - .18F * give + .24F * nod;
                m.head.roll += .18F * smile;
                m.leftLeg.yaw -= .14F * give;
                m.rightLeg.pitch -= .19F * give;
                m.rightArm.originZ -= 2.1F * give;
                m.leftArm.originZ -= 1.3F * give;
                blendArm(m.rightArm, -.42F + .87F * hide - 1.02F * give, -.43F + .21F * give, .12F * give, w);
                blendArm(m.leftArm, -.8F - .48F * give - .3F * smile, .35F, -.47F * smile, w);
                d.spread += .15F * smile;
                d.liftAdd += .14F * give;
            }
            case SNEEZE, COUGH, SIP_TEA, FEED_SPOON, TUCK_IN, COOL_CLOTH, CHECK_FEVER -> nursing(m, s, d);
            case INVITE_DANCE -> {
                float bow=pulse(u,.06F,.29F,.59F);
                float offer=window(u,.21F,.49F,.79F,1F);
                lean(root,.19F*bow);
                m.head.pitch+=.14F*bow-.11F*offer;
                m.body.yaw-=.19F*offer;
                m.leftLeg.pitch+=.23F*bow;
                m.rightLeg.pitch-=.13F*bow;
                blendArm(m.rightArm,-.41F-.88F*offer,-.14F,.57F*offer,w);
                blendArm(m.leftArm,-.74F,-.09F,-.74F*bow,w);
                d.liftAdd+=.16F*offer;
            }
            case WALTZ -> {
                float rise=MathHelper.sin(TAU*u*2)*w, sweep=MathHelper.sin(TAU*u)*w;
                root.originY-=.46F*(w+rise);
                tilt(root,.10F*sweep);
                m.body.yaw+=.19F*sweep;
                m.head.roll-=.06F*sweep;
                m.leftLeg.pitch+=.26F*rise;
                m.rightLeg.pitch-=.26F*rise;
                m.leftLeg.yaw-=.2F*sweep;
                blendArm(m.rightArm,-1.46F-.11F*rise,-.2F,.43F+.15F*sweep,w);
                blendArm(m.leftArm,-1.28F,.47F,-.24F,w);
                d.swayAdd+=.19F*sweep;
            }
            case QUICK_STEP -> {
                float skip=MathHelper.sin(TAU*u*2)*w, rock=MathHelper.sin(TAU*u)*w;
                root.originY-=1.08F*skip*skip;
                lean(root,.12F*w-.04F*skip);
                m.head.pitch+=.14F*skip;
                m.body.yaw-=.25F*rock;
                m.leftLeg.pitch+=.49F*skip;
                m.rightLeg.pitch-=.49F*skip;
                m.leftLeg.roll-=.13F*rock;
                m.rightLeg.roll+=.13F*rock;
                blendArm(m.rightArm,-1.13F-.3F*rock,-.24F,.31F,w);
                blendArm(m.leftArm,-1.27F+.22F*rock,.35F,-.43F-.33F*skip,w);
                d.liftAdd+=.23F*skip;
            }
            case SLOW_SWAY -> {
                float sway=MathHelper.sin(TAU*u)*w;
                tilt(root,.11F*sway);
                lean(root,.084F*w);
                m.head.roll-=.22F*w+.06F*sway;
                m.head.pitch+=.09F*w;
                m.body.yaw+=.1F*sway;
                m.leftLeg.roll-=.064F*sway;
                m.rightLeg.roll-=.064F*sway;
                blendArm(m.rightArm,-1.39F,-.45F,.09F,w);
                blendArm(m.leftArm,-1.53F,.4F,-.18F,w);
                d.swayAdd+=.09F*sway;
            }
            case UNDERARM_TURN -> {
                float spin=smooth(seg(u,.1F,.91F)), toe=pulse(u,.08F,.51F,.92F);
                root.yaw+=TAU*spin;
                root.originY-=.74F*toe;
                m.head.yaw-=.24F*MathHelper.sin(TAU*spin);
                m.leftLeg.pitch+=.3F*toe;
                m.rightLeg.roll+=.14F*toe;
                blendArm(m.rightArm,-1.47F-1.39F*toe,-.3F,.22F,w);
                blendArm(m.leftArm,-.59F,.21F,-1.04F*toe,w);
                d.spread+=.32F*toe;
            }
            case HOME_WELCOME -> {
                float notice = pulse(u, 0, .14F, .4F);
                float open = window(u, .14F, .36F, .58F, .85F);
                float beckon = pulse(u, .49F, .69F, .9F);
                float land = pulse(u, .39F, .53F, .73F);
                tilt(root, .055F * notice - .04F * open);
                lean(root, .08F * open + .05F * land);
                m.head.yaw += .54F * notice;
                m.head.pitch += .14F * notice - .25F * open + .17F * land;
                m.body.yaw += .32F * pulse(u, .045F, .21F, .51F);
                m.rightLeg.pitch -= .35F * open;
                m.rightLeg.originY -= 1.13F * pulse(u, .12F, .29F, .46F);
                m.leftLeg.yaw -= .19F * w;
                blendArm(m.rightArm, -.47F - .85F * open - .84F * beckon, .68F * open - .36F * beckon, .59F, w);
                blendArm(m.leftArm, -.73F * open - 1.23F * beckon, -.59F * open + .88F * beckon, -.74F * open, w);
                d.spread += .27F * pulse(u, .24F, .45F, .72F);
                d.swayAdd -= .24F * notice;
            }
            case BIRTHDAY_CAKE -> {
                float dip = window(u, .12F, .47F, .58F, .84F);
                float offer = pulse(u, .28F, hit, .78F);
                float delight = pulse(u, .61F, .82F, 1);
                root.originY += 3.2F * dip - .7F * delight;
                lean(root, .32F * dip);
                m.body.pitch += .25F * dip;
                m.head.pitch += .43F * dip - .18F * delight;
                m.head.roll -= .16F * delight;
                m.leftLeg.pitch -= .59F * dip;
                m.rightLeg.pitch += .68F * dip;
                m.rightArm.originY += 1.8F * offer;
                m.leftArm.originY += 1.4F * offer;
                blendArm(m.rightArm, -1.32F + .76F * offer, -.42F + .21F * offer, .28F * delight, w);
                blendArm(m.leftArm, -1.19F + .69F * offer, .48F, -.54F * delight, w);
                d.spread += .22F * delight;
            }
            case SHARE_MEAL -> {
                // A short serving is handed over. At the shared table she takes a bite herself.
                boolean serving = s instanceof Frame f && f.duration == 42;
                float lift = window(u, .04F, .27F, .73F, .96F);
                float offer = pulse(u, .18F, hit, .66F);
                float bite = serving ? 0 : pulse(u, .51F, .73F, .92F);
                float nod = pulse(u, .68F, .81F, 1);
                lean(root, .14F * offer + .055F * nod);
                m.head.pitch += .23F * lift - .26F * offer + .13F * nod;
                m.head.roll -= .13F * nod;
                m.body.yaw -= .12F * offer;
                m.rightArm.originZ -= 1.67F * offer - 1.12F * bite;
                m.rightArm.originY -= .6F * bite;
                blendArm(m.rightArm, -.88F - .49F * offer - .99F * bite, -.57F + .29F * offer, .09F, lift);
                blendArm(m.leftArm, -.84F - .28F * offer + .38F * bite, .61F, -.08F, window(u, .1F, .32F, .59F, .88F));
                m.rightLeg.pitch -= .17F * offer;
                d.liftAdd -= .14F * nod;
            }
            case TEND_FLOWER -> {
                float kneel = window(u, .05F, .34F, .69F, .97F);
                float place = pulse(u, .2F, hit, .58F);
                float brush = pulse(u, .46F, .63F, .82F);
                float admire = pulse(u, .67F, .81F, 1);
                root.originY += 2.42F * kneel;
                lean(root, .21F * kneel);
                m.leftLeg.pitch -= .64F * kneel;
                m.rightLeg.pitch += .67F * kneel;
                m.body.pitch += .22F * kneel;
                m.head.pitch += .38F * w + .17F * place;
                m.head.roll += .22F * admire;
                m.rightArm.originY += 1.4F * place;
                blendArm(m.rightArm, -1.08F + .56F * place - .21F * brush, -.58F + .51F * brush, .12F, w);
                blendArm(m.leftArm, -.35F - .59F * brush, .28F + .26F * brush, -.17F, kneel);
                d.liftAdd -= .3F * kneel - .16F * admire;
            }
            case WINDOW_RAIN -> {
                float glass = window(u, .09F, .29F, .71F, .91F);
                float drop = smooth(seg(u, .3F, .69F));
                float trace = MathHelper.sin(TAU * drop) * glass;
                float sigh = pulse(u, .62F, .8F, 1);
                lean(root, .055F * glass + .04F * sigh);
                tilt(root, .04F * w);
                m.head.pitch += (-.32F + .55F * drop) * w;
                m.head.yaw += .15F * trace - .23F * sigh;
                m.body.yaw += .19F * glass;
                m.leftArm.originY += (2.5F * drop - 1.2F) * glass;
                blendArm(m.leftArm, -2.06F + .65F * drop, .25F + .19F * trace, -.07F, glass);
                blendArm(m.rightArm, -1.04F + .18F * sigh, -1.07F, -.11F, w);
                m.rightLeg.pitch += .14F * glass;
                d.swayAdd += .09F * trace - .12F * sigh;
            }
            case DESK_NAP -> {
                float sit = window(u, 0, .22F, .84F, 1);
                float droop = pulse(u, .07F, .18F, .27F);
                float rest = window(u, .19F, .37F, .77F, .91F);
                float breath = MathHelper.sin(TAU * 2 * seg(u, .35F, .79F)) * rest;
                float wake = pulse(u, .76F, .88F, 1);
                root.originY += 12 * (1 - MathHelper.cos(.9F * sit));
                m.leftLeg.pitch -= .9F * sit;
                m.rightLeg.pitch -= .93F * sit;
                m.body.pitch += .46F * rest;
                m.head.originZ -= 3.25F * rest;
                m.head.originY += 1.87F * rest + .13F * breath;
                m.head.pitch += .42F * droop + .58F * rest - .16F * wake;
                m.head.roll -= .39F * rest;
                m.leftArm.originZ -= 2.47F * sit;
                m.rightArm.originZ -= 1.28F * sit;
                blendArm(m.leftArm, -1.39F, 1.08F, .13F, sit);
                blendArm(m.rightArm, -1.57F + .38F * wake, -1.12F, -.08F, window(u, .05F, .26F, .76F, .96F));
                d.liftAdd -= .39F * rest - .21F * wake;
                d.swayMul -= .8F * rest;
            }
            case GOODNIGHT_CHEEK -> {
                float glance = pulse(u, 0, .19F, .37F);
                float peck = window(u, .29F, hit, .55F, .72F);
                float linger = window(u, .11F, .36F, .6F, .88F);
                float shy = pulse(u, .58F, .78F, 1);
                partnerStep(m, partnerReach(s.partnerDistance, .68F), true, window(u, .13F, .4F, .72F, .98F),
                        window(u, .26F, hit, .58F, .86F));
                tilt(root, -.085F * peck);
                m.head.originX -= 1.31F * peck;
                m.head.pitch += .18F * glance - .26F * peck + .22F * shy;
                m.head.yaw += .23F * glance - .34F * peck + .41F * shy;
                m.head.roll -= .27F * peck;
                m.body.yaw += .18F * linger;
                blendArm(m.leftArm, -1.48F, .27F, -.26F, linger);
                blendArm(m.rightArm, -1.28F - .69F * shy, -.79F + .52F * shy, .08F, w);
                d.swayAdd += .21F * pulse(u, .39F, .61F, .86F);
            }
            case GOODNIGHT_LIPS -> {
                float breathe = pulse(u, 0, .15F, .3F);
                float close = window(u, .18F, hit, .63F, .8F);
                float hold = window(u, .11F, .32F, .72F, .96F);
                float soften = pulse(u, hit, .55F, .76F);
                float nod = pulse(u, .71F, .87F, 1);
                partnerStep(m, partnerReach(s.partnerDistance, .692F), false, window(u, .08F, .29F, .78F, 1),
                        window(u, .21F, hit, .64F, .87F));
                root.originY += .32F * breathe - .64F * close;
                m.body.pitch += .055F * hold;
                m.head.pitch = mix(m.head.pitch + .13F * breathe, -.24F, close) + .26F * nod;
                m.head.roll += .27F * close - .07F * soften - .12F * nod;
                m.head.yaw = mix(m.head.yaw, -.075F, close);
                m.leftArm.originY -= .87F * soften;
                blendArm(m.leftArm, -1.72F - .13F * soften, .23F, -.17F, hold);
                blendArm(m.rightArm, -1.09F - .24F * close, -.39F, .23F, window(u, .16F, hit, .67F, .92F));
                d.spinMul -= .55F * close;
                d.liftAdd -= .23F * soften;
            }
            case BACK_HUG -> {
                float sneak = pulse(u, 0, .15F, .33F);
                float wrap = window(u, .13F, hit, .75F, .93F);
                float peek = window(u, .29F, .49F, .69F, .91F);
                float rock = MathHelper.sin(TAU * seg(u, hit, .8F)) * wrap;
                partnerStep(m, partnerReach(s.partnerDistance, .54F), true, window(u, 0, .22F, .81F, 1),
                        window(u, .1F, hit, .75F, .95F));
                tilt(root, .068F * peek + .018F * rock);
                m.body.pitch += .13F * sneak + .07F * wrap;
                m.head.originX += 1.85F * peek;
                m.head.pitch += .24F * sneak + .09F * peek;
                m.head.roll += .32F * peek + .055F * rock;
                m.rightArm.originZ -= 1.74F * wrap;
                m.leftArm.originZ -= 2.18F * wrap;
                m.leftArm.originY += 1.39F * wrap;
                blendArm(m.rightArm, -1.16F - .07F * rock, .53F * sneak - .31F * wrap, .22F, w);
                blendArm(m.leftArm, -1.09F + .07F * rock, -.52F * sneak + .37F * wrap, -.12F, w);
                d.swayAdd += .16F * rock;
            }
            case FIX_HELMET -> {
                float inspect = pulse(u, 0, .16F, .35F);
                float grip = window(u, .16F, hit, .65F, .86F);
                float square = pulse(u, hit, .54F, .67F);
                float pat = pulse(u, .62F, .72F, .83F);
                partnerStep(m, partnerReach(s.partnerDistance, .81F), true, window(u, .04F, .28F, .8F, 1),
                        window(u, .18F, hit, .68F, .92F));
                root.originY -= .66F * grip;
                m.head.pitch -= .34F * w - .12F * pat;
                m.head.roll += .29F * inspect - .12F * square;
                m.leftArm.originY -= 1.16F * grip - .69F * square;
                m.rightArm.originY -= .75F * grip + .62F * square;
                blendArm(m.leftArm, -2.03F, .12F + .21F * square, -.11F, grip);
                blendArm(m.rightArm, -2.04F + .24F * pat, -.17F + .17F * square, .16F, window(u, .1F, .36F, .75F, .95F));
                d.liftAdd -= .17F * pulse(u, .24F, .46F, .7F);
            }
            case FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS -> fishing(m, s, d);
            case LEAD_WAVE, PICNIC, PICK_SOUVENIR, PICNIC_KISS -> outing(m, s, d);
            case CONSOLE_HUG, LISTEN_CLOSE, GIVE_SPACE, SCARED, TOUCH_SHOULDER -> support(m, s, d);
            default -> conversation(m, s, d);
        }
    }

    static void nursing(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress, w = env(u, .23F, .24F);
        ModelPart root = m.getRootPart();
        switch (s.action) {
            case SNEEZE -> {
                float inhale = pulse(u, .02F, .31F, .448F), sneeze = pulse(u, .338F, .48F, .726F);
                lean(root, -.086F * inhale + .192F * sneeze);
                m.head.pitch += .46F * sneeze - .32F * inhale;
                m.head.yaw -= .53F * w;
                m.body.yaw -= .21F * w;
                blendArm(m.rightArm, -2.32F - .19F * sneeze, -.72F, -.16F, window(u, .13F, .365F, .69F, .95F));
                blendArm(m.leftArm, -.46F, .28F, -.35F - .29F * sneeze, w);
                m.rightLeg.pitch -= .18F * sneeze;
                d.liftAdd += .36F * inhale - .47F * sneeze;
            }
            case COUGH -> {
                float cough = pulse(u, .245F, .345F, .49F) + .78F * pulse(u, .492F, .59F, .775F);
                lean(root, .052F * w + .097F * cough);
                m.head.pitch += .184F * w + .24F * cough;
                m.head.roll += .093F * w;
                blendArm(m.leftArm, -2.34F + .12F * cough, .64F, -.08F, w);
                blendArm(m.rightArm, -.65F - .13F * cough, -.68F, .22F, w);
                d.swayAdd -= .22F * cough;
            }
            case SIP_TEA -> {
                float sip = window(u, .27F, .445F, .62F, .81F), swallow = pulse(u, .52F, .61F, .706F);
                m.head.pitch += .22F * w - .38F * sip + .08F * swallow;
                m.head.roll -= .05F * sip;
                m.rightArm.originY -= 1.85F * sip;
                blendArm(m.rightArm, -1.12F - .79F * sip, -.48F, .17F, w);
                blendArm(m.leftArm, -1.04F - .52F * sip, .51F, -.16F, w);
                d.spinMul -= .67F * w;
            }
            case FEED_SPOON -> {
                float taste = pulse(u, .18F, .36F, .5F) + pulse(u, .525F, .665F, .828F);
                m.head.originZ -= .87F * taste;
                m.head.pitch += .14F * w + .17F * taste;
                m.head.roll += .105F * pulse(u, .73F, .86F, 1);
                blendArm(m.leftArm, -1.12F, .39F, -.09F, w);
                blendArm(m.rightArm, -.63F - .23F * taste, -.31F, .18F, w);
                d.swayAdd += .13F * taste;
            }
            case TUCK_IN -> {
                float fold = window(u, .22F, .525F, .692F, .945F);
                m.body.roll -= .09F * fold;
                m.head.pitch += .26F * w;
                m.head.roll -= .19F * fold;
                m.leftLeg.pitch += .15F * fold;
                blendArm(m.rightArm, -.79F - .63F * fold, -.69F, .25F, w);
                blendArm(m.leftArm, -.72F - .47F * fold, .59F, -.29F, window(u, .08F, .33F, .806F, 1));
                d.liftAdd -= .27F * fold;
            }
            case COOL_CLOTH -> {
                float cool = window(u, .245F, .416F, .685F, .91F);
                m.head.pitch -= .25F * cool;
                m.head.roll += .08F * pulse(u, .51F, .73F, .94F);
                m.rightArm.originY -= 1.04F * cool;
                blendArm(m.rightArm, -1.41F - 1.31F * cool, -.46F, .19F, w);
                blendArm(m.leftArm, -.38F, .14F, -.26F, w);
                d.spinMul -= .52F * w;
            }
            case CHECK_FEVER -> {
                float touch = window(u, .236F, .45F, .73F, .937F);
                m.head.pitch -= .31F * touch;
                m.head.yaw += .184F * pulse(u, 0, .175F, .43F);
                m.head.originZ -= .72F * touch;
                m.body.pitch += .068F * touch;
                blendArm(m.leftArm, -1.36F - .34F * touch, .22F, -.14F, w);
                blendArm(m.rightArm, -.32F, -.13F, .17F, w);
                d.swayAdd += .14F * touch;
            }
            default -> throw new IllegalArgumentException(s.action.name());
        }
    }

    private static void fishing(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float hit = s.action.contact();
        ModelPart root = m.getRootPart();
        // The casting follow-through, waiting and the first pull share a resting grip.
        float grip = 1, rod = -1.03F, wrist = -.2F, reel = -.86F, turn = -.16F;
        switch (s.action) {
            case FISH_CAST -> {
                float wind = pulse(u, 0, .25F, hit);
                float cast = pulse(u, .26F, hit, .73F);
                float follow = pulse(u, hit, .63F, 1);
                grip = smooth(seg(u, 0, .24F));
                lean(root, -.12F * wind + .18F * cast);
                turn += .61F * wind - .28F * cast;
                rod -= 1.65F * wind + .49F * cast - .33F * follow;
                wrist += .39F * wind - .09F * cast;
                reel += .68F * cast;
                m.rightArm.originZ -= 1.92F * cast;
                m.head.pitch -= .2F * cast - .29F * follow;
                m.leftLeg.pitch -= .29F * cast;
                m.rightLeg.yaw += .25F * wind;
                d.swayAdd += .29F * pulse(u, .32F, .55F, .85F);
            }
            case FISH_WAIT -> {
                float watch = env(u, .14F, .18F);
                float drift = MathHelper.sin(TAU * 2 * u) * watch;
                float tug = pulse(u, .32F, .4F, .49F) + .63F * pulse(u, .73F, .79F, .87F);
                tilt(root, .033F * drift);
                lean(root, .062F * watch + .04F * tug);
                m.head.pitch += .29F * watch + .11F * tug;
                m.head.yaw += .23F * drift;
                rod += .055F * drift - .16F * tug;
                wrist -= .06F * drift;
                reel -= .14F * tug;
                m.leftLeg.yaw -= .19F * watch;
                d.swayAdd -= .065F * drift;
            }
            case FISH_REEL -> {
                float hook = pulse(u, .025F, .22F, .39F);
                float pull = pulse(u, .25F, hit, .79F);
                float wind = window(u, .19F, .34F, .61F, .78F);
                float crank = TAU * 2 * smooth(seg(u, .2F, .78F));
                grip = 1 - smooth(seg(u, .77F, 1));
                lean(root, -.16F * hook - .09F * pull);
                turn += .32F * pull;
                rod -= 1.17F * hook + .86F * pull;
                reel -= .54F * wind + .23F * MathHelper.sin(crank) * wind;
                m.leftArm.originZ -= 1.2F * MathHelper.cos(crank) * wind;
                m.rightArm.originY -= .94F * pull;
                m.head.pitch += .27F * wind - .29F * pulse(u, .61F, .78F, 1);
                m.rightLeg.pitch += .33F * pull;
                m.leftLeg.yaw -= .22F * hook;
                d.liftAdd += .24F * hook - .12F * pull;
            }
            case FISH_MISS -> {
                float slip = pulse(u, 0, .18F, .39F);
                float inspect = window(u, .15F, .38F, .56F, .74F);
                float slump = pulse(u, .45F, .7F, 1);
                grip = 1 - smooth(seg(u, .55F, .93F));
                lean(root, -.115F * slip + .1F * slump);
                rod -= .77F * slip + .58F * inspect;
                wrist += .52F * inspect;
                reel -= 1.05F * inspect;
                m.body.pitch += .18F * slump;
                m.leftArm.originY += .83F * slump;
                m.rightArm.originY += .94F * slump;
                m.head.roll -= .27F * inspect;
                m.head.pitch += .46F * slump - .2F * slip;
                m.leftLeg.pitch += .19F * slip;
                d.liftAdd -= .31F * slump;
            }
            default -> throw new IllegalArgumentException(s.action.name());
        }
        m.body.yaw += turn * grip;
        blendArm(m.rightArm, rod, wrist, .16F, grip);
        blendArm(m.leftArm, reel, .63F, -.1F, grip);
    }

    private static void outing(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float hit = s.action.contact();
        ModelPart root = m.getRootPart();
        switch (s.action) {
            case LEAD_WAVE -> {
                float turn = window(u, .05F, .27F, .65F, .94F);
                float look = window(u, 0, .19F, .56F, .8F);
                float come = pulse(u, .22F, .39F, .54F) + .83F * pulse(u, .5F, .64F, .79F);
                float step = pulse(u, .58F, .79F, 1);
                root.yaw -= .39F * turn;
                m.body.yaw += .58F * look;
                m.head.yaw += .92F * look;
                m.head.pitch += .19F * come;
                m.rightArm.originZ += 1.41F * come;
                blendArm(m.rightArm, -1.24F - 1.03F * come, .78F - .59F * come, .59F, turn);
                blendArm(m.leftArm, -.71F * step, -.2F, -.25F, turn);
                m.leftLeg.pitch -= .47F * step;
                m.rightLeg.pitch += .3F * step;
                d.swayAdd += .23F * pulse(u, .14F, .37F, .68F) - .14F * step;
            }
            case PICNIC -> {
                float sit = window(u, .04F, .28F, .76F, .99F);
                float bite = window(u, .42F, .59F, .67F, .79F);
                float pat = pulse(u, .3F, .4F, .49F) + .79F * pulse(u, .49F, .56F, .65F);
                float relax = pulse(u, .48F, .67F, .86F);
                root.originY += 12 * (1 - MathHelper.cos(1.35F * sit));
                m.leftLeg.pitch -= 1.35F * sit;
                m.leftLeg.yaw -= .53F * sit;
                m.rightLeg.pitch -= 1.4F * sit;
                m.rightLeg.yaw += .27F * sit;
                m.body.pitch -= .17F * relax;
                m.head.pitch += .24F * pat - .32F * relax + .39F * bite;
                m.head.yaw -= .44F * sit - .27F * relax;
                m.leftArm.originY += .88F * pat;
                blendArm(m.leftArm, -.46F + .38F * pat, -.71F, -.61F + .34F * pat, sit);
                m.rightArm.originZ += 1.25F * bite;
                blendArm(m.rightArm, -.87F - 1.02F * bite, -.46F, .1F, window(u, .08F, .26F, .78F, .95F));
                d.liftAdd -= .18F * sit + .11F * pat;
            }
            case PICK_SOUVENIR -> {
                float see = pulse(u, 0, .19F, .5F);
                float down = pulse(u, .12F, hit, .72F);
                float hold = window(u, .2F, hit, .84F, 1);
                float examine = pulse(u, .51F, .74F, .96F);
                root.originY += 4.1F * down;
                lean(root, .31F * down);
                m.leftLeg.pitch += .87F * down;
                m.rightLeg.pitch -= .86F * down;
                m.body.yaw -= .28F * down;
                m.head.pitch += .52F * see + .37F * down + .12F * examine;
                m.head.roll += .21F * examine;
                m.rightArm.originY += 2.5F * down - .78F * examine;
                blendArm(m.rightArm, -.89F + .72F * down - .99F * examine, -.36F, .05F, hold);
                blendArm(m.leftArm, .39F * down - 1.03F * examine, .55F * examine, -.61F * down, env(u, .32F, .23F));
                d.swayAdd -= .19F * pulse(u, .34F, .56F, .8F);
            }
            case PICNIC_KISS -> {
                float laugh = pulse(u, .02F, .16F, .33F);
                float tip = window(u, .24F, hit, .6F, .79F);
                float balance = pulse(u, .32F, .55F, .84F);
                float away = pulse(u, .61F, .81F, 1);
                partnerStep(m, partnerReach(s.partnerDistance, .69F), false, window(u, .16F, .38F, .76F, .98F),
                        window(u, .28F, hit, .64F, .89F));
                tilt(root, -.056F * tip + .04F * away);
                root.originY -= .94F * balance;
                m.body.yaw += .26F * tip;
                m.head.pitch = mix(m.head.pitch + .21F * laugh, -.28F, tip) + .19F * away;
                m.head.roll -= .37F * tip - .26F * away;
                m.head.yaw -= .33F * laugh - .12F * tip;
                m.rightLeg.pitch += .63F * balance;
                blendArm(m.leftArm, -1.61F, .23F, -.22F, window(u, .14F, .4F, .67F, .91F));
                blendArm(m.rightArm, .58F * balance - .92F * away, .37F, .86F * balance, env(u, .3F, .18F));
                d.spread += .24F * pulse(u, .4F, .65F, .83F);
            }
            default -> throw new IllegalArgumentException(s.action.name());
        }
    }

    private static void support(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float hit = s.action.contact();
        ModelPart root = m.getRootPart();
        switch (s.action) {
            case CONSOLE_HUG -> {
                // 110 ticks: close at 22, keep the lower arm steady while the upper palm pats twice.
                float invite = pulse(u, 0, .09F, hit);
                float wrap = window(u, .07F, hit, .84F, .98F);
                float rest = window(u, .2F, .34F, .74F, .91F);
                float pat = pulse(u, .29F, .37F, .46F) + .78F * pulse(u, .47F, .55F, .65F);
                float calm = pulse(u, .53F, .71F, .87F);
                float sway = MathHelper.sin(TAU * seg(u, .22F, .81F)) * rest;
                float check = pulse(u, .76F, .9F, 1);
                partnerStep(m, partnerReach(s.partnerDistance, .6F), true, window(u, .01F, .14F, .89F, 1),
                        window(u, .08F, hit, .84F, .96F));
                tilt(root, .032F * sway + .03F * rest);
                m.body.pitch += .12F * wrap - .04F * calm;
                m.head.originX += 1.73F * rest;
                m.head.pitch = mix(m.head.pitch, .16F + .09F * calm, wrap) - .13F * check;
                m.head.yaw = mix(m.head.yaw, -.39F - .17F * rest, wrap);
                m.head.roll -= .19F * rest + .08F * check;
                m.leftArm.originZ -= 1.46F * wrap;
                m.rightArm.originZ -= 1.81F * wrap - .77F * pat;
                m.rightArm.originY -= .93F * pat;
                blendArm(m.rightArm, -1.52F - .16F * pat, .54F * invite - .19F * wrap, .19F, env(u, .18F, .12F));
                blendArm(m.leftArm, -1.24F - .08F * calm, -.64F * invite + .21F * wrap, -.15F, env(u, .14F, .14F));
                d.swayAdd += .12F * sway;
                d.liftAdd -= .18F * calm;
                d.spinMul -= .74F * wrap;
            }
            case LISTEN_CLOSE -> {
                float ear = window(u, .06F, .31F, .76F, .97F);
                float attend = window(u, 0, .21F, .82F, 1);
                float nod = pulse(u, .42F, .51F, .6F) + 1.17F * pulse(u, .6F, .7F, .83F);
                lean(root, .15F * ear);
                tilt(root, -.063F * ear);
                m.body.yaw += .22F * ear;
                m.head.roll -= .29F * attend;
                m.head.yaw -= .34F * attend;
                m.head.pitch += -.16F * ear + .19F * nod;
                m.rightArm.originX -= .71F * ear;
                blendArm(m.rightArm, -2.56F, -.21F, .16F, ear);
                blendArm(m.leftArm, .23F, -.21F, -.15F, attend);
                m.rightLeg.pitch -= .2F * ear;
                m.leftLeg.yaw -= .2F * attend;
                d.liftAdd -= .12F * nod;
            }
            case GIVE_SPACE -> {
                float palms = window(u, 0, .18F, .34F, .7F);
                float yield = window(u, .14F, .52F, .69F, 1);
                float turn = pulse(u, .33F, .66F, .98F);
                // Let the nearer foot clear the partner before drawing the other one back.
                partnerStep(m, -6.2F, false, window(u, .1F, .39F, .82F, 1), window(u, .27F, .56F, .69F, .93F));
                lean(root, -.049F * palms);
                m.body.yaw -= .41F * turn;
                m.head.pitch += .24F * palms + .14F * turn;
                m.head.yaw -= .54F * turn;
                m.leftLeg.yaw -= .28F * yield;
                blendArm(m.rightArm, -1.27F + .55F * yield, .22F, .19F, palms);
                blendArm(m.leftArm, -1.08F + .51F * yield, -.34F, -.24F, palms);
                d.swayAdd -= .22F * pulse(u, .49F, .75F, 1);
            }
            case SCARED -> {
                float startle = pulse(u, 0, .13F, .37F);
                float right = window(u, .015F, .23F, .76F, .99F);
                float left = window(u, .07F, .29F, .7F, .93F);
                float catchBreath = pulse(u, .27F, .41F, .56F) + .59F * pulse(u, .56F, .68F, .8F);
                lean(root, -.13F * startle + .04F * catchBreath);
                m.body.pitch += .13F * left;
                m.head.pitch += -.21F * startle + .13F * left - .066F * catchBreath;
                m.head.originZ -= .89F * left;
                m.rightLeg.pitch += .28F * startle;
                m.leftLeg.yaw += .16F * left;
                // One hand covers the lips; the other cups it just below the chin.
                m.rightArm.originZ += 1.65F * right;
                m.leftArm.originZ += 1.42F * left;
                m.rightArm.originY -= .5F * right + .26F * catchBreath;
                m.leftArm.originY -= .36F * catchBreath;
                blendArm(m.rightArm, -1.82F, -.46F, .09F, right);
                blendArm(m.leftArm, -1.73F, .41F, -.12F, left);
                d.spread += .26F * pulse(u, .04F, .2F, .43F);
                d.liftAdd -= .24F * left;
            }
            case TOUCH_SHOULDER -> {
                float look = window(u, 0, .19F, .75F, 1);
                float reach = window(u, .12F, hit, .68F, .91F);
                float reassure = pulse(u, hit, .52F, .66F);
                float angle = s instanceof Frame f ? f.shoulderAngle : -.9F;
                boolean right = angle >= 0;
                float side = right ? 1 : -1;
                float extra = MathHelper.clamp((s.partnerDistance - .91F) * 16 / TetoEntityRenderer.BASE_SCALE, -2, 7);
                float across = MathHelper.sin(angle), forward = MathHelper.cos(angle);
                tilt(root, -across * extra * reach / 24);
                lean(root, forward * extra * reach / 24);
                m.body.yaw += .29F * angle * reach;
                m.head.yaw = mix(m.head.yaw, .77F * angle, look);
                m.head.pitch += .14F * look + .1F * reassure;
                m.head.roll -= .12F * side * reach;
                ModelPart hand = right ? m.rightArm : m.leftArm;
                hand.originY -= .64F * reach - .38F * reassure;
                blendArm(hand, -1.64F + .045F * reassure, angle - .13F * side, .08F * side, reach);
                blendArm(right ? m.leftArm : m.rightArm, -1.15F, .88F * side, .08F * side, look);
                ModelPart foot = right ? m.rightLeg : m.leftLeg;
                foot.yaw += angle * .41F * reach;
                foot.originX -= 1.12F * across * reach;
                foot.originY -= .63F * pulse(u, .08F, .23F, hit);
                d.swayAdd -= .15F * across * pulse(u, .17F, .46F, .88F);
            }
            default -> throw new IllegalArgumentException(s.action.name());
        }
    }

    private static void conversation(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, .2F, .22F);
        ModelPart root = m.getRootPart();
        switch (s.action) {
            case SHELTER_CALL -> {
                float shield = window(u, 0, .24F, .72F, 1);
                float call = window(u, .12F, .29F, .46F, .63F);
                float point = pulse(u, .44F, .69F, .97F);
                lean(root, .12F * call);
                m.head.pitch += .19F * shield - .36F * call;
                m.head.yaw -= .53F * point;
                m.body.yaw -= .27F * point;
                m.rightArm.originY -= 1.29F * shield;
                blendArm(m.rightArm, -2.59F, -.81F, -.21F, shield);
                blendArm(m.leftArm, -.54F - 1.43F * call - .96F * point, .44F * call - .96F * point, -.36F * point, w);
                m.leftLeg.pitch -= .31F * point;
                m.rightLeg.yaw += .21F * shield;
                d.swayAdd += .25F * pulse(u, .53F, .8F, 1);
            }
            case TEASE -> {
                float hide = pulse(u, 0, .18F, .39F);
                float peek = window(u, .17F, .39F, .57F, .76F);
                float laugh = pulse(u, .54F, .72F, .96F);
                tilt(root, -.09F * hide + .105F * peek - .055F * laugh);
                lean(root, .14F * peek - .09F * laugh);
                m.body.yaw += .32F * hide - .24F * peek;
                m.head.roll -= .34F * peek - .23F * laugh;
                m.head.pitch += .17F * hide - .26F * peek + .21F * laugh;
                m.rightLeg.pitch += .46F * peek;
                m.leftLeg.yaw -= .28F * w;
                blendArm(m.rightArm, -1.15F - .43F * peek - .91F * laugh, -.64F + .51F * peek, .14F, w);
                blendArm(m.leftArm, .47F, .59F, -.23F, w);
                d.spread += .23F * pulse(u, .28F, .5F, .85F);
            }
            case SAY_SORRY -> {
                float hesitate = pulse(u, 0, .14F, .28F);
                float bow = window(u, .21F, .43F, .56F, .78F);
                float offer = pulse(u, .57F, .79F, 1);
                lean(root, .24F * bow);
                m.body.pitch += .26F * bow;
                m.head.pitch += .29F * hesitate + .37F * bow - .17F * offer;
                m.head.yaw -= .24F * hesitate;
                m.head.originZ -= 1.4F * bow;
                m.rightArm.originZ -= 1.9F * w;
                blendArm(m.rightArm, -1.37F - .21F * bow, -1.12F, -.08F, w);
                blendArm(m.leftArm, -.41F - .89F * offer, .89F - .71F * offer, -.17F, w);
                m.rightLeg.yaw -= .14F * bow;
                m.leftLeg.yaw += .14F * bow;
                d.liftAdd -= .37F * pulse(u, .27F, .53F, .78F);
            }
            case LOOK_AWAY -> {
                float glance = window(u, 0, .22F, .68F, .94F);
                float turn = window(u, .09F, .39F, .72F, 1);
                float tuck = pulse(u, .24F, .49F, .76F);
                float check = pulse(u, .61F, .76F, .89F);
                root.yaw -= .26F * turn;
                tilt(root, .047F * turn);
                m.body.yaw -= .38F * turn;
                m.head.yaw = mix(m.head.yaw, -.86F + .43F * check, glance);
                m.head.pitch += .21F * glance - .17F * check;
                m.leftLeg.yaw -= .31F * turn;
                m.rightLeg.pitch += .18F * turn;
                blendArm(m.leftArm, -2.65F, .23F, -.19F, tuck);
                blendArm(m.rightArm, .29F, -.38F, .11F, turn);
                d.swayAdd += .27F * pulse(u, .13F, .35F, .6F) - .16F * check;
            }
            case POUT -> {
                float stamp = pulse(u, .04F, .18F, .3F);
                float land = pulse(u, .24F, .34F, .47F);
                float chin = window(u, .24F, .41F, .72F, .95F);
                float huff = pulse(u, .39F, .54F, .71F);
                tilt(root, .053F * stamp - .042F * chin);
                m.leftLeg.originY -= 1.86F * stamp;
                m.leftLeg.pitch -= .29F * stamp;
                m.rightLeg.yaw += .23F * chin;
                m.body.yaw += .24F * chin;
                m.head.pitch += .24F * land - .31F * chin;
                m.head.yaw += .41F * chin;
                m.head.roll -= .17F * huff;
                m.leftArm.originY -= .84F * huff;
                m.rightArm.originY -= .68F * huff;
                blendArm(m.leftArm, -.46F, .86F, -.23F, w);
                blendArm(m.rightArm, -.52F, -.94F, .26F, window(u, .11F, .34F, .76F, 1));
                d.liftAdd += .27F * land - .18F * huff;
            }
            case HUSHED_THOUGHT -> {
                float chin = window(u, .09F, .34F, .69F, .92F);
                float think = pulse(u, .18F, .43F, .64F);
                float decide = pulse(u, .59F, .77F, .94F);
                lean(root, .06F * chin);
                tilt(root, -.044F * think);
                m.body.yaw -= .16F * chin;
                m.head.pitch += .23F * chin - .28F * think - .22F * decide;
                m.head.yaw += .39F * think - .24F * decide;
                m.head.roll += .17F * chin;
                m.leftArm.originZ += 1.3F * chin;
                m.rightArm.originZ -= 1.2F * chin;
                blendArm(m.leftArm, -1.76F - .11F * think, .62F, .06F, chin);
                blendArm(m.rightArm, -1.02F, -1.17F, -.04F, w);
                m.leftLeg.pitch += .14F * chin;
                d.swayAdd -= .11F * decide;
                d.swayMul -= .6F * chin;
            }
            default -> throw new IllegalArgumentException(s.action.name());
        }
    }
}
