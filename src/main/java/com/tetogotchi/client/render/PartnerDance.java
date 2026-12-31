package com.tetogotchi.client.render;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import static com.tetogotchi.client.render.TetoPoseAnimator.*;

/** One sample per camera update for the local owner's hands, armor and body. */
public final class PartnerDance {
    private PartnerDance() {}

    private static Entity dancer;
    private static int partnerId;
    private static float began, lastAge, previousFacing, baseYaw, viewYaw, viewPitch, side, lift;
    private static float release, endYaw, endPitch, endSide, endLift;
    private static boolean returning, firstPerson;
    private static Beat beat;
    private static float weight, facing, reach;

    record Beat(float sway, float rise, float stride, float turn, float twist, float arm, float hold) {}

    static Beat sample(TetoAction style, float progress) {
        float t = progress * (float)(2 * Math.PI);
        float sway = MathHelper.sin(t), step = MathHelper.sin(t * 2);
        return switch (style) {
            case WALTZ -> new Beat(sway, .46F * (1 + step), .29F * step, 0, -.18F * sway, -1.47F - .11F * step, -1.26F);
            case QUICK_STEP -> new Beat(.8F * sway, 1.08F * step * step, .48F * step, 0, .24F * sway,
                    -1.13F - .30F * sway, -1.27F + .22F * sway);
            case SLOW_SWAY -> new Beat(sway, .15F * sway * sway, .092F * sway, 0, -.11F * sway, -1.39F, -1.53F);
            case DANCE_KISS -> {
                float close = window(progress, .09F, .43F, .68F, .94F);
                float lower = smooth((progress - .76F) / .24F);
                yield new Beat(.24F * sway, .32F * close, .12F * sway, 0, .09F * close,
                        -1.49F - .12F * close + .92F * lower, -1.31F - .18F * close + .71F * lower);
            }
            case UNDERARM_TURN -> {
                float arc = pulse(progress, .08F, .51F, .92F);
                yield new Beat(.47F * sway, .48F * arc, .19F * step, arc, -.34F * sway, -1.45F - 1.13F * arc, -1.31F + .74F * arc);
            }
            default -> throw new IllegalArgumentException(style.name());
        };
    }

    public static void reset() {
        dancer = null;
        beat = null;
        returning = firstPerson = false;
        viewYaw = viewPitch = side = lift = weight = 0;
    }

    public static boolean update(Entity focus, boolean thirdPerson, float delta) {
        var client = MinecraftClient.getInstance();
        if (focus != client.player || client.world == null || !focus.isAlive() || focus.isSpectator()
                || focus.hasVehicle() || client.player.isSleeping() || !client.isInSingleplayer()) {
            if (dancer != null) reset();
            return false;
        }
        float age = focus.age + delta;
        if (dancer != null && (focus != dancer || age < lastAge - 1 || age > lastAge + 6)) reset();
        int id = ClientTetoState.companionEntityId();
        if (id < 0 || !(client.world.getEntityById(id) instanceof TetoEntity pet) || !pet.isOwner(client.player)
                || !pet.isAlive() || !pet.visualAction().isPairDance() || pet.actionTicks() <= 0
                || pet.actionTotalTicks() <= 0 || pet.squaredDistanceTo(focus) > 6.25) return release(age, thirdPerson);
        var toPet = pet.getLerpedPos(delta).subtract(focus.getLerpedPos(delta));
        float yaw = (float)Math.toDegrees(Math.atan2(-toPet.x, toPet.z));
        if (dancer == null || id != partnerId || returning) {
            reset();
            dancer = focus;
            partnerId = id;
            began = lastAge = age;
        }
        float dt = MathHelper.clamp(age - lastAge, 0, 2);
        lastAge = age;
        facing = yaw;
        reach = MathHelper.clamp((float)toPet.horizontalLength() - 1.05F, -.31F, .42F);
        weight = smooth((age - began) / 8);
        float phase = (pet.actionTotalTicks() - pet.actionTicks() + delta) / pet.actionTotalTicks();
        beat = sample(pet.visualAction(), phase);
        if (thirdPerson) {
            firstPerson = false;
            viewYaw = viewPitch = side = lift = 0;
            return false;
        }
        if (!firstPerson) {
            firstPerson = true;
            previousFacing = yaw;
            baseYaw = MathHelper.wrapDegrees(yaw - focus.getYaw());
        }
        // Only add partner motion. Mouse input stays in the vanilla view.
        baseYaw = MathHelper.wrapDegrees(baseYaw + MathHelper.wrapDegrees(yaw - previousFacing));
        previousFacing = yaw;
        float arc = MathHelper.wrapDegrees(baseYaw + beat.twist * 6 - viewYaw);
        viewYaw = MathHelper.wrapDegrees(viewYaw + MathHelper.clamp(arc * (1 - (float)Math.pow(.32, dt)), -12 * dt, 12 * dt));
        viewPitch = weight * (2.3F - beat.turn * 6 - beat.rise * 2.1F + .8F * beat.sway);
        side = .051F * beat.sway * weight;
        lift = .046F * beat.rise * weight;
        return true;
    }

    private static boolean release(float age, boolean thirdPerson) {
        if (dancer == null) return false;
        if (!returning) {
            returning = true;
            release = age;
            endYaw = MathHelper.wrapDegrees(viewYaw);
            endPitch = viewPitch;
            endSide = side;
            endLift = lift;
        }
        lastAge = age;
        if (age - release >= 12) { reset(); return false; }
        float fade = 1 - smooth((age - release) / 12);
        weight = (1 - smooth((age - release) / 6)) * smooth((release - began) / 8);
        viewYaw = endYaw * fade;
        viewPitch = endPitch * fade;
        side = endSide * fade;
        lift = endLift * fade;
        return !thirdPerson && firstPerson;
    }

    public static float yaw() { return viewYaw; }
    public static float pitch() { return viewPitch; }
    public static float side() { return side; }
    public static float lift() { return lift; }

    private static boolean applies(PlayerEntityRenderState state) {
        return dancer != null && dancer.getId() == state.id && !(state instanceof TetoEntityRenderState) && weight > 0;
    }

    public static void orient(PlayerEntityRenderState state) {
        if (!applies(state)) return;
        state.bodyYaw = MathHelper.lerpAngleDegrees(weight, state.bodyYaw, facing);
        state.relativeHeadYaw = mix(state.relativeHeadYaw, -beat.twist * 23, weight);
        state.pitch = mix(state.pitch, 5 - beat.turn * 13, weight);
        state.limbSwingAmplitude *= 1 - weight;
        state.handSwingProgress *= 1 - weight;
    }

    public static void pose(BipedEntityModel<?> model, PlayerEntityRenderState state) {
        if (applies(state)) pose(model, beat, reach, weight);
    }

    static void pose(BipedEntityModel<?> model, Beat b, float reach, float w) {
        var root = model.getRootPart();
        root.originY -= b.rise * w;
        tilt(root, -.066F * b.sway * w);
        lean(root, (.044F + .047F * reach) * w);
        model.body.yaw += b.twist * w;
        model.head.roll += (.046F * b.sway - .08F * b.turn) * w;
        model.leftLeg.pitch = mix(model.leftLeg.pitch, -b.stride, w);
        model.rightLeg.pitch = mix(model.rightLeg.pitch, b.stride, w);
        model.rightLeg.originY -= Math.max(0, b.stride) * 1.44F * w;
        model.leftLeg.originY += Math.min(0, b.stride) * 1.44F * w;
        model.leftLeg.roll += .069F * b.sway * w;
        model.rightLeg.roll += .054F * b.sway * w;
        model.leftArm.originZ -= (1 + reach * 5 + b.turn * 1.7F) * w;
        model.rightArm.originZ -= (1 + reach * 4 - b.turn) * w;
        blendArm(model.leftArm, b.arm, .21F + .24F * b.turn, -.33F + .135F * b.sway, w);
        blendArm(model.rightArm, b.hold, -.39F + .28F * b.turn, .22F + .15F * b.turn, w);
    }

    public static boolean hands(Entity player) {
        return player == dancer && weight > 0 && firstPerson;
    }

    public static void hand(MatrixStack matrices, Arm arm) {
        float sign = arm == Arm.RIGHT ? 1 : -1;
        float raised = arm == Arm.LEFT ? beat.turn : 0;
        matrices.translate((-sign * .105F - beat.sway * .047F) * weight,
                (.13F + .042F * beat.rise + .32F * raised) * weight, (-.135F + .07F * reach) * weight);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(sign * (7 + 12 * raised + beat.sway * 3) * weight));
    }
}
