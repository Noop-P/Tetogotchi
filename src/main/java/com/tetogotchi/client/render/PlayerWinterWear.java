package com.tetogotchi.client.render;

import com.tetogotchi.item.WinterWear;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.PlayerLikeEntity;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.util.Arm;

public final class PlayerWinterWear extends FeatureRenderer<PlayerEntityRenderState,PlayerEntityModel> {
    private static final ModelPart LAYERS=layers();
    private static ModelPart layers() {
        var layers=WinterClothes.layers();
        layers.getChild("left").getChild("glove").visible=false;
        layers.getChild("right").getChild("glove").visible=false;
        return layers;
    }
    private static final ModelPart GLOVE=WinterClothes.layers();
    private PlayerWinterWear(FeatureRendererContext<PlayerEntityRenderState,PlayerEntityModel> context) { super(context); }

    public static void register() {
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type,renderer,helper,context)-> {
            if(renderer instanceof PlayerEntityRenderer<?> player) helper.register(new PlayerWinterWear(player));
        });
    }
    public static void prepare(PlayerLikeEntity player,PlayerEntityRenderState state) {
        var chest=player.getEquippedStack(EquipmentSlot.CHEST);
        if(WinterWear.color(chest,false)!=null) state.equippedChestStack=chest.copy();
        if(WinterWear.color(player.getOffHandStack(),true)==null) return;
        if(state.mainArm==Arm.RIGHT) {
            state.leftHandItemState.clear();
            state.leftArmPose=BipedEntityModel.ArmPose.EMPTY;
        } else {
            state.rightHandItemState.clear();
            state.rightArmPose=BipedEntityModel.ArmPose.EMPTY;
        }
    }

    @Override public void render(MatrixStack matrices,OrderedRenderCommandQueue queue,int light,PlayerEntityRenderState state,float yaw,float pitch) {
        if(state.invisible) return;
        var coat=WinterWear.color(state.equippedChestStack,false);
        var gloves=WinterWear.color(state.getItemStackForArm(state.mainArm.getOpposite()),true);
        if(coat==null && gloves==null) return;
        var model=getContextModel();
        matrices.push();
        model.getRootPart().applyTransform(matrices);
        if(coat!=null) {
            matrices.push();
            model.body.applyTransform(matrices);
            submit(matrices,queue,light,LAYERS.getChild("coat"),coat);
            matrices.pop();
        }
        boolean wide=state.skinTextures.model()!=PlayerSkinType.SLIM;
        arm(matrices,queue,light,model.leftArm,wide,coat,gloves);
        arm(matrices,queue,light,model.rightArm,wide,coat,gloves);
        matrices.pop();
    }
    public static void firstPerson(MatrixStack matrices,OrderedRenderCommandQueue queue,int light,ModelPart arm) {
        var player=MinecraftClient.getInstance().player;
        if(player==null || player.isInvisible()) return;
        arm(matrices,queue,light,arm,player.getSkin().model()!=PlayerSkinType.SLIM,
                WinterWear.color(player.getEquippedStack(EquipmentSlot.CHEST),false),WinterWear.color(player.getOffHandStack(),true));
    }
    private static void arm(MatrixStack matrices,OrderedRenderCommandQueue queue,int light,ModelPart joint,boolean wide,
                            WinterWear.Color coat,WinterWear.Color gloves) {
        if(coat==null && gloves==null) return;
        int sign=joint.originX>0?1:-1;
        String side=sign>0?"left":"right";
        matrices.push();
        joint.applyTransform(matrices);
        if(wide) {
            matrices.translate(sign*.37F/16,0,0);
            matrices.scale(1.27F,1,1);
        }
        if(coat!=null) submit(matrices,queue,light,LAYERS.getChild(side),coat);
        if(gloves!=null) submit(matrices,queue,light,GLOVE.getChild(side).getChild("glove"),gloves);
        matrices.pop();
    }
    private static void submit(MatrixStack matrices,OrderedRenderCommandQueue queue,int light,ModelPart part,WinterWear.Color color) {
        queue.submitModelPart(part,matrices,RenderLayers.entityCutoutNoCull(color.texture),light,OverlayTexture.DEFAULT_UV,null);
    }
}
