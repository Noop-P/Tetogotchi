package com.tetogotchi.client.render;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.minecraft.client.render.entity.model.EntityModelLayer;

public final class TetogotchiModelLayers {
    public static final EntityModelLayer TETO = new EntityModelLayer(Tetogotchi.id("teto"), "main");

    private TetogotchiModelLayers() {
    }

    public static void register() {
        EntityModelLayerRegistry.registerModelLayer(TETO, TetoEntityModel::getTexturedModelData);
    }
}
