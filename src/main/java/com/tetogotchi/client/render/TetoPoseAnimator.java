package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;

/**
 * Keyframe clip animator for the procedural Kasane Teto model. Every frame the active clip is
 * evaluated statelessly from the synced render state. One-shot actions (pet, feed, kiss, hug,
 * melt, wedding, angry) run on normalized progress with anticipation, overshoot and recovery;
 * rest and sleep are looping doze clips; the sonic boost is timed from the synced boost duration
 * with launch stretch, airframe banking and landing squash. Whole-body hops, twirls, tilts and
 * squash are applied on the model root, while the twin drills follow with their own spin, lift,
 * spread and sway driver.
 */
final class TetoPoseAnimator {
    private static final float PI = (float) Math.PI;
    /** Sole height in model pixels; lets the root lean and tilt around the feet instead of the neck. */
    private static final float FOOT_PX = 24.0F;

    private TetoPoseAnimator() {
    }

    /** The queued skin and armor passes share this frame, never another companion's model. */
    static final class Frame extends TetoEntityRenderState {
        float shoulderAngle = -.9F;
        int duration;
        private Pose from, sample;
        private float previousWeight;

        private void finish(TetoEntityModel m) {
            if (from == null && (sample == null || sample.ready)) return;
            ModelPart[] parts = {m.getRootPart(), m.head, m.body, m.leftArm, m.rightArm, m.leftLeg, m.rightLeg,
                    m.leftDrill, m.rightDrill};
            for (int i = 0; i < parts.length; i++) {
                if (from != null) from.blend(parts[i], i * 9, previousWeight);
                if (sample != null && !sample.ready) sample.capture(parts[i], i * 9);
            }
            if (sample != null) sample.ready = true;
        }
    }

    private static final class Pose {
        // ModelPart.getTransform() omits scales. Keep all nine channels, excluding facial visibility.
        private final float[] data = new float[9 * 9];
        private boolean ready;

        void capture(ModelPart p, int i) {
            data[i] = p.originX; data[i + 1] = p.originY; data[i + 2] = p.originZ;
            data[i + 3] = p.pitch; data[i + 4] = p.yaw; data[i + 5] = p.roll;
            data[i + 6] = p.xScale; data[i + 7] = p.yScale; data[i + 8] = p.zScale;
        }

        void blend(ModelPart p, int i, float w) {
            p.originX = mix(p.originX, data[i], w);
            p.originY = mix(p.originY, data[i + 1], w);
            p.originZ = mix(p.originZ, data[i + 2], w);
            p.pitch = angle(p.pitch, data[i + 3], w);
            p.yaw = angle(p.yaw, data[i + 4], w);
            p.roll = angle(p.roll, data[i + 5], w);
            p.xScale = mix(p.xScale, data[i + 6], w);
            p.yScale = mix(p.yScale, data[i + 7], w);
            p.zScale = mix(p.zScale, data[i + 8], w);
        }

        private static float angle(float target, float old, float w) {
            return target + (float) Math.IEEEremainder(old - target, 2 * PI) * w;
        }
    }

    /** Owned by the renderer, one clock and one last rendered pose per entity. */
    static final class History {
        private TetoAction action = TetoAction.IDLE;
        private int lastAge, lastLeft, lastTotal, danceStart, blendStart;
        private float blendTick, blendTicks, shoulderAngle;
        private Pose previous, from;

        void prepare(Frame frame, int age, float tick, int total, int left) {
            boolean gap = age < lastAge || age - lastAge > 4;
            boolean restart = frame.action != action || total != lastTotal || left > lastLeft && !action.isPairDance() || age < lastAge;
            if (frame.action == TetoAction.DANCE && total > 0) {
                // A stalled packet must not rewind a dance. A skipped end can hide an entire IDLE interval.
                if (restart || age - lastAge > 1 && age - danceStart >= total) danceStart = age - total + left;
                frame.actionProgress = MathHelper.clamp((age - danceStart + tick) / total, 0, 1);
            }
            if (restart) {
                shoulderAngle = frame.shoulderAngle;
                from = previous != null && previous.ready && (frame.action.isGesture() || frame.action == TetoAction.IDLE)
                        && !frame.action.isRhythm() && !frame.sleepAnimation.isRunning() ? previous : null;
                blendStart = age;
                blendTick = tick;
                blendTicks = frame.action == TetoAction.BURN_FLINCH ? 1 : total > 0 ? Math.min(5, total * .24F) : 5;
            }
            float elapsed = age - blendStart + tick - blendTick;
            if (gap || elapsed >= blendTicks) from = null;
            frame.from = from;
            frame.previousWeight = from == null ? 0 : smooth(1 - elapsed / blendTicks);
            frame.duration = total;
            frame.shoulderAngle = shoulderAngle;
            boolean capture = frame.action.isGesture() && !frame.action.isRhythm() || from != null;
            frame.sample = previous = capture ? new Pose() : null;
            action = frame.action;
            lastAge = age;
            lastLeft = left;
            lastTotal = total;
        }
    }

    /** Per-frame drill modifiers filled by every clip; reset before each evaluation. */
    static final class Drill {
        float spinMul = 1.0F;
        float spinRate;
        float liftAdd;
        float spread;
        float swayMul = 1.0F;
        float swayAdd;
        float blur;

        void reset() {
            this.spinMul = 1.0F;
            this.spinRate = 0.0F;
            this.liftAdd = 0.0F;
            this.spread = 0.0F;
            this.swayMul = 1.0F;
            this.swayAdd = 0.0F;
            this.blur = 0.0F;
        }
    }

    static void apply(TetoEntityModel model, TetoEntityRenderState state, Drill drill) {
        drill.reset();
        model.getRootPart().resetTransform();
        model.head.roll = 0.0F;
        model.body.yaw = 0.0F;
        model.body.roll = 0.0F;
        model.mouth.visible = false;
        model.leftTear.visible = model.rightTear.visible = false;

        if (state.sleepAnimation.isRunning()) {
            sleep(model, state, drill);
            SleepEmbrace.pose(model, state.embraceSide, state.age);
            if (state.dreamTicks > 0) nightmare(model, state);
            else if (state.action.isNursing()) {
                TetoDailyPoses.nursing(model, state, drill);
                expression(model, state);
            }
        } else if (state.action == TetoAction.RECEIVE_KISS) {
            receiveKiss(model, state, drill);
        } else if (state.action == TetoAction.GAMES_KISS || state.action == TetoAction.FIREWORK_KISS) {
            gamesKiss(model, state.actionProgress, state.partnerDistance, drill);
            if (state.action == TetoAction.FIREWORK_KISS) {
                float u = state.actionProgress;
                int side = state.burnHand.side>0 ? 1 : -1;
                var wrapped = side>0 ? model.leftArm : model.rightArm;
                var free = side>0 ? model.rightArm : model.leftArm;
                float guard = window(u,0,.14F,.83F,1), touch = window(u,.15F,.46F,.64F,.92F);
                wrapped.originZ += 1.12F*guard;
                blendArm(wrapped,-1.29F,side*.89F,-side*.26F,guard);
                blendArm(free,-1.75F,-side*.18F,side*.27F,touch);
                model.body.yaw += side*.17F*guard;
                model.head.pitch += .18F*pulse(u,0,.12F,.27F);
                model.head.roll += side*.07F*touch;
                drill.swayAdd -= side*.16F*guard;
            }
        } else if (state.action == TetoAction.DANCE_KISS) {
            danceKiss(model, state.actionProgress, state.partnerDistance, drill);
        } else if (state.action == TetoAction.LONG_KISS) {
            longKiss(model, state.actionProgress, state.partnerDistance, drill);
        } else if (state.action == TetoAction.REUNION_KISS) {
            ReunionKiss.pose(model, state, drill);
        } else if (state.action == TetoAction.MAKE_UP_HUG) {
            makeUpHug(model, state.actionProgress, state.partnerDistance, drill);
        } else if (state.action == TetoAction.MAKE_UP_KISS) {
            makeUpKiss(model, state.actionProgress, state.partnerDistance, drill);
        } else if (state.action.isWinterActivity()) {
            WinterActivityPose.apply(model, state, drill);
        } else if (state.action.isDailyGesture()) {
            TetoDailyPoses.apply(model, state, drill);
        } else if (state.action == TetoAction.CUT || state.action == TetoAction.GUARDIAN) {
            TetoCutPose.pose(model, state, drill);
        } else if (state.kissAnimation.isRunning()) {
            kiss(model, state.actionProgress, drill);
        } else if (state.hugAnimation.isRunning()) {
            hug(model, state, drill);
        } else if (state.weddingAnimation.isRunning()) {
            wedding(model, state, drill);
        } else if (state.meltAnimation.isRunning()) {
            melt(model, state, drill);
        } else if (state.restAnimation.isRunning()) {
            rest(model, state, drill);
        } else if (state.angryAnimation.isRunning()) {
            angry(model, state, drill);
        } else if (state.feedAnimation.isRunning()) {
            feed(model, state, drill);
        } else if (state.petAnimation.isRunning()) {
            pet(model, state, drill);
        } else if (state.action == TetoAction.DANCE) {
            TetoDance.pose(model, state.actionProgress, drill);
        } else if (state.chart != null && TetoBattlePose.play(model, state.chart, state.chartMillis, drill)) {
            // The owner sees the same continuous timeline as the arrows, including between packets.
        } else if (state.action == TetoAction.SLAP || state.action == TetoAction.FLINCH
                || state.action == TetoAction.OUTBURST || state.action == TetoAction.DOOR_WARNING
                || state.action == TetoAction.PUSH_BACK || state.action == TetoAction.PANIC_PUSH
                || state.action == TetoAction.BREAKDOWN || state.action == TetoAction.HAPPY_TEARS
                || state.action == TetoAction.TAKE_FLOWERS) {
            gesture(model, state, drill);
        } else if (state.handSwingProgress > 0.0F) {
            attack(model, state, drill);
        } else if (state.boosting) {
            sonic(model, state, drill, state.boostTier >= 2);
        } else {
            locomotion(model, state, drill);
            if (state.action.isGesture()) gesture(model, state, drill);
        }
        if (!state.sleepAnimation.isRunning()) {
            expression(model, state);
            if (state.burnHand.hurts()) strain(model,state,drill);
            if (state.speech>.025F && !state.action.isKissing() && state.action!=TetoAction.BURN_FLINCH) {
                float open = state.speech;
                model.mouth.visible = true;
                model.mouth.xScale = .72F+.81F*open;
                model.mouth.yScale = .19F+1.05F*open;
                model.head.pitch -= .026F*open;
            }
        }
        drills(model, state, drill);
        if (state instanceof Frame frame) frame.finish(model);
    }

    private static void strain(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        var task = s.action.handTask();
        int side = s.burnHand.side;
        if (task==null || side>0 && !task.both) return;
        float t = s.actionProgress - task.contact;
        float jolt = pulse(t,0,.09F,.31F);
        if (s.action==TetoAction.MINE) jolt += .75F*pulse(s.actionProgress,.77F,.83F,.98F);
        if (jolt==0) return;
        var hand = side>0 ? m.leftArm : m.rightArm;
        hand.pitch -= .24F*jolt;
        hand.roll -= side*.1F*jolt;
        hand.originY -= .64F*jolt;
        m.head.roll += side*.11F*jolt;
        m.head.pitch += .12F*jolt;
        m.mouth.visible = jolt>.3F;
        m.mouth.yScale = .56F*jolt;
        d.swayAdd -= side*.13F*jolt;
    }

    private static void expression(TetoEntityModel m, TetoEntityRenderState s) {
        float u = s.actionProgress;
        float t = u - s.action.contact();
        float amount = switch (s.action) {
            case RECEIVE_KISS -> window(t, -.08F, 0, .12F, .34F);
            case KISS, GAMES_KISS, FIREWORK_KISS, TRIP_KISS -> window(t, -0.11F, -0.01F, 0.08F, 0.20F);
            case DANCE_KISS -> window(u, .347F, .445F, .677F, .79F);
            case SNEEZE -> pulse(u, .35F, .48F, .68F);
            case BURN_FLINCH -> .38F*pulse(u,.01F,.09F,.26F) + window(u,.46F,.51F,.74F,.96F);
            case BURN_CHEER -> window(u,.03F,.18F,.54F,.73F);
            case LEND_COAT -> .72F*pulse(t,-.08F,0,.11F) + .53F*pulse(t,.1F,.2F,.32F);
            case RETURN_COAT -> .6F*window(t,-.12F,-.03F,.09F,.23F);
            case BURN_ACHE -> pulse(u,.24F,.38F,.55F);
            case BURN_WASH -> .7F*pulse(u,.14F,.24F,.51F);
            case COUGH -> pulse(u, .245F, .345F, .49F) + pulse(u, .492F, .59F, .775F);
            case FEED_SPOON -> pulse(u, .18F, .36F, .5F) + pulse(u, .525F, .665F, .828F);
            case SIP_TEA -> .65F * window(u, .31F, .448F, .604F, .73F);
            case SHARE_COCOA -> .72F * window(u, .39F, .53F, .67F, .78F);
            case LONG_KISS -> window(s.actionProgress, 0.115F, 0.16F, 0.795F, 0.865F);
            case OUTBURST -> window(u, .18F, .31F, .58F, .79F) * (1 - .48F * pulse(u, .34F, .44F, .54F));
            case DOOR_WARNING -> pulse(u, .08F, .24F, .43F) + .9F * pulse(u, .37F, .55F, .78F);
            case PUSH_BACK, PANIC_PUSH -> pulse(t, -.22F, 0, .29F);
            case BREAKDOWN -> pulse(u, .04F, .16F, .30F) + .72F * pulse(u, .30F, .45F, .70F);
            case HAPPY_TEARS -> .6F * pulse(u, .07F, .21F, .36F) + window(u, .38F, .57F, .82F, .97F);
            case MAKE_UP_HUG -> pulse(t, -.09F, 0, .24F) + .8F * pulse(u, .78F, .9F, 1);
            case MAKE_UP_KISS -> window(u, .14F, s.action.contact(), .81F, .88F);
            case GOODNIGHT_CHEEK -> window(t, -.09F, 0, .07F, .14F);
            case GOODNIGHT_LIPS -> window(t, -.08F, 0, .25F, .34F);
            case PICNIC_KISS -> window(t, -.07F, 0, .12F, .2F);
            case BACK_HUG, CONSOLE_HUG -> pulse(t, -.11F, 0, .23F);
            case BIRTHDAY_CAKE -> .68F * pulse(u, .38F, .54F, .68F) + .86F * pulse(u, .68F, .81F, .96F);
            case TRIM_TREE -> .53F * pulse(t, -.11F, 0, .14F) + .8F * pulse(u, .71F, .83F, .96F);
            case NEW_YEAR_GIFT -> .85F * pulse(t, -.19F, 0, .16F) + .46F * pulse(u, .7F, .78F, .9F);
            case SHARE_MEAL -> .86F * pulse(t, -.1F, 0, .15F) + .63F * pulse(u, .66F, .73F, .81F);
            case TOUCH_SHOULDER, FIX_HELMET, TEND_FLOWER, PICK_SOUVENIR -> .57F * pulse(t, -.12F, 0, .18F);
            case FISH_CAST, FISH_REEL -> .74F * pulse(t, -.16F, 0, .21F);
            case SCARED -> window(u, .04F, .15F, .55F, .88F);
            case SHELTER_CALL -> window(u, .18F, .3F, .48F, .58F) + .7F * pulse(u, .54F, .65F, .79F);
            case HOME_WELCOME -> pulse(u, .13F, .32F, .54F) + .75F * pulse(u, .5F, .61F, .8F);
            case SAY_SORRY -> .7F * pulse(u, .15F, .28F, .43F) + .5F * pulse(u, .65F, .75F, .89F);
            case TEASE -> .71F * window(u, .23F, .41F, .58F, .76F);
            case POUT -> window(u, .2F, .36F, .69F, .9F);
            case HUG -> pulse(t, -0.02F, 0.08F, 0.30F);
            case PET -> pulse(t, -0.08F, 0.04F, 0.20F) + pulse(t, 0.20F, 0.28F, 0.43F);
            default -> 0;
        };
        if (amount <= 0.01F) return;
        m.mouth.visible = true;
        float width = switch (s.action) {
            case RECEIVE_KISS -> .64F + .42F * pulse(t, 0, .14F, .34F);
            case KISS, GAMES_KISS, FIREWORK_KISS, DANCE_KISS, LONG_KISS, TRIP_KISS, MAKE_UP_KISS,
                    GOODNIGHT_CHEEK, GOODNIGHT_LIPS, PICNIC_KISS, POUT, SCARED -> .72F;
            case OUTBURST, DOOR_WARNING, BURN_FLINCH -> 1.65F;
            default -> 1.32F;
        };
        m.mouth.xScale = width * smooth(amount * 2);
        m.mouth.yScale = (s.action == TetoAction.BURN_FLINCH ? 1.5F : width==1.65F ? 1.08F : .55F) * amount;
        m.head.pitch -= 0.035F * amount;
        m.body.pitch += 0.018F * amount;
    }

    // ---------------------------------------------------------------------------------------------
    // Easing and keyframe helpers
    // ---------------------------------------------------------------------------------------------

    static void tear(ModelPart drop, float u, float offset, float wipe) {
        float phase = (u + offset) * 2.42F;
        float fall = smooth(seg(phase - (float)Math.floor(phase), .38F, .98F));
        float amount = window(u, .02F + offset, .14F + offset, .81F, .98F) * (1 - .9F * wipe);
        placeTear(drop, fall, amount);
    }

    private static void placeTear(ModelPart drop, float fall, float amount) {
        drop.visible = amount > .025F;
        drop.originY = -1.14F + .69F * fall;
        drop.xScale = amount * (.86F + .17F * fall);
        drop.yScale = amount * (.54F + 1.03F * fall);
    }

    /** Layer gestures over breathing and gait. Preserve look control while the hands work. */
    private static void gesture(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.21F, 0.20F);
        float beat = MathHelper.sin(u * PI * 4);
        float reach = window(u, 0.12F, 0.47F, 0.72F, 0.97F);
        ModelPart root = m.getRootPart();
        switch (s.action) {
            case OUTBURST -> outburst(m, u, d);
            case DOOR_WARNING -> doorWarning(m, u, d);
            case PUSH_BACK, PANIC_PUSH -> push(m, u, s.action, d);
            case BREAKDOWN -> breakdown(m, u, d);
            case TAKE_FLOWERS -> takeFlowers(m, u, d);
            case HAPPY_TEARS -> happyTears(m, u, d);
            case QTE_LADLE -> {
                float dip = pulse(u, .04F, .31F, .65F);
                float pour = window(u, .35F, .61F, .75F, .96F);
                lean(root, .23F * dip + .095F * pour);
                m.head.pitch += .31F * w - .18F * pour;
                m.head.yaw += .25F * pour;
                m.body.yaw -= .2F * dip - .24F * pour;
                m.rightArm.originZ -= 1.45F * dip;
                blendArm(m.rightArm, -1.12F + .31F * dip - .43F * pour, -.32F - .56F * pour, .84F * pour, w);
                blendArm(m.leftArm, -.99F - .17F * pour, .55F, -.13F, w);
                m.leftLeg.pitch -= .13F * dip;
                d.liftAdd -= .2F * dip;
            }
            case QTE_DAMPER -> {
                float crouch = window(u, 0, .25F, .66F, .98F);
                float slide = window(u, .17F, .37F, .54F, .79F);
                float recoil = pulse(u, .48F, .64F, .87F);
                root.originY += 1.72F * crouch;
                lean(root, .18F * crouch - .12F * recoil);
                m.head.pitch += .29F * crouch - .3F * recoil;
                m.leftLeg.pitch -= .49F * crouch;
                m.rightLeg.pitch += .4F * crouch;
                m.rightArm.originZ -= 2.1F * slide;
                blendArm(m.rightArm, -.82F - .38F * slide, .31F - .79F * smooth(seg(u, .28F, .57F)), -.18F, w);
                blendArm(m.leftArm, -.62F - .74F * recoil, .3F, -.42F, w);
                d.spread += .22F * recoil;
            }
            case QTE_TRAY -> {
                float grip = window(u, .04F, .27F, .7F, .98F);
                float pull = window(u, .29F, .59F, .76F, .95F);
                lean(root, .22F * grip - .29F * pull);
                m.head.pitch += .23F * grip + .14F * pull;
                m.body.yaw += .26F * pull;
                m.rightLeg.pitch += .29F * pull;
                m.leftLeg.pitch -= .14F * grip;
                m.leftArm.originZ += 1.62F * pull - 1.42F * grip;
                m.rightArm.originZ += 1.62F * pull - 1.42F * grip;
                blendArm(m.rightArm, -1.09F - .27F * pull, -.18F, .22F, w);
                blendArm(m.leftArm, -1.09F - .27F * pull, .18F, -.22F, w);
                d.swayAdd -= .24F * pull;
            }
            case FAREWELL_TURN -> {
                float turn = window(u, 0, .37F, .68F, 1);
                float hesitate = pulse(u, .27F, .57F, .94F);
                m.head.yaw -= .68F * window(u, 0, .2F, .49F, .91F);
                m.head.pitch += .18F * hesitate;
                m.body.yaw -= .41F * turn;
                root.originX -= .71F * turn;
                m.rightLeg.yaw -= .33F * turn;
                m.leftLeg.pitch += .2F * turn;
                blendArm(m.leftArm, -.95F * hesitate, .79F, -.15F, w);
                blendArm(m.rightArm, .23F, -.18F, .21F, w);
                d.swayAdd += .31F * hesitate;
            }
            case FORGIVE -> {
                float down = pulse(u, .04F, .27F, .6F);
                float offer = window(u, .36F, .67F, .81F, 1);
                lean(root, .09F * down + .05F * offer);
                m.head.pitch += .36F * down - .22F * offer;
                m.head.roll -= .18F * offer;
                m.leftArm.originY -= .74F * down;
                blendArm(m.leftArm, -1.39F, .95F, .15F, w);
                blendArm(m.rightArm, -.63F - .66F * offer, -.72F + .59F * offer, .4F * offer, w);
                m.leftLeg.pitch -= .18F * offer;
                d.liftAdd -= .16F * down;
            }
            case QTE_STIR -> {
                float push = window(u, .09F, .32F, .68F, .94F);
                float circle = PI * 2 * smooth(seg(u, .17F, .83F));
                float across = MathHelper.sin(circle) * push;
                float near = (1 - MathHelper.cos(circle)) * .5F * push;
                lean(root, .13F * w + .08F * push);
                m.head.pitch += .31F * w - .18F * pulse(u, .67F, .8F, 1);
                m.body.yaw -= .12F * across;
                m.leftLeg.pitch -= .11F * w;
                m.rightArm.originZ -= 1.4F * push;
                blendArm(m.rightArm, -1.34F + .37F * near, -.32F - .43F * across, -.12F * near, w);
                blendArm(m.leftArm, -.59F - .42F * push, .21F, -.09F, w);
                d.swayAdd += .13F * across;
            }
            case QTE_TURN -> {
                float scoop = pulse(u, .06F, .38F, .62F);
                float toss = pulse(u, .37F, .57F, .83F);
                float catchFood = pulse(u, .6F, .75F, .96F);
                lean(root, .22F * scoop - .07F * toss + .14F * catchFood);
                m.body.roll += .09F * scoop - .1F * toss;
                m.head.pitch += .27F * w - .32F * toss;
                m.rightArm.originZ -= 1.8F * scoop;
                blendArm(m.rightArm, -1.05F - .61F * toss + .12F * catchFood, -.15F - .33F * scoop, .63F * toss, w);
                blendArm(m.leftArm, -.42F + .63F * scoop, .32F, -.34F - .37F * toss, w);
                m.rightLeg.pitch -= .15F * scoop;
                d.liftAdd += .29F * pulse(u, .46F, .66F, .91F);
            }
            case BASHFUL -> {
                float shy = window(u, .04F, .32F, .6F, .97F);
                float peek = pulse(u, .48F, .71F, .94F);
                float tuck = window(u, .14F, .43F, .71F, .92F);
                root.originX += .58F * shy;
                m.body.yaw -= .19F * shy;
                m.head.pitch += .32F * shy - .18F * peek;
                m.head.yaw += .48F * shy - .51F * peek;
                m.head.roll -= .15F * tuck;
                m.rightArm.originY -= .72F * tuck;
                blendArm(m.rightArm, -.78F - 1.29F * tuck, -.46F, -.2F, w);
                blendArm(m.leftArm, -.54F, .69F, .29F, w);
                m.rightLeg.yaw -= .27F * shy;
                m.rightLeg.roll += .12F * shy;
                d.swayAdd -= .19F * peek;
            }
            case FAREWELL_WAVE -> {
                float turn = window(u, .03F, .32F, .76F, 1);
                float raise = window(u, .18F, .41F, .65F, .9F);
                float wave = MathHelper.sin(PI * 3 * seg(u, .36F, .73F)) * raise;
                m.body.yaw -= .38F * turn;
                m.head.yaw += .29F * turn;
                m.head.pitch += .24F * pulse(u, .55F, .83F, 1);
                m.head.roll -= .09F * raise;
                blendArm(m.leftArm, -.27F, .52F, .32F, w);
                blendArm(m.rightArm, -.34F - 1.86F * raise, .29F + .21F * wave, .32F + .4F * raise + .17F * wave, w);
                m.leftLeg.yaw += .23F * turn;
                m.rightLeg.pitch += .11F * turn;
                d.liftAdd -= .26F * pulse(u, .59F, .81F, 1);
            }
            case TRIP_ASK -> {
                float hope = window(u, .15F, .46F, .73F, 1);
                float nod = pulse(u, .52F, .67F, .84F);
                lean(root, .13F * hope);
                m.head.roll -= .18F * hope;
                m.head.pitch += .16F * nod - .16F * hope;
                m.leftArm.originY -= .63F * hope;
                blendArm(m.leftArm, -1.23F, .85F, .16F, w);
                blendArm(m.rightArm, -1.04F - .41F * hope, -.71F + .38F * hope, -.17F, w);
                m.rightLeg.pitch -= .23F * hope;
                d.spread += .18F * hope;
            }
            case TRIP_POINT -> {
                float glance = window(u, 0, .18F, .51F, .77F);
                float point = window(u, .12F, .4F, .71F, .96F);
                m.head.yaw -= .27F * glance;
                m.head.pitch -= .13F * glance;
                m.body.yaw += .24F * point;
                m.rightArm.originZ -= 1.37F * point;
                blendArm(m.rightArm, -.61F - 1.13F * point, -.26F, .14F, w);
                blendArm(m.leftArm, .34F, .12F, -.22F, w);
                m.rightLeg.pitch -= .15F * point;
                d.swayAdd += .2F * pulse(u, .13F, .31F, .68F);
            }
            case TRIP_REMIND -> {
                float tap = pulse(u, .28F, .43F, .55F) + .72F * pulse(u, .53F, .64F, .82F);
                m.body.roll -= .09F * w;
                m.head.roll += .19F * w;
                m.head.pitch += .18F * tap;
                blendArm(m.leftArm, -.77F, .92F, .24F, w);
                blendArm(m.rightArm, -1.58F + .42F * tap, -.78F, -.23F, w);
                m.leftLeg.roll -= .11F * w;
                d.liftAdd -= .13F * tap;
            }
            case TRIP_CHEER -> {
                float spring = pulse(u, .14F, .42F, .7F);
                float land = pulse(u, .56F, .72F, .95F);
                root.originY += 1.05F * pulse(u, 0, .14F, .29F) - 3.2F * spring + .91F * land;
                m.body.pitch += .12F * w - .26F * spring;
                m.head.pitch -= .34F * spring;
                m.head.roll += .15F * spring;
                m.leftLeg.pitch += .61F * spring;
                m.rightLeg.pitch -= .26F * spring;
                blendArm(m.rightArm, -.67F - 1.88F * spring, .12F, .55F, w);
                blendArm(m.leftArm, -.81F - 1.34F * spring, .17F, -.82F, w);
                d.liftAdd += .51F * pulse(u, .38F, .59F, .85F);
                d.spread += .31F * spring;
            }
            case TRIP_KISS -> {
                float step = window(u, 0, .29F, .79F, 1);
                float tiptoe = window(u, .21F, .51F, .66F, .92F);
                root.originZ -= 1.35F * step;
                root.originY -= .83F * tiptoe;
                lean(root, .16F * tiptoe);
                m.body.yaw -= .16F * step;
                m.head.pitch -= .33F * tiptoe;
                m.head.roll += .23F * tiptoe;
                m.rightLeg.pitch -= .14F * step;
                m.leftLeg.pitch += .22F * tiptoe;
                blendArm(m.rightArm, -1.18F - .37F * tiptoe, -.17F, .07F, w);
                blendArm(m.leftArm, -.68F - .46F * tiptoe, .39F, -.17F, w);
                d.swayAdd += .17F * step;
            }
            case CRY -> {
                float catchBreath = pulse(u, .12F, .19F, .28F) + .75F * pulse(u, .28F, .34F, .45F);
                float wipe = window(u, .39F, .59F, .74F, .96F);
                float sweep = smooth(seg(u, .56F, .78F));
                float collapse = window(u, .02F, .26F, .74F, 1);
                tear(m.rightTear, u, 0, pulse(u, .49F, .65F, .82F));
                tear(m.leftTear, u, .092F, 0);
                lean(root, .1F * collapse);
                m.body.pitch += .16F * collapse - .053F * catchBreath;
                m.head.pitch += .44F * collapse - .17F * wipe;
                m.head.roll += .14F * collapse - .25F * wipe;
                m.leftArm.originY -= .74F * catchBreath;
                m.rightArm.originY -= .84F * catchBreath;
                m.rightArm.originZ -= 1.25F * wipe;
                blendArm(m.leftArm, -1.12F, .86F, .17F, w);
                blendArm(m.rightArm, -1.25F - .86F * wipe, -.69F + .58F * sweep, .07F, w);
                m.rightLeg.pitch -= .18F * collapse;
                m.leftLeg.roll -= .09F * w;
                d.liftAdd -= .41F * collapse;
                d.swayAdd -= .18F * wipe;
            }
            case SKETCH -> {
                float hold = window(u, .04F, .22F, .85F, 1F);
                float outline = window(u, .17F, .27F, .42F, .52F);
                float shade = window(u, .49F, .58F, .70F, .79F);
                float inspect = pulse(u, .72F, .84F, .98F);
                float sweep = MathHelper.sin(8F * PI * u) * outline;
                float hatch = MathHelper.sin(24F * PI * u) * shade;
                root.originX += .42F * hold;
                lean(root, .09F * hold - .12F * inspect);
                m.leftLeg.roll -= .05F * hold;
                m.rightLeg.roll += .035F * hold;
                m.body.yaw += .18F * hold - .11F * inspect;
                m.head.pitch += .38F * hold - .23F * inspect;
                m.head.roll += .11F * inspect - .06F * shade;
                m.head.yaw += .12F * hold + .06F * sweep;
                blendArm(m.leftArm, -1.19F - .27F * inspect, .32F, -.22F, hold);
                blendArm(m.rightArm, -1.31F + .11F * sweep + .04F * hatch + .44F * inspect,
                        -.63F + .14F * sweep - .06F * hatch + .37F * inspect, .21F, hold);
                d.swayAdd += .06F * sweep;
            }
            case WRITE_DIARY -> {
                float pen = MathHelper.sin(18 * PI * u) * reach;
                float line = MathHelper.sin(6 * PI * u) * reach;
                float pause = pulse(u, .59F, .67F, .76F);
                lean(root, .08F * w);
                m.head.pitch += .43F * w - .19F * pause;
                m.head.yaw += .13F * line + .12F * w;
                m.head.roll -= .09F * reach;
                m.body.yaw += .13F * w;
                m.leftLeg.pitch -= .15F * w;
                blendArm(m.rightArm, -1.33F + .05F * pen - .12F * pause, -.62F + .12F * line, .17F, w);
                blendArm(m.leftArm, -1.07F, .34F, -.18F, w);
                d.swayAdd += .05F * line;
            }
            case FLINCH -> {
                float recoil = pulse(u, 0, 0.27F, 1);
                float guard = window(u, 0.04F, 0.37F, 0.63F, 1);
                lean(root, -0.13F * recoil);
                root.originZ += 0.82F * recoil;
                m.body.yaw -= 0.42F * recoil;
                m.head.pitch += 0.34F * guard - 0.28F * recoil;
                m.head.roll -= 0.26F * recoil;
                m.leftLeg.pitch += 0.42F * recoil;
                blendArm(m.rightArm, -1.85F, -0.56F, 0.14F, guard);
                blendArm(m.leftArm, -1.26F, 0.36F, -0.32F, recoil);
                d.swayAdd += 0.41F * pulse(u, 0.13F, 0.5F, 1);
            }
            case SHUT_DOOR -> {
                float pull = smooth(seg(u, 0.35F, 0.74F));
                float twist = pulse(u, 0.04F, 0.36F, 0.86F);
                m.body.yaw += 0.44F * twist;
                m.head.yaw += (0.36F - 0.64F * pull) * w;
                m.rightLeg.pitch -= 0.23F * twist;
                blendArm(m.rightArm, -1.37F + 0.61F * pull, -0.48F + 1.37F * pull, 0.1F, w);
                blendArm(m.leftArm, -0.36F, 0.29F, -0.21F, w);
                d.swayAdd -= 0.23F * twist;
            }
            case LOOK_AROUND -> {
                float glance = kf(u, 0, 0, .23F, -1, .34F, -.94F, .69F, 1, .81F, .94F, 1, 0);
                m.head.yaw = mix(m.head.yaw, glance * 1.04F, w);
                m.head.pitch += 0.11F * beat * w;
                m.body.yaw += 0.29F * glance;
                m.body.roll += 0.055F * glance;
                m.leftLeg.roll -= 0.13F * reach;
                blendArm(m.rightArm, -0.66F, -0.93F, -0.15F, w);
                blendArm(m.leftArm, -0.51F, 0.67F, 0.21F, w);
                d.swayAdd -= 0.21F * glance;
            }
            case BLOATED -> {
                float breath = (1 - MathHelper.cos(6 * PI * u)) * 0.5F;
                float bend = w * (0.12F + 0.08F * breath);
                lean(root, bend);
                m.head.pitch += bend * 1.35F;
                m.body.pitch += bend * 0.55F;
                m.body.zScale += bend * 0.72F;
                m.leftLeg.pitch -= bend;
                m.rightArm.originZ -= 1.9F * w;
                m.leftArm.originZ -= 2.1F * w;
                blendArm(m.rightArm, -0.68F - bend, -0.95F, -0.09F, w);
                blendArm(m.leftArm, -0.65F, 0.89F + bend, 0.12F, w);
                d.liftAdd -= 0.35F * w;
            }
            case WORRIED -> {
                float glance = pulse(u, 0.48F, 0.69F, 0.9F);
                m.head.pitch += 0.34F * w - 0.39F * glance;
                m.head.yaw += 0.3F * (w - glance);
                m.head.roll -= 0.12F * w;
                m.body.roll += 0.06F * beat * w;
                m.rightLeg.roll -= 0.14F * reach;
                blendArm(m.rightArm, -0.83F + 0.06F * beat, -0.74F, -0.06F, w);
                blendArm(m.leftArm, -0.75F, 0.78F, 0.06F, w);
                d.liftAdd -= 0.3F * (w - glance);
            }
            case RELIEVED -> {
                float exhale = pulse(u, 0.18F, 0.56F, 1);
                m.head.pitch += 0.24F * exhale - 0.17F * w;
                m.head.roll += 0.15F * exhale;
                m.body.pitch += 0.09F * exhale;
                m.rightArm.originZ -= 1.9F * reach;
                blendArm(m.rightArm, -1.19F, -1.05F, 0.08F, reach);
                blendArm(m.leftArm, -0.28F, 0.1F, -0.37F, exhale);
                m.leftLeg.pitch += 0.19F * exhale;
                d.spread += 0.15F * exhale;
            }
            case WORK_BREAK -> {
                float wipe = window(u, .11F, .32F, .61F, .88F);
                float sweep = smooth(seg(u, .3F, .65F));
                lean(root, 0.12F * (w - .8F * wipe));
                m.head.roll += (0.13F - 0.3F * sweep) * wipe;
                m.head.pitch -= 0.29F * wipe;
                m.body.yaw += 0.18F * w;
                m.leftLeg.roll -= 0.21F * w;
                blendArm(m.rightArm, -2.17F, -0.84F + 0.91F * sweep, 0.18F, wipe);
                blendArm(m.leftArm, -0.47F, 0.94F, -0.16F, w);
                d.liftAdd -= 0.17F * w;
            }
            case COOK_INVITE -> {
                float point = window(u, 0.38F, 0.64F, 0.8F, 1);
                m.head.yaw += 0.68F * point;
                m.body.yaw += 0.23F * point;
                m.head.roll -= 0.18F * (w - point);
                m.rightLeg.pitch -= 0.22F * point;
                blendArm(m.leftArm, -1.1F + 0.22F * beat, 0.18F, -0.36F, reach);
                blendArm(m.rightArm, -1.26F, 0.75F, 0.34F, point);
                d.swayAdd -= 0.16F * point;
            }
            case PREPARE -> {
                float chop = (1 - MathHelper.cos(8 * PI * u)) * 0.5F;
                lean(root, (0.1F + 0.055F * chop) * w);
                m.body.yaw += 0.11F * beat * w;
                m.head.pitch += 0.29F * w;
                m.leftLeg.pitch -= 0.18F * w;
                blendArm(m.rightArm, -1.45F + 0.52F * chop, -0.29F, 0.09F, w);
                blendArm(m.leftArm, -0.93F, 0.27F, -0.1F, w);
                d.swayAdd += 0.07F * w * beat;
            }
            case TEND_FIRE -> {
                float fan = MathHelper.sin(6 * PI * u) * w;
                lean(root, 0.18F * w);
                m.head.yaw += 0.4F * pulse(u, .51F, .78F, 1);
                m.head.pitch += 0.19F * w;
                m.body.roll -= 0.12F * w;
                m.rightLeg.pitch -= 0.37F * w;
                blendArm(m.rightArm, -0.98F, -0.13F + 0.38F * fan, 0.16F, w);
                blendArm(m.leftArm, -1.25F - 0.36F * fan, 0.15F, -0.28F, w);
                d.liftAdd += 0.15F * fan;
            }
            case TASTE -> {
                float inhale = pulse(u, 0.12F, 0.47F, 0.82F);
                m.head.pitch += 0.32F * inhale - 0.16F * pulse(u, .55F, .77F, 1);
                m.head.roll += 0.14F * reach;
                m.body.pitch += 0.12F * inhale;
                blendArm(m.rightArm, -1.15F - 0.69F * inhale, -0.5F, 0.1F, w);
                blendArm(m.leftArm, -1.05F, 0.48F, -0.12F, reach);
                d.liftAdd += 0.18F * inhale;
            }
            case BOUQUET -> {
                float accept = smooth(seg(u, 0.36F, 0.70F));
                float bow = pulse(u, 0.18F, 0.42F, 0.75F);
                lean(root, 0.11F * bow);
                m.head.pitch += 0.32F * bow;
                m.head.roll += 0.16F * accept * w;
                blendArm(m.rightArm, -1.30F + 0.57F * accept, -0.41F, 0.22F, w);
                blendArm(m.leftArm, -1.30F + 0.57F * accept, 0.41F, -0.22F, w);
                d.swayAdd += 0.08F * bow;
            }
            case LISTEN -> {
                m.head.roll += 0.25F * w;
                m.head.pitch += 0.18F * beat * w;
                m.leftLeg.pitch -= 0.2F * Math.abs(beat) * w;
                blendArm(m.leftArm, -2.48F, 0.1F, 0.33F, w);
            }
            case RECOGNIZE -> {
                hop(root, 2.4F * pulse(u, 0.04F, 0.24F, 0.49F));
                m.head.roll -= 0.23F * reach;
                blendArm(m.rightArm, -1.15F, -0.9F, 0.26F, w);
                blendArm(m.leftArm, -2.14F, 0.22F, -0.88F, reach);
                d.spread += 0.35F * w;
            }
            case BOO -> {
                lean(root, -0.26F * reach);
                m.head.yaw += 0.4F * beat * w;
                blendArm(m.rightArm, -2.75F, -0.05F, -0.22F, w);
                blendArm(m.leftArm, -2.75F, 0.05F, 0.22F, w);
                d.liftAdd -= 0.45F * w;
            }
            case DANCE_BOW -> {
                lean(root, 0.34F * reach);
                m.body.pitch += 0.39F * reach;
                m.head.pitch += 0.35F * reach;
                blendArm(m.rightArm, -0.87F, -1.09F, 0.25F, w);
                blendArm(m.leftArm, 0.65F, -0.1F, -0.64F, w);
                m.leftLeg.roll += 0.26F * w;
            }
            case DANCE_SOLO -> {
                m.body.yaw += 0.51F * w;
                m.head.roll += 0.33F * w;
                blendArm(m.leftArm, -1.3F, 0.4F, -0.95F, reach);
                m.rightLeg.pitch += 0.44F * pulse(u, 0.22F, 0.52F, 0.93F);
            }
            case SING_LOW -> {
                m.mouth.visible = w > 0.1F;
                m.mouth.xScale = 1.22F;
                m.mouth.yScale = w * (0.72F + 0.26F * beat);
                m.head.pitch += (0.12F + 0.09F * beat) * w;
                m.body.yaw -= 0.3F * w;
                blendArm(m.leftArm, -1.97F, 0.62F, -0.09F, w);
                blendArm(m.rightArm, -1.12F, -0.97F, 0.12F, w);
            }
            case DUET_LISTEN -> {
                m.head.roll -= 0.28F * w;
                lean(root, 0.16F * w);
                blendArm(m.rightArm, -2.72F, 0, -0.25F, w);
                blendArm(m.leftArm, -1.38F, 0.27F, -0.24F, reach);
            }
            case DUET_FINISH -> {
                m.head.pitch -= 0.38F * reach;
                m.mouth.visible = reach > 0.25F;
                blendArm(m.rightArm, -1.36F, -0.6F, 0.09F, w);
                blendArm(m.leftArm, -1.0F - 1.56F * reach, 0.1F, -0.57F, w);
                d.liftAdd += 0.35F * reach;
            }
            case DUET_MISS -> {
                m.head.yaw -= 0.32F * beat * w;
                m.head.roll += 0.26F * w;
                blendArm(m.leftArm, -1.97F, 0.56F, -0.24F, w);
                blendArm(m.rightArm, -0.46F, 0, 0.8F * reach, w);
            }
            case MIRROR_WAIT -> {
                lean(root, 0.12F * w);
                m.head.roll += 0.15F * beat * w;
                blendArm(m.leftArm, -0.65F, 0.94F, 0, w);
                blendArm(m.rightArm, -0.65F, -0.94F, 0, w);
            }
            case MIRROR_WIN -> {
                float high = pulse(u, 0.1F, 0.41F, 0.68F);
                hop(root, 2.5F * high);
                blendArm(m.rightArm, -2.36F, -0.08F, 0.22F, w);
                m.rightLeg.pitch += 0.66F * high;
                tilt(root, 0.17F * w);
            }
            case MIRROR_MISS -> {
                tilt(root, 0.28F * beat * w);
                blendArm(m.leftArm, -0.58F, 0.15F, -1.4F, w);
                blendArm(m.rightArm, -0.61F, -0.15F, 1.4F, w);
                m.leftLeg.roll -= 0.45F * reach;
            }
            case RHYTHM_READY -> {
                m.rightLeg.roll += 0.32F * w;
                m.leftLeg.roll -= 0.32F * w;
                m.head.pitch += 0.2F * beat * w;
                blendArm(m.rightArm, -2.82F, 0.11F, 0.13F, w);
                blendArm(m.leftArm, -1.12F, 0.64F, 0, w);
            }
            case BEAT_LEFT, BEAT_RIGHT -> {
                boolean left = s.action == TetoAction.BEAT_LEFT;
                float sign = left ? -1 : 1;
                root.originX += 1.9F * sign * w;
                tilt(root, 0.21F * sign * w);
                m.head.yaw += sign * 0.46F * w;
                blendArm(left ? m.rightArm : m.leftArm, -0.25F, 0, -sign * 1.53F, w);
                blendArm(left ? m.leftArm : m.rightArm, -1.24F, -sign * 0.85F, 0, w);
                (left ? m.rightLeg : m.leftLeg).roll -= sign * 0.46F * w;
                d.swayAdd += 0.4F * sign * w;
            }
            case BEAT_UP -> {
                hop(root, 4 * w);
                m.head.pitch -= 0.48F * w;
                m.leftLeg.pitch += 0.75F * w;
                blendArm(m.leftArm, -3.02F, 0, -0.14F, w);
                blendArm(m.rightArm, -3.02F, 0, 0.14F, w);
            }
            case BEAT_DOWN -> {
                root.originY += 3.8F * w;
                m.body.pitch += 0.32F * w;
                m.head.pitch += 0.28F * w;
                m.rightLeg.pitch -= 0.84F * w;
                m.leftLeg.roll -= 0.56F * w;
                blendArm(m.rightArm, -0.34F, -0.1F, -0.14F, w);
                blendArm(m.leftArm, -1.46F, 0.86F, -0.21F, w);
            }
            case RHYTHM_CLAP -> {
                float clap = 0.15F + 0.38F * reach;
                blendArm(m.rightArm, -1.42F, -clap, 0.05F, w);
                blendArm(m.leftArm, -1.42F, clap, -0.05F, w);
                m.head.pitch += 0.27F * reach;
                d.liftAdd += 0.18F * reach;
            }
            case RHYTHM_WIN -> {
                m.body.yaw += 0.36F * w;
                m.head.roll -= 0.21F * w;
                blendArm(m.rightArm, -2.98F + 0.53F * beat, 0, 0.29F, w);
                blendArm(m.leftArm, -0.65F, 0.92F, -0.12F, w);
                hop(root, 1.8F * w * Math.abs(beat));
            }
            case RHYTHM_LOSS -> {
                m.head.pitch += 0.42F * w;
                tilt(root, -0.16F * reach);
                blendArm(m.rightArm, -2.68F, -0.25F, -0.22F + beat * 0.13F, w);
                m.leftLeg.pitch += 0.34F * w;
                d.spread -= 0.26F * w;
            }
            case GAMES_YAWN -> {
                m.head.pitch += (0.26F - 0.64F * reach) * w;
                m.mouth.visible = reach > 0.14F;
                m.mouth.yScale = reach;
                blendArm(m.rightArm, -2.05F, -0.59F, 0, w);
                blendArm(m.leftArm, -2.68F, 0, -0.62F, reach);
                d.liftAdd -= 0.32F * w;
            }
            case SLAP -> {
                float swing = kf(u, 0, 0, 0.29F, -1, 0.44F, 0.23F, 0.54F, 1, 0.77F, 0.32F, 1, 0);
                float contact = pulse(u, 0.29F, 0.44F, 0.67F);
                m.body.yaw += 0.52F * swing;
                m.head.roll -= 0.09F * swing;
                lean(root, 0.22F * contact);
                blendArm(m.rightArm, -1.32F - 0.38F * contact, -1.21F * swing, 0.13F - 0.21F * swing, w);
                blendArm(m.leftArm, -0.58F, -0.24F, -0.29F, w);
                d.swayAdd += swing * 0.38F;
            }
            case STIR, GRILL -> {
                boolean pot = s.action == TetoAction.STIR;
                float a = u * PI * (pot ? 12 : 6);
                float turn = MathHelper.sin(a), lift = MathHelper.cos(a);
                lean(root, (0.18F + 0.04F * lift) * w);
                m.head.pitch += 0.22F * w;
                m.body.yaw += turn * 0.09F * w;
                blendArm(m.rightArm, -1.04F + (pot ? 0.16F : 0.39F) * lift, -0.36F + turn * 0.30F,
                        pot ? turn * 0.15F : lift * 0.49F, w);
                blendArm(m.leftArm, -0.83F, 0.33F, -0.12F, w);
            }
            case CHANGE -> {
                float turn = smooth(seg(u, 0.14F, 0.91F));
                root.yaw += 2 * PI * turn;
                m.head.pitch += 0.34F * w;
                blendArm(m.leftArm, -1.11F + beat * 0.26F, 0.91F, 0.12F, w);
                blendArm(m.rightArm, -1.13F - beat * 0.26F, -0.91F, -0.12F, w);
                d.spread += 0.38F * w;
            }
            case SING -> {
                m.head.pitch -= (0.24F + beat * 0.09F) * w;
                m.mouth.visible = w > 0.1F;
                m.mouth.xScale = 0.86F;
                m.mouth.yScale = (0.52F + 0.38F * Math.abs(MathHelper.sin(PI * u * 6))) * w;
                blendArm(m.rightArm, -1.94F, -0.54F, 0.14F, w);
                blendArm(m.leftArm, -0.75F + beat * 0.24F, 0.15F, -0.71F, w);
                tilt(root, 0.06F * beat * w);
            }
            case HOP -> {
                hop(root, reach * 6);
                m.rightLeg.pitch -= reach * 0.46F;
                m.leftLeg.pitch += reach * 0.46F;
                blendArm(m.leftArm, -2.57F, 0, -0.58F, reach);
                blendArm(m.rightArm, -2.57F, 0, 0.58F, reach);
            }
            case CROUCH, DISMAY -> {
                boolean sad = s.action == TetoAction.DISMAY;
                m.head.pitch += w * (sad ? 0.63F : 0.18F);
                m.head.roll += sad ? 0.10F * beat * w : 0;
                m.body.pitch += w * (sad ? 0.21F : 0.51F);
                root.originY += (sad ? 0.6F : 2.6F) * w;
                m.rightLeg.pitch -= (sad ? 0.05F : 0.63F) * w;
                m.leftLeg.pitch = m.rightLeg.pitch;
                blendArm(m.rightArm, sad ? -2.09F : -0.93F, -0.39F, 0, w);
                blendArm(m.leftArm, sad ? -2.09F : -0.93F, 0.39F, 0, w);
                d.liftAdd -= 0.25F * w;
            }
            case WAVE -> {
                blendArm(m.rightArm, -2.68F, 0.18F, -0.54F + 0.38F * MathHelper.sin(6 * PI * u), w);
                tilt(root, 0.055F * w);
                m.head.roll -= 0.19F * w;
                hop(root, 1.45F * pulse(u, 0.1F, 0.32F, 0.61F));
                d.spread += 0.14F * w;
            }
            case NOD -> {
                m.head.pitch += 0.35F * pulse(u, 0.03F, 0.26F, 0.49F) + 0.21F * pulse(u, 0.46F, 0.67F, 0.98F);
                m.body.pitch += 0.06F * w;
                d.swayAdd += beat * 0.08F * w;
            }
            case CONCERN -> {
                lean(root, 0.075F * w);
                m.head.roll -= 0.19F * w;
                blendArm(m.leftArm, -1.05F, -0.74F, 0.23F, w);
                blendArm(m.rightArm, -1.30F, 0.16F, -0.12F, reach);
                d.liftAdd -= 0.14F * w;
            }
            case STRETCH -> {
                float rise = window(u, 0, 0.36F, 0.64F, 1);
                blendArm(m.rightArm, -2.87F, 0.09F, -0.38F, rise);
                blendArm(m.leftArm, -2.94F, -0.06F, 0.48F, rise);
                m.head.pitch -= 0.31F * rise;
                tilt(root, 0.08F * rise * MathHelper.sin(PI * 2 * u));
                hop(root, 0.9F * rise);
                d.spread += rise * 0.15F;
            }
            case SHIVER -> {
                float tremor = MathHelper.sin(u * PI * 15) * w;
                blendArm(m.rightArm, -1.13F, 0.95F, -0.42F, w);
                blendArm(m.leftArm, -1.24F, -0.95F, 0.39F, w);
                m.body.yaw += tremor * 0.1F;
                m.head.roll += tremor * 0.06F;
                m.head.pitch += w * 0.21F;
                d.swayAdd += 0.12F * tremor;
            }
            case INSPECT -> {
                lean(root, 0.08F * reach);
                m.head.roll += 0.26F * w;
                m.head.pitch += 0.15F * reach;
                blendArm(m.rightArm, -0.86F, 0.68F, -0.37F, w);
                d.spread += 0.11F * reach;
            }
            case MINE, DIG -> {
                boolean mining = s.action == TetoAction.MINE;
                float strike = mining ? pulse(u, 0.14F, 0.34F, 0.55F) + pulse(u, 0.55F, 0.77F, 0.97F)
                        : pulse(u, 0.18F, 0.61F, 0.93F);
                blendArm(m.rightArm, (mining ? -2.47F : -1.86F) + strike * 1.54F, 0.12F, -0.19F, w);
                blendArm(m.leftArm, -0.34F - 0.34F * strike, -0.12F, 0.29F, w);
                m.body.yaw += (-0.27F + 0.49F * strike) * w;
                lean(root, 0.13F * strike);
                m.rightLeg.pitch -= 0.19F * w;
                d.liftAdd += 0.18F * strike;
            }
            case REAP -> {
                lean(root, 0.12F * w);
                blendArm(m.rightArm, -0.96F, mix(-0.57F, 0.86F, smooth(u)), -0.23F, w);
                m.body.yaw += (u - 0.5F) * 0.91F * w;
                m.head.pitch += 0.19F * w;
            }
            case SOW, OFFER, PLACE -> {
                boolean offer = s.action == TetoAction.OFFER;
                boolean sow = s.action == TetoAction.SOW;
                float bend = offer ? 0.06F : sow ? 0.21F : 0.12F;
                lean(root, bend * reach);
                m.body.pitch += bend * reach;
                m.head.roll += (offer ? 0.18F : -0.06F) * w;
                m.leftLeg.pitch += 0.26F * reach;
                blendArm(m.rightArm, -0.58F - (offer ? 0.82F : 0.52F) * reach,
                        0.14F + (sow ? 0.32F * beat : 0.08F), -0.09F, w);
                blendArm(m.leftArm, offer ? -1.13F : -0.39F, -0.18F, 0.28F, w);
                d.swayAdd += 0.07F * beat * w;
            }
            default -> { }
        }
    }

    private static void outburst(TetoEntityModel m, float u, Drill d) {
        float inhale = pulse(u, 0, .16F, .34F);
        float shout = window(u, .14F, .32F, .56F, .81F);
        float accent = pulse(u, .41F, .57F, .73F);
        float spent = pulse(u, .62F, .82F, 1);
        float stance = window(u, 0, .25F, .70F, 1);
        lean(m.getRootPart(), -.085F * inhale + .17F * shout + .045F * accent);
        m.body.pitch += .14F * shout + .09F * spent;
        m.body.yaw += .19F * inhale - .14F * accent;
        m.head.pitch += .19F * inhale - .38F * shout + .1F * accent + .28F * spent;
        m.head.yaw = mix(m.head.yaw, -.08F * accent, shout);
        m.rightArm.originY -= 1.14F * inhale - .57F * spent;
        m.leftArm.originY -= .84F * inhale - .42F * spent;
        blendArm(m.rightArm, -.91F * inhale + .41F * shout - .61F * accent, -.42F * inhale, .17F + .62F * shout, stance);
        blendArm(m.leftArm, -.52F * inhale + .26F * shout, .38F * inhale, -.13F - .41F * shout - .24F * accent, stance);
        m.leftLeg.pitch -= .28F * stance;
        m.leftLeg.originY -= .73F * inhale;
        m.rightLeg.yaw += .21F * stance;
        d.spread += .32F * pulse(u, .21F, .39F, .78F);
        d.liftAdd += .2F * inhale - .23F * spent;
    }

    private static void doorWarning(TetoEntityModel m, float u, Drill d) {
        // One palm stays between them while the other arm points back through the door.
        float stop = window(u, 0, .24F, .74F, 1);
        float glance = pulse(u, .19F, .37F, .57F);
        float point = window(u, .26F, .53F, .69F, .94F);
        float pull = pulse(u, .68F, .84F, 1);
        lean(m.getRootPart(), .09F * stop - .15F * pull);
        tilt(m.getRootPart(), -.045F * point);
        m.body.yaw += .26F * stop - .51F * point;
        m.head.yaw = mix(m.head.yaw, .58F * glance, stop);
        m.head.pitch += -.23F * stop + .19F * point - .12F * pull;
        m.leftArm.originZ -= 1.35F * stop;
        blendArm(m.leftArm, -1.49F + .38F * point, .15F + .32F * pull, -.14F, stop);
        blendArm(m.rightArm, -.73F - .67F * point, -.63F + 1.63F * point, .21F + .48F * point, stop);
        m.rightLeg.pitch += .21F * point;
        m.leftLeg.yaw -= .18F * stop;
        d.swayAdd += .25F * pulse(u, .29F, .55F, .86F) - .14F * pull;
    }

    private static void push(TetoEntityModel m, float u, TetoAction action, Drill d) {
        boolean panic = action == TetoAction.PANIC_PUSH;
        float hit = action.contact();
        float brace = pulse(u, 0, hit * .48F, hit);
        float drive = pulse(u, hit * .39F, hit, panic ? .67F : .79F);
        float recoil = pulse(u, hit, panic ? .68F : .74F, 1);
        float hands = window(u, 0, hit * .82F, .61F, 1);
        lean(m.getRootPart(), -.09F * brace + (panic ? .12F : .18F) * drive - (panic ? .16F : .05F) * recoil);
        m.body.yaw += (panic ? -.25F : .16F) * (brace - drive);
        m.body.pitch += .11F * drive + (panic ? .19F : .04F) * recoil;
        m.head.pitch += .14F * brace - .24F * drive + (panic ? .36F : .1F) * recoil;
        m.head.yaw += panic ? -.28F * drive - .46F * recoil : .08F * brace;
        m.rightArm.originZ -= (panic ? 1.66F : 2.15F) * drive;
        m.leftArm.originZ -= (panic ? 2.26F : 1.9F) * drive;
        if (panic) {
            // Left hand leads; the right sleeve comes back up to shield the face.
            m.leftArm.originY -= .68F * drive;
            blendArm(m.leftArm, -1.2F - .44F * drive, .75F - .66F * drive, -.32F, hands);
            blendArm(m.rightArm, -1.32F - .14F * drive - .84F * recoil, -.52F + .37F * drive, .09F, hands);
            m.rightLeg.pitch += .39F * recoil;
            m.leftLeg.pitch -= .14F * drive;
        } else {
            blendArm(m.rightArm, -.86F - .73F * drive, -.48F + .36F * drive, .11F, hands);
            blendArm(m.leftArm, -.79F - .73F * drive, .51F - .39F * drive, -.1F, hands);
            m.leftLeg.pitch -= .31F * drive;
            m.rightLeg.yaw += .22F * hands;
        }
        d.spread += .23F * pulse(u, hit * .74F, hit + .09F, .82F);
        d.liftAdd -= .27F * recoil;
    }

    private static void breakdown(TetoEntityModel m, float u, Drill d) {
        float gasp = pulse(u, 0, .14F, .31F);
        float fold = window(u, .13F, .37F, .66F, .98F);
        float cover = window(u, .09F, .33F, .62F, .92F);
        float catchBreath = pulse(u, .34F, .43F, .54F) + .61F * pulse(u, .53F, .61F, .75F);
        float release = pulse(u, .67F, .84F, 1);
        lean(m.getRootPart(), -.055F * gasp + .17F * fold - .035F * catchBreath);
        m.getRootPart().originY += 1.06F * fold;
        m.body.pitch += .26F * fold - .09F * catchBreath;
        m.head.pitch += -.21F * gasp + .49F * fold + .21F * release;
        m.head.roll += .17F * fold - .19F * release;
        m.rightArm.originY -= .78F * catchBreath;
        m.leftArm.originY -= .93F * catchBreath;
        m.leftArm.originZ -= 2.3F * fold;
        blendArm(m.leftArm, -1.34F, 1.16F, .12F, window(u, 0, .26F, .78F, 1));
        blendArm(m.rightArm, -2.05F + .32F * release, -.47F, -.07F, cover);
        m.leftLeg.pitch -= .42F * fold;
        m.rightLeg.pitch += .43F * fold;
        m.leftLeg.yaw += .18F * fold;
        d.liftAdd -= .39F * fold - .08F * catchBreath;
        d.swayAdd += .19F * release;
    }

    private static void takeFlowers(TetoEntityModel m, float u, Drill d) {
        float pause = pulse(u, 0, .11F, .26F);
        float accept = window(u, .07F, 13F / 42, .37F, .62F);
        float cradle = window(u, .32F, .56F, .76F, 1);
        float smell = pulse(u, .49F, .66F, .8F);
        float thanks = pulse(u, .73F, .84F, 1);
        lean(m.getRootPart(), -.04F * pause + .13F * accept + .06F * thanks);
        m.body.yaw -= .14F * accept - .11F * cradle;
        m.head.pitch += .24F * pause + .29F * accept + .24F * smell - .16F * thanks;
        m.head.roll -= .18F * cradle;
        m.rightArm.originZ -= 1.35F * accept;
        m.rightArm.originY -= .72F * smell;
        blendArm(m.rightArm, -1.33F + .47F * cradle - .57F * smell, -.32F - .39F * cradle, .12F, window(u, .04F, 13F / 42, .8F, 1));
        blendArm(m.leftArm, -1.1F + .28F * cradle - .39F * smell, .31F + .32F * cradle, -.09F, window(u, .16F, .41F, .76F, .96F));
        m.rightLeg.pitch -= .2F * accept;
        m.leftLeg.yaw -= .15F * cradle;
        d.liftAdd -= .16F * smell;
        d.swayAdd += .17F * thanks;
    }

    private static void happyTears(TetoEntityModel m, float u, Drill d) {
        float breath = pulse(u, .02F, .19F, .37F);
        float heart = window(u, 0, .25F, .79F, 1);
        float wipe = window(u, .29F, .51F, .61F, .81F);
        float sweep = smooth(seg(u, .5F, .66F));
        float smile = window(u, .39F, .7F, .82F, 1);
        // Each bead forms once. The right one fades under the passing sleeve.
        placeTear(m.leftTear, smooth(seg(u, .24F, .78F)), window(u, .09F, .22F, .81F, .96F));
        placeTear(m.rightTear, smooth(seg(u, .17F, .54F)), window(u, .05F, .19F, .5F, .65F));
        lean(m.getRootPart(), .075F * breath + .05F * wipe - .04F * smile);
        tilt(m.getRootPart(), .043F * heart - .065F * smile);
        m.body.pitch += .09F * breath - .06F * smile;
        m.head.pitch += .24F * breath + .14F * wipe - .29F * smile;
        m.head.roll += -.17F * wipe + .21F * smile;
        m.leftArm.originZ -= 1.37F * heart;
        m.leftArm.originY -= .68F * breath;
        blendArm(m.leftArm, -1.24F + .14F * smile, 1.02F, .12F, heart);
        blendArm(m.rightArm, -2.09F, -.54F + .47F * sweep, .1F, wipe);
        m.leftLeg.yaw += .17F * heart;
        m.rightLeg.pitch += .16F * smile;
        d.liftAdd -= .18F * breath - .13F * smile;
        d.swayAdd += .19F * pulse(u, .56F, .76F, 1);
    }

    static float smooth(float x) {
        float c = MathHelper.clamp(x, 0.0F, 1.0F);
        return c * c * (3.0F - 2.0F * c);
    }

    /** Fade in over the first {@code in} fraction and out over the last {@code out} fraction. */
    static float env(float u, float in, float out) {
        return smooth(u / in) * smooth((1.0F - u) / out);
    }

    /** Normalized position of {@code u} inside [from, to]. */
    static float seg(float u, float from, float to) {
        return MathHelper.clamp((u - from) / (to - from), 0.0F, 1.0F);
    }

    /** Smooth window: rises in [riseStart, riseEnd], holds, falls in [fallStart, fallEnd]. */
    static float window(float t, float riseStart, float riseEnd, float fallStart, float fallEnd) {
        return smooth((t - riseStart) / (riseEnd - riseStart)) * smooth((fallEnd - t) / (fallEnd - fallStart));
    }

    /** Unity bump that rises from {@code riseStart} to {@code peak} and decays to {@code fallEnd}. */
    static float pulse(float t, float riseStart, float peak, float fallEnd) {
        if (t <= riseStart || t >= fallEnd) {
            return 0.0F;
        }
        return t < peak ? smooth((t - riseStart) / (peak - riseStart)) : smooth((fallEnd - t) / (fallEnd - peak));
    }

    /** Piecewise smoothstep keyframes: pairs of (time, value), times ascending. */
    private static float kf(float t, float... keys) {
        if (t <= keys[0]) {
            return keys[1];
        }
        for (int i = 0; i + 3 < keys.length; i += 2) {
            float t0 = keys[i];
            float t1 = keys[i + 2];
            if (t <= t1) {
                float span = t1 - t0;
                float w = span <= 1.0E-5F ? 1.0F : smooth((t - t0) / span);
                return mix(keys[i + 1], keys[i + 3], w);
            }
        }
        return keys[keys.length - 1];
    }

    static float mix(float from, float to, float w) {
        return from + (to - from) * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Whole-body root helpers (all offsets keep the feet planted where possible)
    // ---------------------------------------------------------------------------------------------

    /** Leans the whole figure forward around the feet; positive pitch tips the head forward. */
    static void lean(ModelPart root, float deltaPitch) {
        float next = root.pitch + deltaPitch;
        root.originZ -= FOOT_PX * (MathHelper.sin(next) - MathHelper.sin(root.pitch));
        root.pitch = next;
    }

    /** Rolls the whole figure sideways around the feet; positive roll tips the head to one side. */
    static void tilt(ModelPart root, float deltaRoll) {
        float next = root.roll + deltaRoll;
        root.originX += FOOT_PX * (MathHelper.sin(next) - MathHelper.sin(root.roll));
        root.roll = next;
    }

    /** Blends one arm from its current vanilla pose towards an absolute target. */
    static void blendArm(ModelPart arm, float pitch, float yaw, float roll, float w) {
        float k = MathHelper.clamp(w, 0.0F, 1.0F);
        arm.pitch = mix(arm.pitch, pitch, k);
        arm.yaw = mix(arm.yaw, yaw, k);
        arm.roll = mix(arm.roll, roll, k);
    }

    private static void hop(ModelPart root, float pixels) {
        root.originY -= pixels;
    }

    private static void squash(ModelPart root, float vertical, float horizontal) {
        root.yScale *= 1.0F - vertical;
        root.xScale *= 1.0F + horizontal;
        root.zScale = root.xScale;
    }

    // ---------------------------------------------------------------------------------------------
    // Locomotion: idle breathing, an occasional happy groove, walk sway and run lean
    // ---------------------------------------------------------------------------------------------

    private static void locomotion(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float age = s.age;
        ModelPart root = m.getRootPart();
        float cycle = s.limbSwingAnimationProgress * 0.6662F;
        float amp = Math.min(s.limbSwingAmplitude, 1.0F);
        float swing = MathHelper.sin(cycle) * amp;
        float walk = MathHelper.cos(cycle) * amp;

        if (s.idleAnimation.isRunning()) {
            float breathe = MathHelper.sin(age * 0.08F);
            m.body.pitch += breathe * 0.018F;
            m.head.pitch += breathe * 0.020F;
            m.head.roll += MathHelper.sin(age * 0.045F) * 0.035F + breathe * 0.012F;
            m.rightArm.roll += 0.02F + breathe * 0.022F;
            m.leftArm.roll -= 0.02F + breathe * 0.022F;
            m.rightLeg.pitch += breathe * 0.008F;
            m.leftLeg.pitch -= breathe * 0.008F;
            float shift = MathHelper.sin(age * 0.022F);
            tilt(root, shift * 0.014F);
            m.body.roll += -shift * 0.02F;

            // Short happy groove every few seconds: two springy bounces, hip sway and a head bob.
            float period = 150.0F;
            float phase = (age % period) / period;
            float groove = window(phase, 0.10F, 0.20F, 0.32F, 0.44F);
            if (groove > 0.0F && s.action == TetoAction.IDLE && !s.sleepy) {
                float beat = (phase - 0.10F) / 0.34F;
                float bounce = Math.abs(MathHelper.sin(beat * PI * 2.0F));
                float grooveSin = MathHelper.sin(beat * PI * 2.0F);
                hop(root, groove * bounce * 2.2F);
                m.head.roll += groove * 0.14F * grooveSin;
                m.head.pitch += groove * 0.05F * (0.5F - bounce);
                m.body.yaw += groove * 0.10F * grooveSin;
                m.body.roll += groove * 0.03F * grooveSin;
                m.rightArm.pitch += groove * 0.30F * grooveSin;
                m.leftArm.pitch -= groove * 0.30F * grooveSin;
                m.rightArm.roll += groove * 0.10F * (0.5F + 0.5F * grooveSin);
                m.leftArm.roll -= groove * 0.10F * (0.5F - 0.5F * grooveSin);
                squash(root, groove * 0.025F * (1.0F - bounce), 0.0F);
                d.swayAdd += groove * 0.10F * grooveSin;
                d.spinMul += groove * 2.0F;
            }
        }

        if (s.walkAnimation.isRunning()) {
            float bob = Math.abs(MathHelper.cos(cycle)) * amp;
            hop(root, bob * 1.6F);
            m.body.pitch += 0.03F * amp;
            m.body.yaw += swing * 0.09F;
            m.body.roll += -swing * 0.035F;
            m.head.roll += -swing * 0.025F;
            m.rightArm.roll += 0.05F;
            m.leftArm.roll -= 0.05F;
            d.swayAdd += -swing * 0.06F;
            d.spinMul += 0.6F;
        }

        if (s.runAnimation.isRunning()) {
            float runLean = Math.min(0.12F + Math.abs(walk) * 0.08F, 0.24F);
            lean(root, runLean);
            hop(root, Math.abs(walk) * 1.9F);
            m.body.pitch += runLean * 0.35F;
            m.body.yaw += swing * 0.06F;
            m.head.pitch -= runLean * 0.5F;
            m.rightArm.roll += 0.06F;
            m.leftArm.roll -= 0.06F;
            d.liftAdd -= 0.08F;
            d.blur += 0.25F;
            d.swayAdd += -runLean * 0.35F;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Sleep: slow breathing, relaxed arms and an occasional tiny twitch
    // ---------------------------------------------------------------------------------------------

    private static void nightmare(TetoEntityModel m, TetoEntityRenderState s) {
        float t = s.dreamTicks + s.age - (float)Math.floor(s.age);
        float intensity = Math.min(1F,t/32F);
        float cycle = t % 158F / 158F;
        float turn = pulse(cycle,.06F,.38F,.9F) * intensity;
        float curl = pulse(cycle,.19F,.53F,.96F) * intensity;
        float grip = pulse(cycle,.28F,.59F,.86F) * intensity;
        float breath = MathHelper.sin(t*.29F + .6F*MathHelper.sin(t*.047F))*intensity;
        float side = s.embraceSide == 0 ? (t%316F<158F ? 1F : -1F) : -s.embraceSide;
        m.body.roll += side*turn*.12F;
        m.body.pitch += curl*.09F + breath*.035F;
        m.head.yaw += side*turn*.42F;
        m.head.pitch += curl*.17F - breath*.045F;
        m.rightLeg.pitch -= curl*(side>0?.36F:.18F);
        m.leftLeg.pitch -= curl*(side>0?.18F:.36F);
        m.rightArm.pitch += grip*(s.embraceSide==0?.35F:.15F);
        m.leftArm.pitch += grip*(s.embraceSide==0?.28F:.12F);
        m.rightArm.roll -= grip*.19F;
        m.leftArm.roll += grip*.19F;
    }

    private static void sleep(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float age = s.age;
        float breathe = MathHelper.sin(age * 0.07F);
        float phase = (age % 90.0F) / 90.0F;
        float twitch = pulse(phase, 0.0F, 0.06F, 0.14F);
        ModelPart root = m.getRootPart();
        hop(root, -0.8F);
        tilt(root, 0.02F);
        m.head.pitch = 0.32F + breathe * 0.022F + twitch * 0.05F;
        m.head.yaw = 0.0F;
        m.head.roll = 0.12F + twitch * 0.06F;
        m.body.pitch = 0.05F + breathe * 0.02F;
        m.body.yaw = 0.0F;
        m.body.roll = 0.03F;
        m.rightArm.pitch = 1.05F + breathe * 0.02F;
        m.rightArm.yaw = 0.10F;
        m.rightArm.roll = -0.06F;
        m.leftArm.pitch = 1.05F + breathe * 0.02F;
        m.leftArm.yaw = -0.10F;
        m.leftArm.roll = 0.06F;
        m.rightLeg.pitch = 0.0F;
        m.leftLeg.pitch = 0.0F;
        m.rightLeg.roll = -0.03F;
        m.leftLeg.roll = 0.03F;
        d.spinMul = 0.0F;
        d.swayMul = 0.0F;
        d.swayAdd = twitch * 0.10F;
        d.liftAdd = 0.20F;
        d.spread = 0.16F;
        d.blur = twitch * 0.5F;
    }

    // ---------------------------------------------------------------------------------------------
    // Attack: lunge, leg step and follow-through layered over the vanilla arm swing
    // ---------------------------------------------------------------------------------------------

    private static void attack(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float swing = s.handSwingProgress;
        if (swing <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float arc = MathHelper.sin(MathHelper.sqrt(swing) * PI);
        float snap = MathHelper.sin(swing * PI);
        float dir = s.preferredArm == Arm.LEFT ? -1.0F : 1.0F;
        lean(root, 0.11F * arc);
        hop(root, 1.3F * arc);
        m.leftLeg.pitch += -0.24F * arc * dir;
        m.rightLeg.pitch += 0.16F * arc * dir;
        m.body.pitch += 0.07F * arc;
        m.body.yaw += 0.20F * snap * dir;
        m.body.roll += -0.05F * arc * dir;
        m.head.pitch += 0.08F * arc;
        m.head.yaw += 0.10F * snap * dir;
        d.spinRate += 0.05F * arc;
        d.liftAdd += -0.10F * arc;
        d.swayAdd += 0.14F * MathHelper.sin(swing * PI * 2.0F) * arc;
        d.blur += 0.25F * arc;
    }

    // ---------------------------------------------------------------------------------------------
    // Sonic boost: launch stretch, superman dash (tier 1) or swept-wing Mach 2 jet (tier 2)
    // ---------------------------------------------------------------------------------------------

    private static void sonic(TetoEntityModel m, TetoEntityRenderState s, Drill d, boolean tier2) {
        ModelPart root = m.getRootPart();
        float age = s.age;
        float w = 1.0F;
        float stretch = 0.0F;
        float squash = 0.0F;
        if (s.boostTotal > 0) {
            float elapsed = s.boostElapsed;
            float remaining = Math.max(0.0F, s.boostTotal - elapsed);
            w = Math.min(smooth(elapsed / 5.0F), smooth(remaining / 6.0F));
            stretch = MathHelper.sin(MathHelper.clamp(elapsed / 7.0F, 0.0F, 1.0F) * PI) * 0.10F;
            squash = MathHelper.sin(MathHelper.clamp(1.0F - remaining / 6.0F, 0.0F, 1.0F) * PI) * 0.08F;
        }
        if (w <= 0.0F) {
            return;
        }
        float flutter = w * (tier2 ? 0.05F : 0.03F);
        float turbo = MathHelper.sin(age * (tier2 ? 2.6F : 1.7F));
        float weave = MathHelper.sin(age * (tier2 ? 0.22F : 0.16F));
        float bank = (tier2 ? 0.22F : 0.11F) * weave * w;

        // Bullet lean around the feet, plus a stretch on launch and a squash on landing.
        lean(root, (tier2 ? 0.62F : 0.42F) * w);
        tilt(root, bank);
        root.yaw += (tier2 ? 0.10F : 0.05F) * MathHelper.sin(age * 0.17F + 0.9F) * w;
        hop(root, (tier2 ? 1.3F : 0.7F) * MathHelper.sin(age * 0.5F) * w);
        squash(root, squash * w - stretch * w, stretch * 0.5F * w - squash * 0.5F * w);

        if (tier2) {
            // Swept jet wings with slipstream vibration, legs pressed together.
            float wing = 0.06F * MathHelper.sin(age * 1.9F);
            blendArm(m.rightArm, 0.92F + wing + flutter * turbo * 4.0F, 0.12F, 0.50F + flutter * 2.0F, w);
            blendArm(m.leftArm, 0.92F - wing + flutter * turbo * 4.0F, -0.12F, -0.50F - flutter * 2.0F, w);
            m.rightLeg.pitch += (0.62F + flutter * turbo) * w;
            m.leftLeg.pitch += (0.62F - flutter * turbo) * w;
            m.rightLeg.roll += -0.04F * w;
            m.leftLeg.roll += 0.04F * w;
            tilt(root, 0.035F * MathHelper.sin(age * 2.3F) * w);
        } else {
            // Superman dash: leading arm rammed forward, other arm trailing, split stride in the air.
            blendArm(m.rightArm, -2.62F + flutter * turbo * 4.0F, 0.16F, 0.10F, w);
            blendArm(m.leftArm, 0.85F - flutter * turbo * 4.0F, -0.10F, -0.42F, w);
            float kick = MathHelper.sin(age * 0.85F);
            m.rightLeg.pitch += (0.35F - 0.22F * kick) * w;
            m.leftLeg.pitch += (0.60F + 0.22F * kick) * w;
            m.rightLeg.roll += 0.07F * w;
            m.leftLeg.roll += -0.07F * w;
        }

        m.body.pitch += (tier2 ? -0.05F : 0.06F) * w + 0.025F * flutter * turbo * 4.0F;
        m.body.roll += (tier2 ? -bank * 0.5F : bank * 0.7F) + 0.02F * turbo * flutter * 4.0F;
        m.body.yaw += (tier2 ? 0.10F : 0.06F) * MathHelper.sin(age * 0.21F) * w;
        m.head.pitch += (tier2 ? -0.34F : -0.48F) * w + 0.03F * flutter * turbo * 4.0F;
        m.head.roll += -bank * 0.6F;
        m.head.yaw += (tier2 ? -0.08F : -0.05F) * MathHelper.sin(age * 0.17F + 0.9F) * w;

        d.spinMul *= 1.0F - 0.5F * w;
        d.spinRate += (tier2 ? 1.15F : 0.65F) * w;
        d.liftAdd += (tier2 ? -0.44F : -0.34F) * w;
        d.spread += (tier2 ? 0.06F : 0.0F) * w;
        d.swayMul *= 1.0F - 0.5F * w;
        d.swayAdd += 0.04F * (tier2 ? 1.6F : 1.0F) * MathHelper.sin(age * 1.4F) * w;
        d.blur += 0.8F * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Pet: happy double-hop, nuzzling head roll and both hands up to the cheeks
    // ---------------------------------------------------------------------------------------------

    private static void pet(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.14F, 0.24F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float hopShape = kf(u, 0.0F, 0.0F, 0.16F, 1.0F, 0.45F, 0.9F, 0.72F, 0.15F, 1.0F, 0.0F);
        hop(root, hopShape * 2.6F * w);
        float happy = MathHelper.sin(u * PI * 2.0F);
        float nuzzle = MathHelper.sin(u * PI * 3.0F);
        float leanIn = MathHelper.sin(MathHelper.clamp(u, 0.0F, 1.0F) * PI);
        m.head.pitch += (-0.16F + 0.10F * nuzzle) * w;
        m.head.roll += (0.26F * happy + 0.05F) * w;
        m.body.pitch += (0.08F * leanIn + 0.03F * happy) * w;
        m.body.yaw += 0.10F * happy * w;
        float bounce = MathHelper.sin(u * PI * 4.0F) * 0.08F;
        blendArm(m.rightArm, -1.42F + bounce, 0.30F, -0.56F, w);
        blendArm(m.leftArm, -1.42F - bounce, -0.30F, 0.56F, w);
        m.rightLeg.pitch += -0.10F * hopShape * w;
        m.leftLeg.pitch += -0.10F * hopShape * w;
        d.spinMul += 2.6F * w;
        d.spinRate += 0.03F * w;
        d.liftAdd += -0.10F * w;
        d.swayAdd += 0.16F * happy * w;
        d.spread += 0.06F * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Feed: hand brings food to the mouth, three chewing noms, other hand on the tummy
    // ---------------------------------------------------------------------------------------------

    private static void feed(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.14F, 0.20F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float handUp = kf(u, 0.0F, 0.0F, 0.18F, 1.0F, 0.80F, 1.0F, 1.0F, 0.0F);
        float chew = 0.5F - 0.5F * MathHelper.cos(u * PI * 6.0F);
        float munch = window(u, 0.12F, 0.24F, 0.74F, 0.86F);
        blendArm(m.rightArm, -1.55F - 0.16F * chew, 0.46F, -0.34F, w * handUp);
        blendArm(m.leftArm, -0.62F, -0.42F, 0.30F, w * 0.85F);
        m.head.pitch += (0.10F + 0.24F * chew * munch) * w;
        m.head.roll += 0.12F * MathHelper.sin(u * PI * 2.0F) * w;
        m.body.pitch += (0.05F + 0.05F * chew * munch) * w;
        m.body.yaw += 0.06F * MathHelper.sin(u * PI * 3.0F) * w;
        hop(root, 0.8F * chew * munch * w);
        squash(root, -0.02F * chew * munch * w, 0.0F);
        d.spinMul += 1.8F * w;
        d.liftAdd += -0.08F * w;
        d.swayAdd += 0.06F * MathHelper.sin(s.age * 0.5F) * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Kiss: shy pull-back, lean in with a head tilt and closed eyes, then a leg pop and recoil
    // ---------------------------------------------------------------------------------------------

    static float partnerReach(float distance, float gap) {
        return partnerReach(distance, gap, 13.8F);
    }

    static float partnerReach(float distance, float gap, float limit) {
        return MathHelper.clamp((distance - gap) * 16 / TetoEntityRenderer.BASE_SCALE, -3.2F, limit);
    }

    /** Move one foot, then the other. The hips follow the midpoint of their two tracks. */
    static void partnerStep(BipedEntityModel<?> m, float reach, boolean rightFirst, float first, float second) {
        float leanPx = MathHelper.clamp(.58F * reach, 0, 2.6F);
        float travel = reach - leanPx;
        float front = (travel + 1.3F) * first;
        float back = (travel - 1.3F) * second;
        float angle = (float) Math.asin((front - back) / FOOT_PX);
        ModelPart root = m.getRootPart();
        root.originZ -= (front + back) * .5F;
        root.originY += 12 * (1 - MathHelper.cos(angle));
        lean(root, leanPx * second / FOOT_PX);
        ModelPart lead = rightFirst ? m.rightLeg : m.leftLeg;
        ModelPart trail = rightFirst ? m.leftLeg : m.rightLeg;
        lead.pitch = mix(lead.pitch, 0, first) - angle;
        trail.pitch = mix(trail.pitch, 0, first) + angle;
        lead.originY -= 3.6F * first * (1 - first);
        trail.originY -= 3.1F * second * (1 - second);
    }

    private static void danceKiss(TetoEntityModel m, float u, float distance, Drill d) {
        float settle = pulse(u, 0, .153F, .365F);
        float close = window(u, .18F, .443F, .677F, .884F);
        float release = pulse(u, .71F, .85F, 1);
        float hold = 1 - smooth((u - .77F) / .23F);
        float hand = 1 - smooth((u - .825F) / .175F);
        ModelPart root = m.getRootPart();
        partnerStep(m, partnerReach(distance, .692F, 19F), true, window(u, .03F, .268F, .84F, 1), close);
        tilt(root, .063F * settle - .037F * close + .021F * release);
        root.originY += .45F * settle - .83F * close;
        m.head.originY -= .42F * close;
        m.head.yaw = mix(m.head.yaw, -.076F, close) + .17F * settle;
        m.head.pitch = mix(m.head.pitch, -.236F, close) + .17F * release;
        m.head.roll += .282F * close + .092F * settle - .083F * release;
        m.body.yaw += .11F * settle - .131F * close;
        m.rightArm.originZ -= 1.32F * hand;
        m.leftArm.originZ -= 1.1F * hold;
        blendArm(m.rightArm, -1.46F - .21F * close, -.23F, .42F - .25F * close, hand);
        blendArm(m.leftArm, -1.31F - .16F * close, .39F - .16F * close, -.24F, hold);
        d.spinMul -= .68F * close;
        d.swayAdd += .09F * release - .16F * settle;
    }

    private static void receiveKiss(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress, contact = s.action.contact();
        float near = window(u, 0, contact, .56F, 1);
        float startle = pulse(u, .26F, .42F, .68F);
        float pause = window(u, contact, .52F, .84F, 1);
        // Three short steps, reversed on release. Keep one sole fixed through each swing.
        float travel = partnerReach(s.partnerDistance, .49F, 18);
        boolean middle = near > .25F && near < .75F;
        float offset = travel * (near <= .25F ? near : middle ? .5F - near : near - 1);
        float phase = middle ? (near - .25F) * 2 : near <= .25F ? near * 4 : (near - .75F) * 4;
        float lift = 5 * phase * (1 - phase);
        float angle = (float) Math.asin(offset / 12);
        var root = m.getRootPart();
        root.originZ -= travel * near;
        root.originY += 12 * (1 - MathHelper.cos(angle)) - 2 * Math.abs(MathHelper.sin(angle));
        m.rightLeg.pitch = angle;
        m.leftLeg.pitch = -angle;
        (middle ? m.rightLeg : m.leftLeg).originY -= lift;

        // Hold the startled gaze on the owner until BASHFUL takes over.
        m.head.originY -= .35F * startle + .25F * s.reunionHeight * near;
        m.head.pitch = mix(m.head.pitch, -.14F, Math.max(near, pause)) - .105F * startle;
        m.head.yaw = mix(m.head.yaw, 0, Math.max(near, pause));
        m.head.roll += .07F * near;
        m.body.pitch -= .065F * startle;
        m.rightArm.originY -= .86F * startle + .32F * pause;
        m.leftArm.originY -= .72F * startle + .22F * pause;
        blendArm(m.rightArm, -.33F - .43F * startle - .25F * pause, -.32F, .18F, env(u, .28F, .24F));
        blendArm(m.leftArm, -.21F - .35F * startle, .28F, -.25F, env(u, .34F, .32F));
        d.liftAdd += .18F * startle;
        d.swayAdd -= .08F * pause;
    }

    private static void gamesKiss(TetoEntityModel m, float u, float distance, Drill d) {
        float gather = pulse(u, 0, .105F, .25F);
        float first = window(u, .08F, .326F, .818F, 1);
        float second = window(u, .227F, .49F, .639F, .886F);
        float close = window(u, .28F, .492F, .613F, .825F);
        float release = pulse(u, .64F, .81F, 1);
        float shoulder = window(u, .115F, .417F, .692F, .939F);
        float waist = window(u, .229F, .483F, .641F, .87F);
        ModelPart root = m.getRootPart();
        partnerStep(m, partnerReach(distance, .692F, 19F), false, first, second);
        lean(root, -.034F * gather);
        tilt(root, .046F * gather - .026F * close + .038F * release);
        root.originY += .36F * gather - .71F * close + .24F * release;
        m.body.yaw += .112F * shoulder - .09F * close;
        m.body.pitch += .054F * close;
        m.head.originY -= .45F * close;
        m.head.pitch = mix(m.head.pitch + .14F * gather, -.235F, close) + .18F * release;
        m.head.roll += -.285F * close + .13F * release;
        m.head.yaw = mix(m.head.yaw, .063F, close) - .156F * release;
        m.rightArm.originZ -= 1.28F * shoulder;
        m.leftArm.originZ -= 1.09F * waist;
        blendArm(m.rightArm, -1.58F - .07F * close, -.16F, .25F + .19F * release, shoulder);
        blendArm(m.leftArm, -1.32F - .055F * close, .27F, -.18F, waist);
        d.swayAdd += .13F * gather - .16F * release;
        d.spinMul -= .55F * close;
        d.liftAdd -= .23F * close;
    }

    private static void makeUpHug(TetoEntityModel m, float u, float distance, Drill d) {
        float contact = TetoAction.MAKE_UP_HUG.contact();
        float open = pulse(u, 0, .095F, contact);
        float hands = window(u, 0, .155F, .87F, 1);
        float wrap = window(u, .094F, contact, .83F, .97F);
        float cheek = window(u, .18F, .34F, .73F, .89F);
        float squeeze = pulse(u, .19F, .34F, .53F) + .73F * pulse(u, .54F, .71F, .86F);
        float exhale = pulse(u, .31F, .51F, .69F);
        float rock = MathHelper.sin(PI * 3 * seg(u, contact, .83F)) * cheek;
        float release = pulse(u, .79F, .91F, 1);
        partnerStep(m, partnerReach(distance, .59F), false, window(u, .015F, .14F, .89F, 1),
                window(u, .083F, contact, .84F, .96F));
        tilt(m.getRootPart(), .041F * rock - .024F * cheek);
        m.body.yaw += .15F * wrap - .11F * squeeze;
        m.body.pitch += .08F * wrap + .04F * exhale;
        m.head.originX -= 1.36F * cheek;
        m.head.originY += .47F * exhale;
        m.head.yaw = mix(m.head.yaw, .38F + .17F * cheek - .07F * rock, wrap);
        m.head.pitch = mix(m.head.pitch, .09F + .12F * exhale, wrap) - .18F * release;
        m.head.roll += .28F * cheek + .05F * rock - .11F * release;
        m.leftArm.originZ -= 1.63F * wrap;
        m.rightArm.originZ -= 1.22F * wrap;
        m.leftArm.originY -= .64F * squeeze;
        m.rightArm.originY += .76F * exhale;
        blendArm(m.leftArm, -1.33F - .23F * wrap - .08F * squeeze, -.68F * open + .19F * wrap + .12F * squeeze, -.56F * open - .13F, hands);
        blendArm(m.rightArm, -1.22F - .13F * wrap + .08F * exhale, .59F * open - .16F * wrap - .15F * squeeze, .48F * open + .09F, hands);
        d.spinMul -= .68F * wrap;
        d.liftAdd -= .19F * exhale + .08F * squeeze;
        d.swayAdd += .12F * rock - .13F * release;
    }

    private static void makeUpKiss(TetoEntityModel m, float u, float distance, Drill d) {
        float contact = TetoAction.MAKE_UP_KISS.contact();
        float pause = pulse(u, 0, .064F, .134F);
        float close = window(u, .085F, contact, .815F, .925F);
        float rise = window(u, .112F, contact, .787F, .91F);
        float shoulder = window(u, .017F, .17F, .864F, 1);
        float waist = window(u, .064F, contact, .836F, .98F);
        float nestle = pulse(u, .22F, .42F, .61F);
        float drawIn = pulse(u, .46F, .66F, .815F);
        float breath = MathHelper.sin(4 * PI * seg(u, contact, .81F)) * close;
        float part = pulse(u, .81F, .927F, 1);
        partnerStep(m, partnerReach(distance, .692F), true, window(u, .032F, .15F, .888F, 1),
                window(u, .094F, contact, .818F, .958F));
        ModelPart root = m.getRootPart();
        lean(root, -.043F * pause);
        root.originY += .28F * pause - .67F * rise + .15F * nestle + .075F * breath;
        m.body.yaw -= .16F * shoulder - .09F * drawIn;
        m.body.pitch += .064F * close + .021F * breath;
        m.head.originY -= .48F * rise;
        m.head.originZ -= .25F * drawIn;
        m.head.pitch = mix(m.head.pitch + .16F * pause, -.24F - .046F * drawIn + .02F * breath, close) + .21F * part;
        m.head.yaw = mix(m.head.yaw, .12F - .08F * nestle, close) - .18F * part;
        m.head.roll += -.34F * close + .095F * nestle - .04F * drawIn + .16F * part;
        // The high hand finds the shoulder first and stays there as their faces part.
        m.rightArm.originZ -= 1.42F * shoulder;
        m.rightArm.originY -= .67F * nestle + .38F * drawIn;
        m.leftArm.originZ -= 1.15F * waist;
        m.leftArm.originY += .69F * waist - .47F * drawIn;
        blendArm(m.rightArm, -1.57F - .14F * nestle + .3F * part, .36F * pause - .22F * close - .12F * drawIn, .23F, shoulder);
        blendArm(m.leftArm, -1.32F - .19F * drawIn, .17F * close + .13F * drawIn, -.29F, waist);
        d.spinMul -= .62F * close;
        d.liftAdd -= .28F * rise - .15F * part;
        d.swayAdd += .13F * nestle - .16F * drawIn;
    }

    private static void longKiss(TetoEntityModel m, float u, float distance, Drill d) {
        // One measured step, rise onto the toes, settle against the shoulder, then let go last.
        float inhale = pulse(u, 0, .045F, .112F);
        float step = window(u, .022F, .151F, .864F, .991F);
        float hold = window(u, .056F, .165F, .8F, .945F);
        float hands = window(u, 0, .194F, .824F, 1);
        float rise = window(u, .073F, .19F, .787F, .92F);
        float settle = pulse(u, .19F, .42F, .62F);
        float squeeze = pulse(u, .42F, .635F, .816F);
        float smile = pulse(u, .808F, .913F, 1);
        float breath = MathHelper.sin((u - .15F) * 4 * PI) * hold;
        // A model pixel is 1/16 of the scaled body. Keep the front of the face clear of the near plane.
        float reach = partnerReach(distance, .692F);
        float closer = com.tetogotchi.client.AffectionOverlay.closeness(u)*smooth((distance-.55F)/.28F);
        float shift = Math.min(4.2F, Math.max(0, reach) * .55F);
        var root = m.getRootPart();
        lean(root, .123F * shift / 4.2F * hold - .031F * inhale);
        root.originZ -= (reach - shift) * step + .65F*closer;
        root.originY += .35F * inhale - .98F * rise + .24F * settle + .1F * breath;
        root.originX += .48F * step - .33F * squeeze;
        m.body.pitch += .078F * hold + .023F * breath;
        m.body.yaw += .18F * hands - .1F * squeeze;
        m.head.originZ -= .75F * shift / 4.2F * hold + .72F*closer;
        m.body.originZ -= .34F*closer;
        m.head.originY -= .33F * rise;
        m.head.pitch = mix(m.head.pitch, -.2F - .064F * squeeze + .024F * breath, hold) + .24F * smile;
        m.head.roll += .34F * hold - .13F * settle + .047F * squeeze - .17F * smile;
        m.head.yaw += -.136F * hold + .087F * settle + .33F * smile;
        m.leftLeg.originZ -= 1.45F * step;
        m.leftLeg.pitch -= .22F * pulse(u, .01F, .09F, .194F) + .095F * rise;
        m.rightLeg.originZ += 1.31F * step;
        m.rightLeg.pitch += .36F * rise - .098F * settle;
        m.rightLeg.originY -= .36F * rise;
        m.rightArm.originZ -= 1.46F * hands + .37F*closer;
        m.leftArm.originZ -= .97F * hands + .37F*closer;
        m.rightArm.originY -= .8F * squeeze;
        blendArm(m.rightArm, -1.55F - .19F * squeeze + .32F * smile, -.19F - .31F * squeeze, .32F, hands);
        blendArm(m.leftArm, -1.14F - .14F * settle, .42F + .14F * squeeze, -.34F, hands);
        d.spinMul -= .71F * hold;
        d.liftAdd -= .31F * rise - .14F * smile;
        d.swayAdd += .15F * settle - .12F * squeeze;
    }

    private static void kiss(TetoEntityModel m, float u, Drill d) {
        float w = env(u, 0.14F, 0.20F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float pullBack = kf(u, 0.0F, 0.0F, 0.10F, 0.7F, 0.24F, 1.0F, 0.34F, 0.0F, 1.0F, 0.0F);
        float leanIn = kf(u, 0.0F, 0.0F, 0.28F, 0.0F, 0.44F, 1.0F, 0.60F, 0.95F, 0.74F, 0.25F, 0.88F, 0.0F, 1.0F, 0.0F);
        float pop = kf(u, 0.0F, 0.0F, 0.26F, 0.0F, 0.42F, 1.0F, 0.60F, 0.9F, 0.78F, 0.0F, 1.0F, 0.0F);
        float shy = kf(u, 0.0F, 0.0F, 0.60F, 0.0F, 0.78F, 1.0F, 0.90F, 0.4F, 1.0F, 0.0F);
        lean(root, (0.14F * leanIn - 0.07F * pullBack) * w);
        m.body.pitch += (0.10F * leanIn + 0.03F * pullBack) * w;
        m.body.yaw += 0.05F * MathHelper.sin(u * PI * 3.0F) * w;
        m.body.roll += -0.05F * shy * w;
        m.head.pitch += (0.20F * leanIn - 0.08F * pullBack + 0.06F * shy) * w;
        m.head.roll += (0.24F * leanIn - 0.10F * shy) * w;
        float cheek = pulse(u, 0.58F, 0.81F, 0.99F);
        m.head.yaw -= 0.24F * cheek;
        blendArm(m.rightArm, -0.95F - cheek * 1.08F, 0.52F + cheek * 0.24F, -0.58F, w * 0.9F);
        blendArm(m.leftArm, -0.95F, -0.52F, 0.58F, w * 0.9F);
        m.rightLeg.pitch += 0.62F * pop * w;
        m.rightLeg.roll += 0.06F * pop * w;
        hop(root, 2.2F * pop * w);
        d.spinMul += (1.0F + 2.0F * pop) * w;
        d.spinRate += 0.04F * pop * w;
        d.liftAdd += -0.08F * pop * w;
        d.swayAdd += 0.10F * MathHelper.sin(u * PI * 4.0F) * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Hug: arms open wide, wrap around with pulsing squeezes, gentle rocking and a head nuzzle
    // ---------------------------------------------------------------------------------------------

    private static void hug(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.10F, 0.10F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        // The open pose holds while the wrap pose rises, so the arms morph in one smooth arc.
        float open = kf(u, 0.0F, 0.0F, 0.12F, 1.0F, 0.36F, 1.0F, 0.48F, 0.0F, 1.0F, 0.0F);
        float wrap = kf(u, 0.0F, 0.0F, 0.26F, 0.0F, 0.40F, 1.0F, 0.88F, 1.0F, 0.97F, 0.0F, 1.0F, 0.0F);
        float sum = Math.min(1.0F, open + wrap);
        float o = sum > 0.0001F ? open / (open + wrap) : 0.0F;
        float h = sum > 0.0001F ? wrap / (open + wrap) : 0.0F;
        float rockT = seg(u, 0.40F, 0.88F);
        float swayW = window(u, 0.38F, 0.46F, 0.82F, 0.90F);
        float rock = MathHelper.sin(rockT * PI * 4.5F) * swayW;
        float squeeze = MathHelper.sin(rockT * PI * 6.0F) * swayW;
        float hopShape = kf(u, 0.20F, 0.0F, 0.30F, 1.0F, 0.40F, 0.0F, 1.0F, 0.0F);

        hop(root, hopShape * 2.0F * w);
        tilt(root, 0.06F * rock * w);
        m.body.pitch += (-0.05F * open + 0.07F * wrap + 0.02F * MathHelper.sin(s.age * 0.14F) * wrap) * w;
        m.body.yaw += 0.07F * rock * w;
        m.body.roll += -0.03F * rock * w;
        m.head.pitch += (-0.10F * open + 0.07F * wrap + 0.03F * squeeze) * w;
        m.head.yaw += 0.06F * rock * w;
        m.head.roll += (0.05F * open + 0.16F * MathHelper.sin(rockT * PI * 2.0F + 0.8F) * swayW) * w;

        float pitchR = -1.32F * o + (-1.44F + 0.085F * squeeze) * h;
        float rollR = 0.88F * o + (-0.42F - 0.045F * squeeze) * h;
        float yawR = 0.04F * o + (0.34F + 0.075F * squeeze) * h;
        blendArm(m.rightArm, pitchR, yawR, rollR, sum * w);
        blendArm(m.leftArm, pitchR, -yawR, -rollR, sum * w);
        m.rightLeg.pitch += -0.06F * hopShape * w;
        m.leftLeg.pitch += -0.06F * hopShape * w;

        d.spinMul += 1.6F * w;
        d.liftAdd += -0.10F * sum * w;
        d.swayAdd += 0.12F * rock * w;
        d.spread += 0.05F * open * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Melt: flustered hands-on-cheeks meltdown with knocking knees, wobble, sink and recovery
    // ---------------------------------------------------------------------------------------------

    private static void melt(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.12F, 0.18F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float sink = kf(u, 0.0F, 0.0F, 0.18F, 0.85F, 0.42F, 1.0F, 0.70F, 0.92F, 0.90F, 0.10F, 1.0F, 0.0F);
        float wave = u * PI * 2.0F * 9.0F;
        float shake = MathHelper.sin(wave);
        float knock = Math.abs(shake);
        float wobble = MathHelper.sin(u * PI * 2.0F * 4.0F);

        root.originY += sink * 5.5F * w;
        squash(root, 0.08F * sink * w, 0.05F * sink * w);
        tilt(root, 0.05F * wobble * sink * w);
        m.body.pitch += (0.16F * sink + 0.03F * wobble + 0.02F * shake) * w;
        m.body.yaw += 0.13F * wobble * w;
        m.body.roll += 0.06F * wobble * w;
        m.head.pitch += (0.20F * sink + 0.05F * wobble) * w;
        m.head.roll += (0.26F * wobble + 0.10F * shake) * w;

        float shiver = 0.05F * shake;
        blendArm(m.rightArm, -1.78F + shiver, 0.56F, -0.66F, w);
        blendArm(m.leftArm, -1.78F - shiver, -0.56F, 0.66F, w);
        m.rightLeg.pitch += (-0.22F * sink + 0.05F * knock) * w;
        m.leftLeg.pitch += (-0.22F * sink + 0.05F * knock) * w;
        m.rightLeg.roll += (-0.13F * knock + 0.04F * sink) * w;
        m.leftLeg.roll += (0.13F * knock - 0.04F * sink) * w;

        d.spinMul -= 0.5F * sink * w;
        d.liftAdd += 0.18F * sink * w;
        d.spread += 0.10F * sink * w;
        d.swayAdd += 0.20F * shake * sink * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Hands to the heart, one little hop and open arms. Keep facing the player.
    // ---------------------------------------------------------------------------------------------

    private static void wedding(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.08F, 0.12F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float open = smooth(seg(u, 0.24F, 0.52F));
        float jump = window(u, 0.24F, 0.42F, 0.46F, 0.66F);
        float land = pulse(u, 0.60F, 0.69F, 0.82F);
        hop(root, 2.3F * jump);
        squash(root, 0.036F * land, 0.018F * land);
        float pitch = -1.42F - 0.92F * jump;
        float yaw = -0.62F + 1.03F * open;
        float roll = 0.26F + 0.36F * jump;
        blendArm(m.rightArm, pitch, yaw, roll, w);
        blendArm(m.leftArm, pitch, -yaw, -roll, w);
        m.head.roll += 0.11F * w;
        m.head.pitch += (0.12F - 0.18F * open) * w;
        m.leftLeg.pitch += 0.32F * jump;
        d.swayAdd += 0.08F * (jump - land);
        d.spread += 0.10F * jump;
    }

    // ---------------------------------------------------------------------------------------------
    // Rest: sits on the ground, hands on lap, breathes, periodically dozes off and startles awake
    // ---------------------------------------------------------------------------------------------

    private static void rest(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float age = s.age;
        float w = smooth(seg(u, 0.0F, 0.03F)) * smooth(seg(1.0F - u, 0.0F, 0.05F));
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float phase = (age % 110.0F) / 110.0F;
        float doze = kf(phase, 0.0F, 0.0F, 0.22F, 0.0F, 0.70F, 1.0F, 0.76F, 1.0F,
                0.80F, 0.30F, 0.85F, 0.55F, 0.91F, 0.10F, 1.0F, 0.0F);
        float jolt = pulse(phase, 0.74F, 0.80F, 0.86F);
        float breathe = MathHelper.sin(age * 0.10F);

        root.originY += 9.5F * w;
        tilt(root, -0.02F * w);
        m.rightLeg.pitch = mix(m.rightLeg.pitch, -1.42F + 0.04F * breathe, w);
        m.leftLeg.pitch = mix(m.leftLeg.pitch, -1.42F - 0.04F * breathe, w);
        m.rightLeg.roll = mix(m.rightLeg.roll, 0.16F, w);
        m.leftLeg.roll = mix(m.leftLeg.roll, -0.16F, w);
        m.rightLeg.yaw = mix(m.rightLeg.yaw, -0.08F, w);
        m.leftLeg.yaw = mix(m.leftLeg.yaw, 0.08F, w);
        blendArm(m.rightArm, -0.82F + 0.03F * breathe, 0.40F, -0.16F, w);
        blendArm(m.leftArm, -0.82F - 0.03F * breathe, -0.40F, 0.16F, w);
        m.body.pitch += (-0.05F + 0.025F * breathe + doze * 0.10F) * w;
        m.body.yaw += 0.03F * MathHelper.sin(age * 0.03F) * w;
        m.head.pitch += (0.10F + 0.03F * breathe + doze * 0.55F) * w;
        m.head.roll += doze * 0.20F * w;
        m.head.yaw += doze * 0.08F * w;
        root.originY += doze * 1.5F * w;
        hop(root, jolt * 1.8F * w);

        d.spinMul -= 0.85F * w;
        d.liftAdd += 0.18F * w - 0.22F * jolt * w;
        d.spread += 0.10F * w;
        d.swayAdd += 0.05F * doze * w + 0.12F * jolt * w;
        d.blur += 0.15F * jolt * w;
    }

    // ---------------------------------------------------------------------------------------------
    // Fold one arm over the other, turn away, then glance back before releasing.
    // ---------------------------------------------------------------------------------------------

    private static void angry(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        float u = s.actionProgress;
        float w = env(u, 0.10F, 0.14F);
        if (w <= 0.0F) {
            return;
        }
        ModelPart root = m.getRootPart();
        float brace = pulse(u, 0, .12F, .31F);
        float right = window(u, .03F, .32F, .8F, 1);
        float left = window(u, .11F, .39F, .74F, .96F);
        float turn = window(u, .18F, .45F, .77F, .99F);
        float squeeze = pulse(u, .34F, .52F, .79F);
        float sigh = pulse(u, .54F, .7F, .93F);
        root.originX -= .69F * right;
        root.yaw -= .18F * turn;
        m.body.pitch += .11F * brace + .055F * squeeze;
        m.body.roll -= .045F * right;
        // Opposite shoulders, two depths: the second sleeve passes in front of the first.
        m.rightArm.originZ -= 2.65F * right;
        m.leftArm.originZ -= 4.25F * left;
        m.rightArm.originY += (1.6F - .68F * squeeze) * right;
        m.leftArm.originY += (2.42F - .8F * squeeze) * left;
        blendArm(m.rightArm, -1.66F, -1.31F * right, -.09F, right);
        blendArm(m.leftArm, -1.73F, 1.4F * left, .08F, left);
        m.head.yaw = mix(m.head.yaw, -.79F + .09F * sigh, turn);
        m.head.pitch = mix(m.head.pitch + .13F * brace, -.39F + .07F * sigh, turn);
        m.head.roll += .11F * turn;
        m.rightLeg.roll -= .065F * right;
        m.leftLeg.pitch += .15F * right;
        m.leftLeg.yaw -= .21F * turn;
        d.liftAdd -= .23F * squeeze;
        d.swayAdd += .25F * pulse(u, .22F, .44F, .68F) - .12F * sigh;
    }

    // ---------------------------------------------------------------------------------------------
    // Drill twintails: base idle spin, walk follow-through and whichever modifiers the clip added
    // ---------------------------------------------------------------------------------------------

    private static void drills(TetoEntityModel m, TetoEntityRenderState s, Drill d) {
        m.leftDrill.visible = m.rightDrill.visible = !s.pink || s.boosting;
        if (!m.leftDrill.visible) return;
        float age = s.age;
        float cycle = s.limbSwingAnimationProgress * 0.6662F;
        float walk = MathHelper.cos(cycle) * Math.min(s.limbSwingAmplitude, 1.0F);
        float gait = s.idleAnimation.isRunning() || s.walkAnimation.isRunning() ? 1.0F : 0.35F;
        float lift = 0.10F + Math.abs(walk) * 0.06F * gait + d.liftAdd;
        float sway = (MathHelper.sin(age * 0.065F) * 0.055F + walk * 0.10F * gait) * d.swayMul + d.swayAdd;
        // Keep clip modulation bounded: multiplying a changing rate by lifetime causes large jumps.
        float spin = age * 0.035F + (d.spinMul - 1.0F) * 0.26F + d.spinRate * 4.0F;
        float blur = d.blur * 0.045F * MathHelper.sin(age * 2.3F);
        m.leftDrill.setAngles(lift + blur, spin, -0.16F + sway - d.spread + blur * 0.6F);
        m.rightDrill.setAngles(lift - blur, -spin * 0.88F, 0.16F - sway + d.spread - blur * 0.6F);
    }
}
