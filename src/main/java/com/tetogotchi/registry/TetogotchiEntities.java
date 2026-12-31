package com.tetogotchi.registry;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;

public final class TetogotchiEntities {
    public static final EntityType<TetoEntity> TETO = Registry.register(
            Registries.ENTITY_TYPE,
            Tetogotchi.id("teto"),
            EntityType.Builder.create(TetoEntity::new, SpawnGroup.CREATURE)
                    .dimensions(0.6F, 1.8F)
                    .eyeHeight(1.62F)
                    .maxTrackingRange(12)
                    .trackingTickInterval(2)
                    .build(RegistryKey.of(RegistryKeys.ENTITY_TYPE, Tetogotchi.id("teto")))
    );

    private TetogotchiEntities() {
    }

    public static void initialize() {
        FabricDefaultAttributeRegistry.register(TETO, TetoEntity.createTetoAttributes());
    }
}
