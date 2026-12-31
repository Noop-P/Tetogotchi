package com.tetogotchi.network;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoKitchen;
import com.tetogotchi.progression.OreUpgradeTable;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.TetogotchiData;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;

public final class TetogotchiNetworking {
    private TetogotchiNetworking() {
    }

    public static void registerPayloadTypes() {
        RhythmPayload.register();
        PayloadTypeRegistry.playS2C().register(WordsPayload.ID, WordsPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(WordsPayload.Input.ID, WordsPayload.Input.CODEC);
        PayloadTypeRegistry.playS2C().register(CookingPayload.ID, CookingPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(CookingPayload.Result.ID, CookingPayload.Result.CODEC);
        PayloadTypeRegistry.playC2S().register(CookingPayload.Input.ID, CookingPayload.Input.CODEC);
        PayloadTypeRegistry.playS2C().register(AffectionPayload.ID, AffectionPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SlapPayload.ID, SlapPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SceneCue.ID,SceneCue.CODEC);
        PayloadTypeRegistry.playS2C().register(DeparturePage.ID, DeparturePage.CODEC);
        PayloadTypeRegistry.playC2S().register(DeparturePage.ID, DeparturePage.CODEC);
        PayloadTypeRegistry.playS2C().register(JudgementCutPayload.ID, JudgementCutPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(TetoActionPayload.ID, TetoActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(OreUpgradePayload.ID, OreUpgradePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ClaimNodePayload.ID, ClaimNodePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncTetoDataPayload.ID, SyncTetoDataPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncTetoStatePayload.ID, SyncTetoStatePayload.CODEC);
    }

    public static void registerServerHandlers() {
        ServerPlayNetworking.registerGlobalReceiver(DeparturePage.ID, (page, context) -> {
            var player = context.player();
            com.tetogotchi.entity.TetoRegistryState.get(player.getEntityWorld().getServer())
                    .acknowledgeDeparture(player.getUuid(), page);
        });
        ServerPlayNetworking.registerGlobalReceiver(WordsPayload.Input.ID, (input, context) -> {
            ServerPlayerEntity player = context.player();
            TetoEntity teto = resolveOwnedTeto(player, input.entityId());
            if (teto != null) com.tetogotchi.entity.TetoWords.input(teto, player, input);
        });
        ServerPlayNetworking.registerGlobalReceiver(CookingPayload.Input.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            TetoEntity teto = resolveOwnedTeto(player, payload.entityId());
            if (teto != null) TetoKitchen.input(teto, player, payload);
        });
        ServerPlayNetworking.registerGlobalReceiver(TetoActionPayload.ID, (payload, context) ->
                context.server().execute(() -> handleAction(payload, context.player())));
        ServerPlayNetworking.registerGlobalReceiver(OreUpgradePayload.ID, (payload, context) ->
                context.server().execute(() -> handleOreUpgrade(payload, context.player())));
        ServerPlayNetworking.registerGlobalReceiver(ClaimNodePayload.ID, (payload, context) ->
                context.server().execute(() -> handleClaimNode(payload, context.player())));
    }

    private static void handleAction(TetoActionPayload payload, ServerPlayerEntity player) {
        if (player.getEntityWorld().getEntityById(payload.entityId()) instanceof TetoEntity leaving && leaving.isLeaving()) {
            switch (payload.action()) {
                case STOP -> leaving.farewellAction(player, "stay_stop");
                case APOLOGIZE -> leaving.farewellAction(player, "stay_sorry");
                case ASK_KISS -> leaving.farewellAction(player, "stay_kiss");
                default -> { }
            }
            return;
        }
        TetoEntity teto = resolveOwnedTeto(player, payload.entityId());
        if (teto == null) {
            return;
        }
        double distanceSquared = player.squaredDistanceTo(teto);
        switch (payload.action()) {
            case THROW_SNOW -> com.tetogotchi.entity.WinterGames.throwSnow(teto, player);
            case SKATE_SPIN -> com.tetogotchi.entity.WinterGames.spin(teto,player);
            case OPEN_INVENTORY -> {
                if (distanceSquared <= 64.0D && player.getVehicle() == null) {
                    teto.openInventoryScreen(player);
                }
            }
            case CYCLE_MODE -> {
                if (distanceSquared <= 64.0D && player.getVehicle() == null) {
                    teto.cycleMode(player);
                }
            }
            case REQUEST_DATA -> {
                if (distanceSquared <= 256.0D) {
                    teto.syncToOwner(player);
                }
            }
            case SONIC_BOOST -> {
                if (player.getVehicle() == teto || distanceSquared <= 64.0D) {
                    teto.tryActivateBooster(player);
                }
            }
            case TOGGLE_MOUNT -> {
                if (player.getVehicle() == teto) {
                    player.stopRiding();
                } else if (player.getVehicle() == null && distanceSquared <= 36.0D) {
                    teto.mountPlayer(player);
                }
            }
            case CALL -> {
                if (distanceSquared <= 256.0D * 256.0D && player.getVehicle() == null) {
                    teto.commandCall(player);
                }
            }
            case STOP -> {
                if (distanceSquared <= 256.0D && player.getVehicle() == null) {
                    teto.commandStop(player);
                }
            }
            case APOLOGIZE -> {
                if (distanceSquared <= 256.0D) {
                    teto.commandApologize(player);
                }
            }
            case SIGN_WEDDING -> {
                if (distanceSquared <= 256.0D) {
                    teto.signWedding(player);
                }
            }
            case BUILD_PEN -> {
                if (distanceSquared <= 256.0D && player.getVehicle() == null) {
                    teto.buildPen(player);
                }
            }
            case TOGGLE_FLIGHT -> {
                if (player.getVehicle() == teto || distanceSquared <= 64.0D) {
                    teto.toggleFlight(player);
                }
            }
            case ASK_KISS -> {
                if (distanceSquared <= 576.0D) {
                    teto.requestKiss(player);
                }
            }
            case HUG -> {
                if (distanceSquared <= 576.0D) {
                    teto.requestHug(player);
                }
            }
            case FLIRT -> teto.flirt(player);
            case LONG_KISS -> teto.requestLongKiss(player);
            case COOK -> teto.requestCooking(player);
            case GIVE_RING -> {
                if (distanceSquared <= 576.0D) {
                    teto.offerRingFromInventory(player);
                }
            }
            case DEFINE_HOME -> {
                if (distanceSquared <= 576.0D) {
                    teto.markRomanceHome(player);
                }
            }
            case DEFINE_ROOM -> teto.markRoom(player);
            case GO_HOME -> teto.commandHome(player);
            case DEV_PHRASE -> {
                if (distanceSquared <= 4096.0D) {
                    teto.devTriggerPhrase(player);
                }
            }
            case DEV_READY_NEXT -> {
                if (distanceSquared <= 256.0D) {
                    teto.devReadyNextNode(player);
                }
            }
            case DEV_COMPLETE_NEXT -> {
                if (distanceSquared <= 256.0D) {
                    teto.devCompleteNextNode(player);
                }
            }
            case DEV_GRANT_STATS -> {
                if (distanceSquared <= 256.0D) {
                    teto.devGrantStats(player);
                }
            }
        }
    }

    private static void handleClaimNode(ClaimNodePayload payload, ServerPlayerEntity player) {
        TetoEntity teto = resolveOwnedTeto(player, payload.entityId());
        if (teto == null || player.squaredDistanceTo(teto) > 256.0D) {
            return;
        }
        teto.claimNode(player, payload.nodeId());
    }

    private static void handleOreUpgrade(OreUpgradePayload payload, ServerPlayerEntity player) {
        TetoEntity teto = resolveOwnedTeto(player, payload.entityId());
        if (teto == null || player.squaredDistanceTo(teto) > 64.0D || teto.isSleeping()) {
            return;
        }
        if (!payload.branchId().getNamespace().equals(com.tetogotchi.Tetogotchi.MOD_ID)) {
            return;
        }
        SkillBranch branch = SkillBranch.byId(payload.branchId().getPath());
        if (branch == null || !branch.isOreUpgradeable()) {
            return;
        }
        if (teto.progression().getLevel(branch) >= SkillBranch.MAX_LEVEL) {
            player.sendMessage(net.minecraft.text.Text.translatable("screen.tetogotchi.skills.maxed").formatted(net.minecraft.util.Formatting.GRAY), true);
            teto.syncToOwner(player);
            return;
        }
        int slot = payload.inventorySlot();
        if (slot < 0 || slot >= player.getInventory().size()) {
            return;
        }
        ItemStack stack = player.getInventory().getStack(slot);
        int xp = OreUpgradeTable.xpFor(stack);
        if (xp <= 0) {
            return;
        }
        stack.decrement(1);
        teto.onOreUpgrade(branch, xp, player);
        teto.syncToOwner(player);
    }

    private static TetoEntity resolveOwnedTeto(ServerPlayerEntity player, int entityId) {
        Entity entity = player.getEntityWorld().getEntityById(entityId);
        if (!(entity instanceof TetoEntity teto) || !teto.isAlive() || teto.isLeaving() || !teto.isOwner(player)) {
            return null;
        }
        return teto;
    }

    public static void sendData(ServerPlayerEntity player, TetoEntity teto) {
        if (!ServerPlayNetworking.canSend(player, SyncTetoDataPayload.ID)) {
            return;
        }
        TetogotchiData data = teto.progression();
        java.util.EnumMap<SkillBranch, Integer> xp = new java.util.EnumMap<>(SkillBranch.class);
        for (SkillBranch branch : SkillBranch.values()) {
            xp.put(branch, data.getXp(branch));
        }
        java.util.EnumMap<com.tetogotchi.progression.StatType, Integer> stats = new java.util.EnumMap<>(com.tetogotchi.progression.StatType.class);
        for (com.tetogotchi.progression.StatType type : com.tetogotchi.progression.StatType.values()) {
            stats.put(type, data.getStat(type));
        }
        String name = teto.getCustomName() != null ? teto.getCustomName().getString() : teto.getName().getString();
        ServerPlayNetworking.send(player, new SyncTetoDataPayload(teto.getId(), name, xp, stats,
                data.completedNodes(), data.readyNodes(), data.unlocks(), teto.companionHunger(), data.sonicTier()));
    }

    public static void sendState(ServerPlayerEntity player, TetoEntity teto) {
        if (!ServerPlayNetworking.canSend(player, SyncTetoStatePayload.ID)) {
            return;
        }
        ServerPlayNetworking.send(player, new SyncTetoStatePayload(teto.getId(), teto.mode().ordinal(),
                teto.visualAction().ordinal(), teto.actionTicks(), teto.boostTicks(), teto.boostTier(),
                teto.boostCooldown(), teto.syncedSonicTier(), teto.emotionJoy(), teto.emotionSadness(),
                teto.emotionOffense(), teto.emotionAnger(), teto.tiredTicks(), teto.isFlightMode() ? 1 : 0,
                teto.restTicks(), teto.isWeddingPending() ? 1 : 0, teto.isCalled() ? 1 : 0,
                teto.emotionShyness(), teto.diabetesTicks(), teto.boostBudget(), teto.maxBoostBudget(),
                teto.companionHunger(), teto.isRingGiven() ? 1 : 0, teto.currentWish(), teto.daysTogether(), teto.fatigue(), teto.hasHome(), teto.love()));
    }
}
