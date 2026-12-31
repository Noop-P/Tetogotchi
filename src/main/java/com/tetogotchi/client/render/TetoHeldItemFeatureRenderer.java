package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.item.ItemRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.math.RotationAxis;

/** Renders the companion's main-hand weapon in third person using the player-like biped arms. */
public final class TetoHeldItemFeatureRenderer extends FeatureRenderer<TetoEntityRenderState, TetoEntityModel> {
    public TetoHeldItemFeatureRenderer(FeatureRendererContext<TetoEntityRenderState, TetoEntityModel> context) {
        super(context);
    }

    @Override
    public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, TetoEntityRenderState state,
                       float limbAngle, float limbDistance) {
        if (state.action == TetoAction.BOUQUET) {
            bouquet(matrices, queue, light, state);
            return;
        }
        this.renderItem(state, state.rightHandItemState, state.rightHandItem, Arm.RIGHT, matrices, queue, light);
        this.renderItem(state, state.leftHandItemState, state.leftHandItem, Arm.LEFT, matrices, queue, light);
    }

    private void bouquet(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, TetoEntityRenderState state) {
        float u = state.actionProgress;
        float t = Math.clamp(u / 0.72F, 0F, 1F);
        t = t * t * (3 - 2 * t);
        float size = Math.clamp(Math.min(u * 9, (1 - u) * 6), 0F, 1F);
        if (size <= 0) return;
        // Model space: from the owner's outstretched hand into both palms.
        for (int i = -1; i <= 1; i++) {
            matrices.push();
            matrices.translate(-0.24F * (1 - t) + 0.105F * i, 0.54F - 0.18F * t + 0.045F * Math.abs(i),
                    -0.94F + 0.57F * t - 0.012F * i);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(180));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-19F * i));
            matrices.scale(size, size, size);
            state.rightHandItemState.render(matrices, queue, light, OverlayTexture.DEFAULT_UV, state.outlineColor);
            matrices.pop();
        }
    }

    private void renderItem(TetoEntityRenderState state, ItemRenderState itemState, ItemStack stack, Arm arm,
                            MatrixStack matrices, OrderedRenderCommandQueue queue, int light) {
        if (itemState.isEmpty()) {
            return;
        }
        matrices.push();
        this.getContextModel().setArmAngle(state, arm, matrices);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0F));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0F));
        boolean left = arm == Arm.LEFT;
        matrices.translate((left ? -1 : 1) / 16.0F, 0.125F, -0.625F);
        itemState.render(matrices, queue, light, OverlayTexture.DEFAULT_UV, state.outlineColor);
        matrices.pop();
    }
}
