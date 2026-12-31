package com.tetogotchi.screen;

import com.tetogotchi.entity.TetoEntity;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** Passes only the entity id to the client; the server side of the menu resolves and validates the entity. */
public final class TetoInventoryFactory implements ExtendedScreenHandlerFactory<Integer> {
    private final TetoEntity teto;

    public TetoInventoryFactory(TetoEntity teto) {
        this.teto = teto;
    }

    @Override
    public Integer getScreenOpeningData(ServerPlayerEntity player) {
        return this.teto.getId();
    }

    @Override
    public ScreenHandler createMenu(int syncId, PlayerInventory playerInventory, PlayerEntity player) {
        return new TetoInventoryScreenHandler(syncId, playerInventory, this.teto.getId());
    }

    @Override
    public Text getDisplayName() {
        return Text.translatable("screen.tetogotchi.inventory.title");
    }
}
