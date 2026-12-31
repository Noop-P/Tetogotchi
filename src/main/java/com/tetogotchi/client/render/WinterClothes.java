package com.tetogotchi.client.render;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.entity.TetoFireworks;
import net.minecraft.client.model.*;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Identifier;

/** Separate winter layers follow the posed joints, preserving the original skins and expressions. */
final class WinterClothes extends FeatureRenderer<TetoEntityRenderState, TetoEntityModel> {
    private static final Identifier KNIT = Tetogotchi.id("textures/entity/winter_knit.png");
    private final ModelPart cap, coat, right, left, blanket, scarf;
    private final ModelPart rack, rocket, lighter, fuse, ember;
    private final ModelPart layers;

    static ModelPart layers() {
        var data = new ModelData();
        var root = data.getRoot();
        // Small tilted brim on the crown; the tapered tip hangs in front of the left drill.
        var hat = root.addChild("cap", ModelPartBuilder.create()
                .uv(0,1).cuboid(-2.85F,-2.26F,-2.92F,5.7F,2.1F,5.84F)
                .uv(0,18).cuboid(-3.18F,-.91F,-3.27F,6.36F,1.47F,6.54F)
                .uv(37,0).cuboid(-1.85F,-3.14F,-2.48F,4.84F,1.19F,4.68F),
                ModelTransform.of(.44F,-8.4F,-.86F,-.018F,0,.09F));
        var fold = hat.addChild("fold", ModelPartBuilder.create()
                .uv(0,0).cuboid(-.88F,-.73F,-1.58F,4.29F,2.16F,3.16F),
                ModelTransform.of(1.55F,-2.7F,-.72F,0,.44F,.16F));
        var tail = fold.addChild("tail", ModelPartBuilder.create()
                .uv(39,0).cuboid(-.94F,-.8F,-1.24F,2.21F,2.86F,2.48F)
                .uv(16,0).cuboid(-.38F,1.78F,-.82F,1.4F,1.64F,1.64F),
                ModelTransform.of(3F,.33F,-.3F,-.2F,0,-.44F));
        tail.addChild("pom", ModelPartBuilder.create()
                .uv(44,18).cuboid(-.97F,-.97F,-.97F,1.94F,1.94F,1.94F)
                .uv(54,18).cuboid(-.67F,-1.16F,-.68F,1.34F,2.32F,1.36F),
                ModelTransform.origin(.38F,4.12F,-.06F));
        // A continuous lining under the quilting also covers the sides when the arms lift.
        var shell = ModelPartBuilder.create().uv(64,0).cuboid(-4.46F,-.18F,1.7F,8.92F,12.48F,1.02F);
        for (int i = 0; i < 4; i++) shell.uv(64,16).cuboid(-4.55F,i*3F,2.12F,9.1F,2.8F,1.13F);
        shell.uv(64,36).cuboid(-4.49F,11.79F,1.91F,8.98F,.7F,1.01F);
        for (int side : new int[]{-1, 1}) {
            float panel = side * 3.24F;
            float seam = side * 4.21F;
            shell.mirrored(side < 0)
                    .uv(64,0).cuboid(panel-1.21F,-.16F,-2.92F,2.42F,12.44F,1.12F)
                    .uv(64,40).cuboid(seam-.28F,-.14F,-2.59F,.56F,12.45F,5.11F);
            for (int i = 0; i < 4; i++) {
                float y = i * 3F;
                shell.uv(64,16).cuboid(panel-1.31F,y,-3.56F,2.62F,2.8F,1.32F)
                        .uv(64,24).cuboid(side*4.37F-.33F,y+.02F,-3.07F,.66F,2.76F,6.04F);
            }
            // Mirrored tape and teeth leave the middle three pixels of the skin visible.
            shell.uv(64,36).cuboid(panel-1.23F,11.79F,-3.24F,2.46F,.7F,1.36F)
                    .uv(88,0).cuboid(side*1.86F-.25F,-.12F,-3.61F,.5F,12.56F,1.58F)
                    .uv(104,0).cuboid(side*1.65F-.13F,-.05F,-3.7F,.26F,12.35F,.28F);

            float center = side * .5F;
            // Slim skin + outerwear extend from -2.25 to 10.25, including the base sleeve layer.
            var sleeve = ModelPartBuilder.create().uv(64,0).cuboid(center-1.92F,-2.42F,-2.45F,3.84F,10.38F,4.9F);
            for (int i = 0; i < 3; i++) {
                float radius = 2.23F - i * .055F;
                sleeve.uv(64,25).cuboid(center-radius,-2.48F+i*3.28F,-2.78F,2*radius,3.11F,5.56F);
            }
            sleeve.uv(96,16).cuboid(center-2.08F,7.02F,-2.68F,4.16F,1.26F,5.36F);
            var arm = root.addChild(side > 0 ? "left" : "right", sleeve, ModelTransform.NONE);
            String name = side > 0 ? "left" : "right";
            root.addChild(name+"_cuff",sleeve,ModelTransform.NONE);
            // Double-density knit, including the palms and thumbs. The cuff covers .73 px of each glove.
            arm.addChild("glove", ModelPartBuilder.create().mirrored(side < 0)
                    .uv(0,22).cuboid(center-2,7.55F,-2.5F,4,3,5,Dilation.NONE,.5F,.5F)
                    .uv(20,22).cuboid(center-side*1.65F-.55F,8.44F,-2.74F,1.1F,1.6F,2,Dilation.NONE,.5F,.5F), ModelTransform.NONE);
            // The torn palm is open on both the front and the fingertips. The skin sits below the singed edge.
            float edge = center + side*.27F;
            float lo = edge - .87F, hi = edge + .87F;
            var torn = ModelPartBuilder.create().mirrored(side<0)
                    .uv(0,22).cuboid(center-2,7.55F,-2.5F,4,1.15F,5,Dilation.NONE,.5F,.5F)
                    .uv(0,22).cuboid(center-2,8.7F,-.24F,4,1.85F,2.74F,Dilation.NONE,.5F,.5F)
                    .uv(0,22).cuboid(center-2,8.7F,-2.5F,lo-center+2,1.85F,2.26F,Dilation.NONE,.5F,.5F)
                    .uv(0,22).cuboid(hi,8.7F,-2.5F,center+2-hi,1.85F,2.26F,Dilation.NONE,.5F,.5F)
                    .uv(20,22).cuboid(center-side*1.65F-.55F,8.44F,-2.74F,1.1F,1.6F,2,Dilation.NONE,.5F,.5F)
                    .uv(80,64).cuboid(lo-.15F,8.51F,-2.53F,2.04F,.4F,.45F)
                    .uv(80,64).cuboid(lo-.15F,8.91F,-2.54F,.33F,1.66F,2.41F)
                    .uv(80,64).cuboid(hi-.19F,8.91F,-2.54F,.34F,1.66F,2.41F)
                    .uv(80,64).cuboid(lo,10.19F,-.4F,1.74F,.39F,.38F)
                    .uv(92,64).cuboid(lo+.18F,8.76F,-2.55F,.32F,.46F,.18F)
                    .uv(92,64).cuboid(hi-.44F,10.31F,-1.02F,.29F,.28F,.55F);
            root.addChild(name+"_torn",torn,ModelTransform.NONE);
            root.addChild(name+"_skin",ModelPartBuilder.create()
                    .uv(80,74).cuboid(center-1.8F,7.9F,-2.29F,3.6F,2.42F,4.58F)
                    .uv(102,64).cuboid(edge-.84F,8.76F,-2.34F,1.68F,1.62F,2.08F)
                    .uv(114,64).cuboid(edge-.45F,9.32F,-2.39F,.97F,1.09F,1.44F),ModelTransform.NONE);
            var wrap=ModelPartBuilder.create().uv(100,74).cuboid(center-1.91F,7.88F,-2.42F,3.82F,2.61F,4.84F);
            for(int i=0;i<3;i++) wrap.uv(100,84).cuboid(center-1.96F,8.33F+i*.73F,-2.47F,3.92F,.59F,4.94F);
            wrap.uv(118,74).cuboid(center-side*1.32F-.39F,8.88F,-2.58F,.78F,1.16F,.22F);
            root.addChild(name+"_wrapped",wrap,ModelTransform.NONE);
            var dressed = ModelPartBuilder.create().mirrored(side < 0)
                    .uv(0,22).cuboid(center-2,7.55F,-2.5F,4,3,5,Dilation.NONE,.5F,.5F)
                    .uv(20,22).cuboid(center-side*1.65F-.55F,8.44F,-2.74F,1.1F,1.6F,2,Dilation.NONE,.5F,.5F);
            for (int i=0;i<3;i++) dressed.uv(100,84).cuboid(center-2.09F,8.28F+i*.62F,-2.59F,4.18F,.54F,5.18F);
            dressed.uv(118,74).cuboid(center+side*1.25F-.39F,8.83F,-2.79F,.78F,1.12F,.28F);
            root.addChild(name+"_dressed",dressed,ModelTransform.NONE);
        }
        shell.mirrored(false).uv(96,0).cuboid(1.51F,11.65F,-3.86F,.54F,1.12F,.37F);
        root.addChild("coat", shell, ModelTransform.NONE);
        root.addChild("scarf",ModelPartBuilder.create().uv(0,32).cuboid(-4.66F,-.65F,-3.7F,9.32F,1.65F,7.2F)
                .uv(29,32).cuboid(2.19F,.93F,-3.89F,1.89F,4.55F,.69F)
                .uv(50,18).cuboid(2.19F,5.48F,-3.89F,1.89F,.76F,.69F),ModelTransform.NONE);
        root.addChild("blanket",ModelPartBuilder.create().uv(0,96).cuboid(-7.6F,3,-4.8F,15.2F,20.7F,8),ModelTransform.NONE);
        root.addChild("rack",ModelPartBuilder.create().uv(2,33).cuboid(-5,-1.4F,-2,10,1.4F,4)
                .uv(0,33).cuboid(-4.8F,0,-1.6F,1.3F,FireworkPose.FLOOR-FireworkPose.BASE,3.2F)
                .uv(0,33).cuboid(3.5F,0,-1.6F,1.3F,FireworkPose.FLOOR-FireworkPose.BASE,3.2F),ModelTransform.NONE);
        root.addChild("fuse",ModelPartBuilder.create().uv(6,18).cuboid(FireworkPose.FUSE_X-.55F,-2.25F,-.5F,1.8F,1,1),ModelTransform.NONE);
        root.addChild("ember",ModelPartBuilder.create().uv(118,84).cuboid(-.18F,-.2F,-.68F,.36F,.4F,1.36F),ModelTransform.NONE);
        root.addChild("rocket",ModelPartBuilder.create().uv(0,0).cuboid(-1.1F,-6,-1.1F,2.2F,5,2.2F)
                .uv(0,18).cuboid(-1.16F,-4,-1.16F,2.32F,1.1F,2.32F)
                .uv(0,33).cuboid(-1.45F,-7,-1.45F,2.9F,1,2.9F)
                .uv(0,0).cuboid(-.94F,-8,-.94F,1.88F,1,1.88F)
                .uv(0,18).cuboid(-.5F,-9,-.5F,1,1,1),ModelTransform.NONE);
        root.addChild("lighter",ModelPartBuilder.create().uv(0,33).cuboid(-.9F,-.5F,-1,1.8F,2.2F,2)
                .uv(72,68).cuboid(-.85F,1.6F,-.99F,1.7F,FireworkPose.TIP-FireworkPose.GRIP-1.6F,1.98F),ModelTransform.NONE);
        return TexturedModelData.of(data,128,128).createModel();
    }

    WinterClothes(FeatureRendererContext<TetoEntityRenderState, TetoEntityModel> context) {
        super(context);
        var parts = layers = layers();
        cap = parts.getChild("cap"); coat = parts.getChild("coat"); scarf = parts.getChild("scarf");
        right = parts.getChild("right"); left = parts.getChild("left"); blanket = parts.getChild("blanket");
        rack=parts.getChild("rack"); rocket=parts.getChild("rocket"); lighter=parts.getChild("lighter");
        fuse=parts.getChild("fuse"); ember=parts.getChild("ember");
    }

    @Override public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, TetoEntityRenderState state,
                                 float yaw, float pitch) {
        boolean cover = state.coldAppearance > 1 && (state.sleepAnimation.isRunning() || state.action.isNursing() || state.restAnimation.isRunning());
        if (state.invisible) return;
        BreathPose.capture(getContextModel(), state, matrices);
        if (SkateBoots.skating(state) || state.equippedFeetStack.isOf(com.tetogotchi.registry.TetogotchiItems.ICE_SKATES))
            SkateBoots.draw(getContextModel(),matrices,queue,light);
        if (state.fireworkScene && state.action!=TetoAction.BURN_CHEER)
            fireworks(matrices, queue, light, state, state.action==TetoAction.LIGHT_FIREWORKS ? state.actionProgress*TetoFireworks.DURATION : 120);
        if (!cover && !state.winter && state.burnHand.side==0) return;
        var model = getContextModel();
        matrices.push();
        model.getRootPart().applyTransform(matrices);
        if (state.winter && !state.sleepAnimation.isRunning()) {
            if (state.festiveCap && state.equippedHeadStack.isEmpty() && !state.partyHat) {
                var root=model.getRootPart();
                state.capMotion.update(state.age,state.capPosition,state.bodyYaw+(float)Math.toDegrees(model.head.yaw+root.yaw),
                        model.head.pitch+root.pitch, model.head.roll+root.roll);
                state.capMotion.apply(cap);
                part(matrices, queue, light, model.head, cap);
            }
            if (state.equippedChestStack.isEmpty()) {
                if (!state.coatLent) part(matrices, queue, light, model.body, coat);
                part(matrices, queue, light, model.body, scarf);
            }
        }
        if (!state.sleepAnimation.isRunning()) {
            arm(matrices,queue,light,state,model.leftArm,1);
            arm(matrices,queue,light,state,model.rightArm,-1);
        }
        if (cover) {
            int color = DyeColor.byIndex((state.coldAppearance >> 1) - 1).getEntityColor();
            float unfold = state.action == TetoAction.TUCK_IN ? TetoPoseAnimator.smooth(state.actionProgress * 1.7F) : 1;
            matrices.translate(0, (1-unfold)*1.1F, 0);
            matrices.scale(1,.15F+.85F*unfold,1);
            queue.submitModelPart(blanket, matrices, RenderLayers.entityCutoutNoCull(KNIT), light, OverlayTexture.DEFAULT_UV, null, color | 0xff000000, null);
        }
        matrices.pop();
    }

    private void arm(MatrixStack matrices,OrderedRenderCommandQueue queue,int light,TetoEntityRenderState state,ModelPart joint,int side) {
        if (state.burnHand.side!=side) {
            var arm = side>0 ? left : right;
            if (state.winter) part(matrices,queue,light,joint,state.coatLent ? arm.getChild("glove") : arm);
            return;
        }
        String name=side>0 ? "left" : "right";
        if (state.winter && !state.coatLent) part(matrices,queue,light,joint,layers.getChild(name+"_cuff"));
        boolean wrapped=state.burnHand.wrapped() && (state.action!=TetoAction.BURN_WRAP || state.actionProgress>=.42F);
        part(matrices,queue,light,joint,layers.getChild(name+(wrapped ? state.winter ? "_dressed" : "_wrapped" : "_skin")));
        if (state.winter && (state.burnHand.torn() || state.action==TetoAction.BURN_WASH && state.actionProgress<.16F))
            part(matrices,queue,light,joint,layers.getChild(name+"_torn"));
        if (state.action!=TetoAction.BURN_FLINCH || state.actionProgress>=.13F) return;
        // A few hot flecks stay registered to the moving palm even with particles disabled.
        float t=state.actionProgress/.13F;
        matrices.push();
        joint.applyTransform(matrices);
        matrices.translate(side*.75F/16,10.34F/16,-2.53F/16);
        for (int i=0;i<6;i++) {
            matrices.push();
            matrices.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Z.rotation(i*1.0472F));
            matrices.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_X.rotation(.68F+.18F*(i%3)));
            matrices.translate(0,0,-(.03F+t*(.14F+.045F*(i%3))));
            matrices.scale(1-t,1-t,1-t);
            queue.submitModelPart(ember,matrices,RenderLayers.entityCutoutNoCull(KNIT),0xf000f0,OverlayTexture.DEFAULT_UV,null);
            matrices.pop();
        }
        matrices.pop();
    }

    private void fireworks(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, TetoEntityRenderState state,float t) {
        boolean first = state.rackRemaining == TetoFireworks.COUNT;
        float size = first ? TetoPoseAnimator.smooth((t-6)/9) : state.rackRemaining == 0 && state.action==TetoAction.BURN_RISE
                ? 1-TetoPoseAnimator.smooth(state.actionProgress) : state.rackRemaining == 0
                ? 1-TetoPoseAnimator.smooth(state.action==TetoAction.BURN_WATCH ? (state.actionProgress-.68F)/.32F : (t-170)/18) : 1;
        if (size<=0) return;
        matrices.push();
        // The stand always rests on solid ground. Visual snow covers only the lower legs.
        var model=getContextModel();
        if (first && t < 44) matrices.translate(0, FireworkPose.rackY(model,t)/16, FireworkPose.rackZ(model,t)/16);
        else {
            matrices.translate(state.rackX, state.rackY+(FireworkPose.BASE+(1-size)*(FireworkPose.FLOOR-FireworkPose.BASE))/16, state.rackZ);
            matrices.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Y.rotationDegrees(state.rackTurn));
        }
        matrices.scale(size,size,size);
        var layer=RenderLayers.entityCutoutNoCull(KNIT);
        queue.submitModelPart(rack, matrices, layer, light, OverlayTexture.DEFAULT_UV, null);
        if (t<TetoFireworks.LIFT_OFF) {
            matrices.push();
            if (state.fuseHand>0) matrices.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Y.rotationDegrees(180));
            queue.submitModelPart(fuse,matrices,layer,light,OverlayTexture.DEFAULT_UV,null);
            matrices.pop();
        }
        for (int i=TetoFireworks.COUNT-state.rackRemaining; i<TetoFireworks.COUNT; i++) {
            matrices.push();
            matrices.translate((i-1.5)*TetoFireworks.SPACING/TetoEntityRenderer.BASE_SCALE,0,0);
            queue.submitModelPart(rocket, matrices, layer, light, OverlayTexture.DEFAULT_UV, null);
            matrices.pop();
        }
        matrices.pop();
        if (t>50 && t<89) {
            matrices.push();
            model.getRootPart().applyTransform(matrices);
            (state.fuseHand>0 ? model.leftArm : model.rightArm).applyTransform(matrices);
            matrices.translate(0,FireworkPose.GRIP/16,0);
            float appear=TetoPoseAnimator.window(t,50,59,79,89);
            matrices.scale(appear,appear,appear);
            queue.submitModelPart(lighter, matrices, layer, light, OverlayTexture.DEFAULT_UV, null);
            matrices.pop();
        }
    }

    private static void part(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, ModelPart joint, ModelPart piece) {
        matrices.push();
        joint.applyTransform(matrices);
        queue.submitModelPart(piece, matrices, RenderLayers.entityCutoutNoCull(KNIT), light, OverlayTexture.DEFAULT_UV, null);
        matrices.pop();
    }
}
