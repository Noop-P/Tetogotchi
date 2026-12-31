package com.tetogotchi.client.render;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.client.SkateControls;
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

import static com.tetogotchi.client.render.ReunionKiss.*;
import static com.tetogotchi.client.render.TetoPoseAnimator.*;

/** A camera-frame sample shared by the local player's skin, equipment and hands. */
public record ReunionPartner(int id, float t, float distance, float height, float facing, float view) {
    private static ReunionPartner current;

    public static ReunionPartner update(Entity focus, boolean thirdPerson, float delta) {
        current = null;
        var client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || focus != client.player
                || !(client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet)
                || pet.visualAction() != TetoAction.REUNION_KISS || pet.actionTicks() <= 0 || pet.actionTotalTicks() != TICKS
                || !pet.isOwner(client.player) || !pet.isAlive() || !focus.isAlive() || focus.isSpectator()
                || focus.hasVehicle() || client.player.isSleeping() || SkateControls.gliding()) return null;
        var toPet = pet.getLerpedPos(delta).subtract(focus.getLerpedPos(delta));
        if (toPet.lengthSquared() > 2.56) return null;
        float yaw = (float) Math.toDegrees(Math.atan2(-toPet.x, toPet.z));
        float away = Math.abs(MathHelper.wrapDegrees(yaw - focus.getYaw(delta)));
        float view = thirdPerson ? 0 : smooth((70 - away) / 45) * smooth((65 - Math.abs(focus.getPitch(delta))) / 40);
        current = new ReunionPartner(focus.getId(), TICKS - pet.actionTicks() + delta, (float) toPet.horizontalLength(),
                ReunionKiss.height(client.player, -toPet.y), yaw, view);
        return view > 0 ? current : null;
    }

    public static ReunionPartner forModel(PlayerEntityRenderState state) {
        return current != null && current.id == state.id && !(state instanceof TetoEntityRenderState) ? current : null;
    }

    public static ReunionPartner hands(Entity player) {
        return current != null && current.id == player.getId() && current.view > 0 ? current : null;
    }

    public void orient(PlayerEntityRenderState s) {
        float w = window(t, 0, 14, 84, TICKS);
        s.bodyYaw = MathHelper.lerpAngleDegrees(w, s.bodyYaw, facing);
        s.relativeHeadYaw *= 1 - w;
        s.pitch *= 1 - w;
        s.limbSwingAmplitude *= 1 - w;
        s.handSwingProgress *= 1 - w;
    }

    private float approach() { return window(t, 5, CONTACT, 69, 85); }
    private float giveSpace() { return window(t, 29, 43, 69, 83); }

    public void pose(BipedEntityModel<?> m) {
        float lead = pulse(t, 0, 8, 20);
        float near = approach();
        float soften = giveSpace();
        float release = pulse(t, 70, 81, 98);
        float high = window(t, 3, 21, 74, 98);
        float low = window(t, 9, 25, 68, 93);
        float reply = pulse(t, 55, 66, 76);
        partnerStep(m, playerTravel(travel(distance)), true, window(t, 1, 15, 81, TICKS),
                window(t, 8, CONTACT, 70, 90));
        matchHeight(m, height, near);
        var root = m.getRootPart();
        lean(root, -.055F * soften + .023F * release);
        tilt(root, -.047F * lead + .016F * near - .032F * release);
        root.originY += .44F * lead + .12F * near + .21F * release;
        m.body.yaw += .15F * lead - .12F * near + .08F * soften;
        m.body.pitch += .071F * near - .04F * soften;
        m.head.pitch += .085F * lead + (.062F - root.pitch) * near + .08F * release;
        m.head.yaw -= .034F * near;
        m.head.roll += .22F * near - .055F * soften + .067F * reply - .07F * release;
        m.rightLeg.yaw -= .15F * high;
        m.leftLeg.roll -= .08F * lead;
        m.rightArm.originY -= .46F * high + .28F * reply;
        m.rightArm.originZ += .57F * high;
        m.leftArm.originY += .54F * low;
        blendArm(m.rightArm, -1.55F - .09F * near + .14F * soften - .12F * reply, -.14F, .29F, high);
        blendArm(m.leftArm, -1.13F - .14F * near + .16F * soften - .085F * reply, .17F, -.24F, low);
    }

    // Camera-local offsets only; no change to the entity position or the player's aim.
    public float pitch() { return view * (1.6F * approach() - .72F * giveSpace() + .63F * pulse(t, 71, 78, 91)); }
    public float surge() { return view * (.088F * approach() - .036F * giveSpace()); }
    public float lift() { return -.024F * approach() * view; }
    public float side() { return .016F * approach() * view; }

    public void hand(MatrixStack matrices, Arm arm, Arm main) {
        float sign = arm == Arm.RIGHT ? 1 : -1;
        float raise = view * (arm == Arm.RIGHT ? window(t, 4, 22, 74, 97) : window(t, 9, 27, 69, 93));
        float reach = raise * (1 - .24F * giveSpace() + .15F * pulse(t, 57, 65, 75));
        float lower = arm == main ? 0 : .48F * (1 - raise);
        matrices.translate(-sign * .079F * reach, .127F * reach - lower, -.076F * reach);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(sign * 6 * reach));
    }
}
