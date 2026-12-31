package com.tetogotchi.client.render;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Last visible mouth transform, after the pose and its transition have been evaluated. */
public record BreathPose(int id, float age, Vec3d mouth, Vec3d forward) {
    private static BreathPose sample;
    private static Vec3d spark;
    private static int sparkSide;

    public static int phase(int age, int id, boolean coatLent) {
        return Math.floorMod(age + id, coatLent ? 31 : 57);
    }

    static void begin(TetoEntityRenderState state, MatrixStack matrices) {
        state.viewToEntity = null;
        if (state.invisible || state.breathId != ClientTetoState.companionEntityId() || state.sleepAnimation.isRunning()
                || state.action.isKissing()) return;
        boolean flash = state.action == com.tetogotchi.entity.TetoAction.BURN_FLINCH && state.actionProgress < .15F;
        if (!flash && phase((int) state.age + 2, state.breathId, state.coatLent) > 9) return;
        // Remove only the incoming view transform. The feature will see the actual
        // LivingEntityRenderer transforms, including shaking, scale and body yaw.
        state.viewToEntity = new Matrix4f(matrices.peek().getPositionMatrix()).invert();
    }

    static void capture(TetoEntityModel model, TetoEntityRenderState state, MatrixStack stack) {
        if (state.viewToEntity == null) return;
        var origin = new Vec3d(state.x, state.y, state.z);
        if (state.positionOffset != null) origin = origin.add(state.positionOffset);
        sample = measure(model, stack, state.viewToEntity, origin, state.breathId, state.age);
        spark = null;
        if (state.action == com.tetogotchi.entity.TetoAction.BURN_FLINCH && state.actionProgress < .15F) {
            sparkSide = state.burnHand.side;
            stack.push();
            model.getRootPart().applyTransform(stack);
            (sparkSide>0 ? model.leftArm : model.rightArm).applyTransform(stack);
            var point = state.viewToEntity.mul(stack.peek().getPositionMatrix(),new Matrix4f())
                    .transformPosition(sparkSide*.75F/16,10.34F/16,-2.53F/16,new Vector3f());
            stack.pop();
            spark = origin.add(point.x,point.y,point.z);
        }
    }

    public static Vec3d spark(TetoEntity pet) {
        return latest(pet)!=null && sparkSide==pet.burnHand().side && sparkSide!=0 ? spark : null;
    }

    static BreathPose measure(TetoEntityModel model, MatrixStack stack, Matrix4fc viewToEntity, Vec3d origin, int id, float age) {
        stack.push();
        model.getRootPart().applyTransform(stack);
        model.head.applyTransform(stack);
        model.mouth.applyTransform(stack);
        var pose = viewToEntity.mul(stack.peek().getPositionMatrix(), new Matrix4f());
        stack.pop();
        var p = pose.getTranslation(new Vector3f());
        var d = pose.transformDirection(new Vector3f(0, 0, -1)).normalize();
        return new BreathPose(id, age, origin.add(p.x, p.y, p.z), new Vec3d(d.x, d.y, d.z));
    }

    public static BreathPose latest(TetoEntity pet) {
        return sample != null && sample.id == pet.getId() && Math.abs(pet.age - sample.age) <= 2
                && pet.getEntityPos().squaredDistanceTo(sample.mouth) < 6.25 ? sample : null;
    }
}
