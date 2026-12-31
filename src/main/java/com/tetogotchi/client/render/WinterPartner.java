package com.tetogotchi.client.render;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.client.SkateControls;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoAction;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Arm;
import net.minecraft.util.math.RotationAxis;
import com.tetogotchi.entity.WinterGames;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;

public final class WinterPartner {
    private WinterPartner() {}
    private static TetoEntity companion(MinecraftClient client) {
        if (client == null || client.world == null || client.player == null) return null;
        return client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet
                && pet.isOwner(client.player) && pet.isAlive() ? pet : null;
    }

    public static boolean paired(PlayerEntityRenderState state) {
        var client=MinecraftClient.getInstance();
        var pet=companion(client);
        return pet!=null && client.player.getId()==state.id && WinterGames.paired(pet);
    }

    public static void pose(BipedEntityModel<?> model, PlayerEntityRenderState state) {
        var client = MinecraftClient.getInstance();
        if (state instanceof TetoEntityRenderState || client == null || client.player == null) return;
        boolean boots=state.equippedFeetStack.isOf(com.tetogotchi.registry.TetogotchiItems.ICE_SKATES);
        if (client.player.getId()!=state.id) {
            if(boots) model.getRootPart().originY-=2.26F;
            return;
        }
        if (SkateControls.gliding()) {
            WinterActivityPose.glide(model,(state.age%24)/24F,false,true);
            float spin=SkateControls.spin(state.age%1);
            if (spin>0) {
                float gather=MathHelper.sin(spin*MathHelper.RADIANS_PER_DEGREE*.5F);
                model.leftArm.roll+=.74F*gather;
                model.rightArm.roll-=.74F*gather;
                model.leftLeg.pitch+=.84F*gather;
                model.leftLeg.originY-=1.7F*gather;
            }
            return;
        }
        var pet = companion(client);
        if (boots && (pet==null || !WinterGames.paired(pet))) model.getRootPart().originY-=2.26F;
        if (pet == null) return;
        var scene = treatment(client.player,state.age%1);
        if (scene != null) {
            scene.pose(model);
            return;
        }
        if (WinterGames.snowballFight(pet)) {
            float t = (pet.getEntityWorld().getTime() - WinterGames.slipped(pet) + state.age % 1) / 34F;
            if (t >= 0 && t < 1) WinterActivityPose.tumble(model, t);
        } else if (WinterGames.paired(pet)) {
            WinterActivityPose.glide(model, (32 - pet.actionTicks() + state.age % 1) / 32F, true, true);
        }
    }

    public static void orient(PlayerEntityRenderState state, float delta) {
        var client=MinecraftClient.getInstance();
        var pet=companion(client);
        if (pet==null || state.id!=client.player.getId()) return;
        var scene=treatment(client.player,delta);
        if (scene==null) return;
        float weight=scene.look();
        if (weight==0) return;
        var dir=pet.fireworkPad().subtract(client.player.getLerpedPos(delta));
        float face=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
        float body=scene.action==TetoAction.BURN_RETURN ? pet.fireworkYaw() : face;
        state.bodyYaw=MathHelper.lerpAngleDegrees(weight,state.bodyYaw,body);
        state.relativeHeadYaw=MathHelper.lerpAngleDegrees(weight,state.relativeHeadYaw,MathHelper.wrapDegrees(face-body));
        state.pitch=MathHelper.lerp(weight,state.pitch,scene.action==TetoAction.BURN_REST?9F:16F);
        state.handSwingProgress*=1-weight;
        state.limbSwingAmplitude*=1-weight;
    }

    /** Bring both glove centres to the midpoint between the two interpolated shoulders. */
    static void grip(BipedEntityModel<?> m, net.minecraft.util.math.Vec3d delta, float yaw, int side, float u, boolean pet) {
        double angle = Math.toRadians(yaw);
        float x = (float)(delta.x*Math.cos(angle)+delta.z*Math.sin(angle));
        float z = (float)(delta.x*Math.sin(angle)-delta.z*Math.cos(angle));
        if (x*side<.52F || x*side>1.48F || Math.abs(z)>.82F) return;
        float w = TetoPoseAnimator.window(u,0,.13F,.89F,1);
        var arm = side>0 ? m.leftArm : m.rightArm;
        float unit = pet ? FireworkPose.UNIT : 16;
        float reach = pet ? 9.4F : 9.75F;
        float dx = x*unit*.5F-arm.originX;
        float dz = (z*.5F-.1F)*unit-arm.originZ;
        float pitch = (float)Math.asin(MathHelper.clamp(dz/reach,-.85F,.85F));
        float roll = -(float)Math.asin(MathHelper.clamp(dx/(reach*MathHelper.cos(pitch)),-.9F,.9F));
        TetoPoseAnimator.blendArm(arm,pitch,0,roll,w);
        float height = (pet ? 1.40625F : 1.5F)-.79F-(float)delta.y*.5F;
        arm.originY += (height*unit - arm.originY - reach*MathHelper.cos(pitch)*MathHelper.cos(roll))*w;
    }

    public static Treatment treatment(Entity player, float delta) {
        var client = MinecraftClient.getInstance();
        if (client==null || player!=client.player || !player.isAlive() || player.hasVehicle() || player.isSneaking()) return null;
        var pet = companion(client);
        if (pet == null || pet.squaredDistanceTo(player)>4 || pet.actionTicks()<=0 || pet.actionTotalTicks()<=0) return null;
        return switch (pet.visualAction()) {
            case BURN_WASH, BURN_WRAP, BURN_REST, BURN_RISE, BURN_RETURN, BURN_WATCH, BURN_CHEER, FIREWORK_KISS ->
                    new Treatment(pet.visualAction(), (pet.actionTotalTicks()-pet.actionTicks()+delta)/pet.actionTotalTicks(),
                            pet.burnHand().side,pet.fireworkScene());
            default -> null;
        };
    }

    public record Treatment(TetoAction action, float u, int side, boolean seated) {
        public float look() {
            if (!seated) return 0;
            return switch(action) {
                case BURN_WRAP -> TetoPoseAnimator.smooth((u-.68F)/.32F);
                case BURN_REST -> 1;
                case BURN_RISE -> 1-TetoPoseAnimator.smooth(u);
                case BURN_RETURN -> TetoPoseAnimator.window(u,0,.14F,.86F,1);
                default -> 0;
            };
        }
        private float sit() {
            if (!seated) return 0;
            return switch (action) {
                case BURN_WASH -> TetoPoseAnimator.smooth(u/.25F);
                case BURN_WRAP, BURN_REST -> 1;
                case BURN_RISE -> 1-TetoPoseAnimator.smooth(u);
                default -> 0;
            };
        }
        private float reach() {
            return switch (action) {
                case BURN_WASH, BURN_WRAP -> TetoPoseAnimator.window(u,0,.24F,.76F,1);
                case BURN_WATCH -> TetoPoseAnimator.window(u,0,.18F,.28F,.52F);
                case BURN_CHEER, FIREWORK_KISS -> TetoPoseAnimator.window(u,0,.21F,.71F,1);
                default -> 0;
            };
        }
        private float turn() { return action==TetoAction.BURN_WRAP ? u*12.56637F : 0; }
        private float hop() { return action==TetoAction.BURN_CHEER ? TetoPoseAnimator.pulse(u,.11F,.25F,.42F)
                +.62F*TetoPoseAnimator.pulse(u,.4F,.56F,.72F) : 0; }

        void pose(BipedEntityModel<?> m) {
            if (action==TetoAction.BURN_RETURN) {
                var client=MinecraftClient.getInstance();
                var pet=companion(client);
                if (pet==null) return;
                float stride=MathHelper.sin(u*12.56637F);
                m.leftLeg.pitch=-.45F*stride;
                m.rightLeg.pitch=.45F*stride;
                m.body.yaw=.065F*stride;
                m.getRootPart().originY-=.44F*Math.abs(stride);
                grip(m,pet.getEntityPos().subtract(client.player.getEntityPos()),pet.fireworkYaw(),side,u,false);
                return;
            }
            float weight = reach(), down = sit(), high = hop();
            FireworkPose.seat(m, down);
            m.getRootPart().originY -= 4.1F*high;
            m.body.pitch += .09F*down + .13F*weight;
            m.head.pitch += .16F*down - .62F*high;
            m.head.roll += action==TetoAction.FIREWORK_KISS ? .21F*weight : side*.085F*weight;
            m.leftLeg.pitch += .47F*high;
            m.rightLeg.pitch -= .3F*high;
            m.leftArm.pitch -= .74F*down;
            m.rightArm.pitch -= .74F*down;
            boolean cheer = action==TetoAction.BURN_CHEER;
            var moving = side>0 ? m.rightArm : m.leftArm;
            var other = side>0 ? m.leftArm : m.rightArm;
            float wrap = action==TetoAction.BURN_WRAP ? 1 : 0;
            TetoPoseAnimator.blendArm(moving,cheer ? -2.67F : -1.27F+.24F*wrap*MathHelper.sin(turn()),
                    -side*.32F,side*(.16F+.32F*wrap*MathHelper.cos(turn())),weight);
            TetoPoseAnimator.blendArm(other,cheer ? -2.47F : -1.12F,side*.52F,-side*.25F,weight);
            moving.originZ -= 1.5F*weight;
            if (action==TetoAction.BURN_WASH) moving.roll += side*.7F*weight;
            if (action==TetoAction.BURN_WATCH) {
                m.getRootPart().originY += 3.1F*weight;
                m.rightLeg.pitch += .82F*weight;
                m.leftLeg.pitch -= .82F*weight;
            }
        }

        public void hand(MatrixStack matrices, Arm arm) {
            float sign = arm==Arm.RIGHT ? 1 : -1;
            if (action==TetoAction.BURN_RETURN) {
                if (sign==-side) matrices.translate(sign*.07F*look(),.12F*look(),-.26F*look());
                else matrices.translate(0,0,.23F*look());
                return;
            }
            float wrap = action==TetoAction.BURN_WRAP && sign==side ? 1 : 0;
            float w = reach();
            matrices.translate((-sign*.16F+.085F*wrap*MathHelper.cos(turn()))*w,
                    (.08F+.093F*wrap*MathHelper.sin(turn())+(action==TetoAction.BURN_CHEER?.31F:0))*w-.04F*sit(),-.22F*w);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(sign*w*(action==TetoAction.BURN_WASH && sign==side ? 42 : 14)));
        }
    }

    public static float camera(Entity focus, float delta) {
        var client = MinecraftClient.getInstance();
        if (client == null || focus != client.player) return 0;
        if (SkateControls.gliding()) return .018F*MathHelper.sin((focus.age+delta)*.523599F);
        var pet = companion(client);
        if (pet == null) return 0;
        var scene = treatment(focus,delta);
        if (scene != null) return -.59F*scene.sit()+.21F*scene.hop();
        if (WinterGames.snowballFight(pet)) {
            float u = (pet.getEntityWorld().getTime() - WinterGames.slipped(pet) + delta) / 34F;
            return -.57F * TetoPoseAnimator.window(u, .06F, .34F, .60F, .99F);
        }
        if (WinterGames.paired(pet)) return .018F * MathHelper.sin((32 - pet.actionTicks() + delta) * .392699F);
        return 0;
    }
}
