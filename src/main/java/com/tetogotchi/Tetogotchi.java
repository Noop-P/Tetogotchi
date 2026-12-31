package com.tetogotchi;

import com.tetogotchi.command.TetogotchiCommand;
import com.tetogotchi.network.TetogotchiNetworking;
import com.tetogotchi.progression.ProgressionHooks;
import com.tetogotchi.progression.ProgressTree;
import com.tetogotchi.registry.TetogotchiEntities;
import com.tetogotchi.registry.TetogotchiItems;
import com.tetogotchi.registry.TetogotchiScreenHandlers;
import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Tetogotchi implements ModInitializer {
    public static final String MOD_ID = "tetogotchi";
    public static final Logger LOGGER = LoggerFactory.getLogger("Tetogotchi");

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        TetogotchiConfig.load();
        BirthdayConfig.load();
        ProgressTree.get();
        com.tetogotchi.registry.TetoSound.initialize();
        TetogotchiEntities.initialize();
        TetogotchiItems.initialize();
        TetogotchiScreenHandlers.initialize();
        TetogotchiNetworking.registerPayloadTypes();
        TetogotchiNetworking.registerServerHandlers();
        com.tetogotchi.entity.TetoWords.register();
        ProgressionHooks.register();
        com.tetogotchi.entity.TetoCompanionManager.registerEvents();
        TetogotchiCommand.register();
        com.tetogotchi.compat.TetoCompat.logDetectedCompat();
        LOGGER.info("Tetogotchi initialized: {} progression nodes loaded", ProgressTree.get().nodes().size());
    }
}
