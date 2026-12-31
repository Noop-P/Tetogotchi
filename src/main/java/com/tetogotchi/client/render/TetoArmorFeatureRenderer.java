package com.tetogotchi.client.render;

import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.equipment.EquipmentModel;
import net.minecraft.client.render.entity.equipment.EquipmentRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.EquipmentModelData;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;

/**
 * Draws vanilla armor models over the Teto biped model. Uses the classic player equipment layers
 * and mirrors {@code ArmorFeatureRenderer}; each piece follows {@link TetoArmorPoseModel}, which
 * copies the animated pose from the main Teto model so armor hops, twirls and gestures with her.
 */
public final class TetoArmorFeatureRenderer extends FeatureRenderer<TetoEntityRenderState, TetoEntityModel> {
    private final EquipmentModelData<PlayerEntityModel> modelData;
    private final EquipmentRenderer equipmentRenderer;

    public TetoArmorFeatureRenderer(FeatureRendererContext<TetoEntityRenderState, TetoEntityModel> context,
                                    EquipmentModelData<PlayerEntityModel> modelData, EquipmentRenderer equipmentRenderer) {
        super(context);
        this.modelData = modelData;
        this.equipmentRenderer = equipmentRenderer;
    }

    @Override
    public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, TetoEntityRenderState state,
                       float limbAngle, float limbDistance) {
        this.renderArmor(matrices, queue, state.equippedChestStack, EquipmentSlot.CHEST, light, state);
        this.renderArmor(matrices, queue, state.equippedLegsStack, EquipmentSlot.LEGS, light, state);
        if (!SkateBoots.skating(state)) this.renderArmor(matrices, queue, state.equippedFeetStack, EquipmentSlot.FEET, light, state);
        this.renderArmor(matrices, queue, state.equippedHeadStack, EquipmentSlot.HEAD, light, state);
    }

    private void renderArmor(MatrixStack matrices, OrderedRenderCommandQueue queue, ItemStack stack, EquipmentSlot slot,
                             int light, TetoEntityRenderState state) {
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        if (equippable == null || equippable.slot() != slot || equippable.assetId().isEmpty()) {
            return;
        }
        PlayerEntityModel model = this.modelData.getModelData(slot);
        if (model instanceof TetoArmorPoseModel poseModel) {
            poseModel.follow(this.getContextModel());
        }
        EquipmentModel.LayerType layerType = slot == EquipmentSlot.LEGS
                ? EquipmentModel.LayerType.HUMANOID_LEGGINGS
                : EquipmentModel.LayerType.HUMANOID;
        this.equipmentRenderer.render(layerType, equippable.assetId().get(), model, state, stack,
                matrices, queue, light, state.outlineColor);
    }
}
