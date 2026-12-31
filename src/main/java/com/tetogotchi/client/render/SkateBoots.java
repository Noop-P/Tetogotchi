package com.tetogotchi.client.render;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.registry.TetogotchiItems;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.model.*;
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

public final class SkateBoots extends FeatureRenderer<PlayerEntityRenderState,PlayerEntityModel> {
    private static final ModelPart BOOT=boot();
    private SkateBoots(FeatureRendererContext<PlayerEntityRenderState,PlayerEntityModel> context) { super(context); }

    public static void register() {
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type,renderer,helper,context)-> {
            if (renderer instanceof PlayerEntityRenderer<?> player) helper.register(new SkateBoots(player));
        });
    }

    private static ModelPart boot() {
        var data=new ModelData();
        data.getRoot().addChild("boot",ModelPartBuilder.create()
                .uv(0,0).cuboid(-2.42F,5.42F,-2.61F,4.84F,5.9F,5F)
                .uv(0,12).cuboid(-2.5F,5.12F,-2.68F,5F,1.26F,5.14F)
                .uv(0,20).cuboid(-2.47F,9.04F,-3.95F,4.94F,2.48F,6.42F)
                .uv(24,0).cuboid(-2.49F,11.42F,-3.97F,4.98F,.66F,6.46F)
                .uv(24,10).cuboid(-1.91F,12F,.36F,3.82F,.6F,2.04F)
                .uv(24,15).cuboid(-.56F,12.02F,-3.05F,1.12F,1.57F,1.65F)
                .uv(24,15).cuboid(-.56F,12.42F,.62F,1.12F,1.17F,1.62F)
                .uv(24,20).cuboid(-.42F,13.42F,-4.18F,.84F,.74F,7.65F)
                .uv(44,20).cuboid(-.43F,14.1F,-4.04F,.86F,.19F,7.38F)
                .uv(34,15).cuboid(-.4F,13.05F,-4.52F,.8F,.86F,.85F)
                .uv(34,15).cuboid(-.38F,12.56F,-4.69F,.76F,.8F,.55F),ModelTransform.NONE);
        return TexturedModelData.of(data,64,32).createModel().getChild("boot");
    }

    static boolean skating(TetoEntityRenderState state) {
        return state.action==TetoAction.SKATE_PAIR || state.action==TetoAction.SKATE_SOLO;
    }

    @Override public void render(MatrixStack matrices,OrderedRenderCommandQueue queue,int light,
                                 PlayerEntityRenderState state,float yaw,float pitch) {
        if (!state.invisible && (state.equippedFeetStack.isOf(TetogotchiItems.ICE_SKATES) || WinterPartner.paired(state)))
            draw(getContextModel(),matrices,queue,light);
    }

    static void draw(BipedEntityModel<?> model,MatrixStack matrices,OrderedRenderCommandQueue queue,int light) {
        var layer=RenderLayers.entityCutoutNoCull(Tetogotchi.id("textures/entity/ice_skates.png"));
        matrices.push();
        model.getRootPart().applyTransform(matrices);
        for(var leg:new ModelPart[]{model.leftLeg,model.rightLeg}) {
            matrices.push();
            leg.applyTransform(matrices);
            queue.submitModelPart(BOOT,matrices,layer,light,OverlayTexture.DEFAULT_UV,null);
            matrices.pop();
        }
        matrices.pop();
    }
}
