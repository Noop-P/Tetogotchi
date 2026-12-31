package com.tetogotchi.client;

import com.tetogotchi.client.screen.DepartureScreen;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.client.render.TetogotchiModelLayers;
import com.tetogotchi.client.render.TetoEntityRenderer;
import com.tetogotchi.network.SyncTetoDataPayload;
import com.tetogotchi.network.SyncTetoStatePayload;
import com.tetogotchi.registry.TetogotchiEntities;
import com.tetogotchi.registry.TetogotchiScreenHandlers;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import com.tetogotchi.client.screen.TetoInventoryScreen;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.gui.screen.ingame.HandledScreens;

public final class TetogotchiClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        TetogotchiModelLayers.register();
        EntityRendererRegistry.register(TetogotchiEntities.TETO, TetoEntityRenderer::new);
        HandledScreens.register(TetogotchiScreenHandlers.TETO_INVENTORY, TetoInventoryScreen::new);
        TetogotchiKeybinds.register();
        BirthdayChat.register();
        SurprisePhoto.register();
        com.tetogotchi.client.render.SkateBoots.register();
        com.tetogotchi.client.render.PlayerWinterWear.register();
        WinterEffects.register();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(client -> CountdownMouth.register());
        AffectionOverlay.register();
        FarewellScene.register();
        JudgementCutOverlay.register();
        com.tetogotchi.client.screen.CookingScreen.register();
        com.tetogotchi.client.screen.RhythmScreen.register();
        com.tetogotchi.client.screen.WordsScreen.register();
        com.tetogotchi.client.screen.DreamScreen.register();
        TetoGauges.register();
        ClientPlayNetworking.registerGlobalReceiver(com.tetogotchi.network.DeparturePage.ID,
                (page, context) -> DepartureScreen.accept(context.client(), page));
        ClientPlayNetworking.registerGlobalReceiver(SyncTetoDataPayload.ID, (payload, context) ->
                context.client().execute(() -> {
                    if (DepartureScreen.departed()) return;
                    ClientTetoState.accept(payload);
                    int screen = ClientTetoState.consumePendingScreen(payload.entityId());
                    if (screen == ClientTetoState.SCREEN_RADIAL && context.client().currentScreen == null) {
                        context.client().setScreen(new com.tetogotchi.client.screen.RadialSkillScreen());
                    } else if (screen == ClientTetoState.SCREEN_TREE && context.client().currentScreen == null) {
                        context.client().setScreen(new com.tetogotchi.client.screen.ProgressTreeScreen());
                    }
                }));
        ClientPlayNetworking.registerGlobalReceiver(SyncTetoStatePayload.ID, (payload, context) ->
                context.client().execute(() -> { if (!DepartureScreen.departed()) ClientTetoState.accept(payload); }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ClientTetoState.reset();
            DepartureScreen.reset();
            CountdownMouth.reset();
            com.tetogotchi.client.render.PartnerDance.reset();
            AffectionOverlay.reset();
            FarewellScene.reset();
            JudgementCutOverlay.reset();
        });
        Tetogotchi.LOGGER.info("Tetogotchi client initialized");
    }
}
