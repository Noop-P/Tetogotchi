package com.tetogotchi.registry;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.screen.TetoInventoryScreenHandler;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.screen.ScreenHandlerType;

public final class TetogotchiScreenHandlers {
    public static final ScreenHandlerType<TetoInventoryScreenHandler> TETO_INVENTORY = Registry.register(
            Registries.SCREEN_HANDLER,
            Tetogotchi.id("teto_inventory"),
            new ExtendedScreenHandlerType<>(TetoInventoryScreenHandler::new, PacketCodecs.VAR_INT)
    );

    private TetogotchiScreenHandlers() {
    }

    public static void initialize() {
        // Class-loading this holder registers the screen handler type.
    }
}
