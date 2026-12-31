package com.tetogotchi.client;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.SyncTetoDataPayload;
import com.tetogotchi.network.SyncTetoStatePayload;
import com.tetogotchi.progression.ProgressNode;
import com.tetogotchi.progression.ProgressTree;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;

import java.util.Map;
import java.util.Set;

/**
 * Client-side view cache of the server snapshots. It never mutates authoritative state; the two
 * screens and the HUD read from it and send intent packets only.
 */
public final class ClientTetoState {
    public static final int SCREEN_RADIAL = 0;
    public static final int SCREEN_TREE = 1;

    private static SyncTetoDataPayload data;
    private static SyncTetoStatePayload state;
    private static long lastUpdateMillis;
    private static int pendingScreen = -1;
    private static int pendingEntityId = -1;

    private ClientTetoState() {
    }

    public static void accept(SyncTetoDataPayload payload) {
        if (state != null && state.entityId() != payload.entityId()) {
            state = null;
        }
        data = payload;
        lastUpdateMillis = System.currentTimeMillis();
    }

    public static void requestScreen(int screen, int entityId) {
        pendingScreen = screen;
        pendingEntityId = entityId;
    }

    /** Returns the screen id (0 = radial, 1 = tree) once its snapshot arrives, otherwise -1. */
    public static int consumePendingScreen(int entityId) {
        if (pendingScreen >= 0 && pendingEntityId == entityId) {
            int screen = pendingScreen;
            pendingScreen = -1;
            pendingEntityId = -1;
            return screen;
        }
        return -1;
    }

    public static void accept(SyncTetoStatePayload payload) {
        if (data != null && data.entityId() != payload.entityId()) {
            data = null;
        }
        state = payload;
        lastUpdateMillis = System.currentTimeMillis();
    }

    public static boolean hasData() {
        return data != null && System.currentTimeMillis() - lastUpdateMillis < 30_000L;
    }

    public static SyncTetoDataPayload data() {
        return data;
    }

    public static SyncTetoStatePayload state() {
        return state;
    }

    public static int companionEntityId() {
        return data != null ? data.entityId() : (state != null ? state.entityId() : -1);
    }

    public static String companionName() {
        return data != null ? data.companionName() : "";
    }

    public static TetogotchiData snapshot() {
        TetogotchiData data = new TetogotchiData();
        if (ClientTetoState.data == null) {
            return data;
        }
        SyncTetoDataPayload payload = ClientTetoState.data;
        for (SkillBranch branch : SkillBranch.values()) {
            data.setSkillXp(branch, payload.skillXp().getOrDefault(branch, 0));
        }
        for (Map.Entry<StatType, Integer> entry : payload.stats().entrySet()) {
            data.addStat(entry.getKey(), entry.getValue());
        }
        Set<String> completed = payload.completedNodes();
        Set<String> ready = payload.readyNodes();
        for (ProgressNode node : ProgressTree.get().nodes().values()) {
            if (completed.contains(node.id())) {
                data.complete(node.id());
            } else if (ready.contains(node.id())) {
                data.markReady(node.id());
            }
        }
        for (String unlock : payload.unlocks()) {
            data.addUnlock(unlock);
        }
        return data;
    }

    /** Finds the closest Teto entity currently loaded on the client, or null. */
    public static TetoEntity findClientTeto() {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            return null;
        }
        TetoEntity bestOwned = null;
        double bestOwnedDistance = Double.MAX_VALUE;
        for (Entity entity : client.world.getEntities()) {
            if (entity instanceof TetoEntity teto && teto.isOwner(player)) {
                double distance = player.squaredDistanceTo(teto);
                if (distance < bestOwnedDistance) {
                    bestOwnedDistance = distance;
                    bestOwned = teto;
                }
            }
        }
        return bestOwned;
    }

    public static void reset() {
        data = null;
        state = null;
        pendingScreen = -1;
        pendingEntityId = -1;
    }
}
