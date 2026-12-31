package com.tetogotchi.entity;

import com.tetogotchi.item.TetoSpawnEggItem;
import com.tetogotchi.progression.TetogotchiData;
import com.tetogotchi.registry.TetogotchiEntities;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.SpawnReason;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.WorldProperties;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-only lifecycle for companions.
 *
 * Invariant: each player has at most one Teto; a final departure permanently reserves that slot. The manager
 * spawns a companion on first join, parks her next to the player on disconnect, brings her through
 * respawns and dimension changes, and resurrects a dead companion at the owner's respawn point
 * (bed / respawn anchor) or next to the owner when no respawn point is set.
 */
public final class TetoCompanionManager {
    private static final int RESPAWN_DELAY_TICKS = 60;
    private static final int AUDIT_INTERVAL = 40;
    private static final String OWNER_TAG_PREFIX = "tetogotchi_owner:";
    private static final Map<UUID, Long> PENDING_RESPAWNS = new HashMap<>();

    private TetoCompanionManager() {
    }

    public static void registerEvents() {
        TetoAttention.registerChat();
        TetoDialogue.register();
        TetoFireworks.register();
        RinkSurface.register();
        DiaryGuard.register();
        TetoSolitude.register();
        TetoMutualCare.register();
        ServerEntityEvents.ENTITY_LOAD.register(TetoCompanionManager::onEntityLoad);
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof TetoEntity teto && !teto.isRemoved() && teto.bond.leaving()) {
                TetoRegistryState.get(world.getServer()).saveDeparture(teto);
            }
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof TetoEntity teto) || !teto.bond.leaving());
        // SpawnEggItem.use on fluids bypasses useOnBlock. Right-clicking an unowned Teto can also tame her.
        UseItemCallback.EVENT.register((player, world, hand) -> player.getStackInHand(hand).getItem() instanceof TetoSpawnEggItem
                && reserved(world, player.getUuid()) ? ActionResult.FAIL : ActionResult.PASS);
        UseEntityCallback.EVENT.register((player, world, hand, target, hit) -> target instanceof TetoEntity
                && reserved(world, player.getUuid()) ? ActionResult.FAIL : ActionResult.PASS);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                server.execute(() -> onPlayerJoin(handler.player)));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                server.execute(() -> onPlayerDisconnect(handler.player)));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> onPlayerRespawn(newPlayer));
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
                onPlayerChangedWorld(player));
        ServerTickEvents.END_SERVER_TICK.register(TetoCompanionManager::tickServer);
    }

    // ---------------------------------------------------------------------------------------------
    // Player lifecycle
    // ---------------------------------------------------------------------------------------------

    public static void onPlayerJoin(ServerPlayerEntity player) {
        MinecraftServer server = player.getEntityWorld().getServer();
        if (server == null || player.isSpectator()) {
            return;
        }
        TetoRegistryState state = TetoRegistryState.get(server);
        TetoRegistryState.CompanionRecord record = state.getOrCreateRecord(player.getUuid(),
                player.getEntityWorld().getRegistryKey(), player.getBlockPos());
        LastSurprise.unlock(player,state,record);
        if (record.hasDeparture()) {
            if (record.departed()) {
                record.page().send(player);
                pruneDuplicates(server, player.getUuid(), null);
            }
            return;
        }
        TetoEntity companion = findCompanionToUse(server, record, player.getUuid());
        if (companion != null) {
            TetoEntity active = bringCompanion(player, companion, false);
            if (active != null) {
                state.setCompanion(player.getUuid(), active.getUuid(), worldKey(active), active.getBlockPos());
                pruneDuplicates(server, player.getUuid(), active);
                active.syncToOwner(player);
                active.dialogue.resume(player);
                return;
            }
        }
        if (record.needsRespawn()) {
            reviveFor(player, true);
            return;
        }
        BlockPos spot = findNearbySpot(player.getEntityWorld(), player.getBlockPos(), 3, false);
        spawnCompanion(player, player.getEntityWorld(), spot);
    }

    public static void onPlayerRespawn(ServerPlayerEntity player) {
        MinecraftServer server = player.getEntityWorld().getServer();
        if (server == null || player.isSpectator()) {
            return;
        }
        TetoRegistryState state = TetoRegistryState.get(server);
        TetoRegistryState.CompanionRecord record = state.getOrCreateRecord(player.getUuid(),
                player.getEntityWorld().getRegistryKey(), player.getBlockPos());
        PENDING_RESPAWNS.remove(player.getUuid());
        if (record.hasDeparture()) {
            pauseDeparture(server, state, record);
            return;
        }
        TetoEntity companion = findCompanionToUse(server, record, player.getUuid());
        if (companion != null) {
            TetoEntity active = bringCompanion(player, companion, true);
            if (active != null) {
                state.setCompanion(player.getUuid(), active.getUuid(), worldKey(active), active.getBlockPos());
                pruneDuplicates(server, player.getUuid(), active);
                active.syncToOwner(player);
                return;
            }
        }
        reviveFor(player, false);
    }

    public static void onPlayerChangedWorld(ServerPlayerEntity player) {
        MinecraftServer server = player.getEntityWorld().getServer();
        if (server == null || player.isSpectator()) {
            return;
        }
        TetoRegistryState state = TetoRegistryState.get(server);
        TetoRegistryState.CompanionRecord record = state.getOrCreateRecord(player.getUuid(),
                player.getEntityWorld().getRegistryKey(), player.getBlockPos());
        if (record.hasDeparture()) {
            pauseDeparture(server, state, record);
            return;
        }
        TetoEntity companion = findCompanionToUse(server, record, player.getUuid());
        if (companion != null) {
            TetoEntity active = bringCompanion(player, companion, true);
            if (active != null) {
                state.setCompanion(player.getUuid(), active.getUuid(), worldKey(active), active.getBlockPos());
                pruneDuplicates(server, player.getUuid(), active);
                active.syncToOwner(player);
                return;
            }
        }
        BlockPos spot = findNearbySpot(player.getEntityWorld(), player.getBlockPos(), 3, false);
        spawnCompanion(player, player.getEntityWorld(), spot);
    }

    public static void onPlayerDisconnect(ServerPlayerEntity player) {
        MinecraftServer server = player.getEntityWorld().getServer();
        if (server == null) {
            return;
        }
        TetoRegistryState state = TetoRegistryState.get(server);
        TetoRegistryState.CompanionRecord record = state.record(player.getUuid());
        if (record == null || record.departed()) {
            return;
        }
        if (record.hasDeparture()) {
            pauseDeparture(server, state, record);
            return;
        }
        TetoEntity companion = findCompanionToUse(server, record, player.getUuid());
        if (companion == null) {
            return;
        }
        TetoEntity active = bringCompanion(player, companion, true);
        if (active != null) {
            state.setCompanion(player.getUuid(), active.getUuid(), worldKey(active), active.getBlockPos());
        }
    }

    /** Server tick: delayed resurrection of dead companions plus a periodic one-player-one-companion audit. */
    public static void tickServer(MinecraftServer server) {
        TetoRegistryState state = TetoRegistryState.get(server);
        long now = server.getTicks();
        Iterator<Map.Entry<UUID, Long>> iterator = PENDING_RESPAWNS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Long> entry = iterator.next();
            if (now < entry.getValue()) {
                continue;
            }
            ServerPlayerEntity owner = server.getPlayerManager().getPlayer(entry.getKey());
            if (owner == null) {
                continue;
            }
            iterator.remove();
            TetoRegistryState.CompanionRecord record = state.record(entry.getKey());
            if (record != null && record.needsRespawn() && !owner.isSpectator()) {
                reviveFor(owner, true);
            }
        }
        if (now % AUDIT_INTERVAL != 0L) {
            return;
        }
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            TetoRegistryState.CompanionRecord record = state.record(player.getUuid());
            if (record != null && record.hasDeparture()) {
                if (!record.departed()) auditDeparture(player, record);
                continue;
            }
            if (player.isSpectator()) {
                continue;
            }
            if (record == null) {
                onPlayerJoin(player);
                continue;
            }
            if (record.needsRespawn()) {
                PENDING_RESPAWNS.putIfAbsent(player.getUuid(), now + RESPAWN_DELAY_TICKS);
                continue;
            }
            if (record.companionUuid() == null) {
                onPlayerJoin(player);
                continue;
            }
            TetoEntity loaded = findLoadedByUuid(server, record.companionUuid());
            if (loaded != null && loaded.isAlive() && loaded.isOwnerUuid(player.getUuid())) {
                if (loaded.getEntityWorld() instanceof ServerWorld world) {
                    state.updatePosition(player.getUuid(), world.getRegistryKey(), loaded.getBlockPos());
                }
                pruneDuplicates(server, player.getUuid(), loaded);
            }
        }
    }

    // A checkpoint protects the inventory if the owner leaves simulation range. Only vanilla may
    // reload the original walking entity; we never materialize the stored NBT as another companion.
    private static boolean reserved(World world, UUID owner) {
        if (!(world instanceof ServerWorld level)) return false;
        var record = TetoRegistryState.get(level.getServer()).record(owner);
        return record != null && record.hasDeparture();
    }

    private static void pauseDeparture(MinecraftServer server, TetoRegistryState state, TetoRegistryState.CompanionRecord record) {
        if (record.companionUuid() == null) return;
        var walking = findLoadedByUuid(server, record.companionUuid());
        if (walking == null || !walking.isOwnerUuid(record.owner) || !walking.bond.leaving()) return;
        walking.getNavigation().stop();
        walking.setVelocity(0, walking.getVelocity().y, 0);
        state.saveDeparture(walking);
    }

    private static void onEntityLoad(Entity entity, ServerWorld world) {
        if (!(entity instanceof TetoEntity teto) || teto.getOwnerUuid() == null) return;
        var server = world.getServer();
        var state = TetoRegistryState.get(server);
        var record = state.record(teto.getOwnerUuid());
        if (record == null) return;
        if (teto.getUuid().equals(record.companionUuid()) && world.getRegistryKey().equals(record.dimension())
                && teto.progression.romanceRejected() && record.departureTick() >= 0) {
            // Chunk and overworld saves can land on different ticks. Never roll back a closed window.
            var current = NbtWriteView.create(ErrorReporter.EMPTY);
            teto.bond.write(current);
            if (current.getNbt().getInt("TetoLeaveTicks", -1) < record.departureTick()) {
                teto.bond.read(NbtReadView.create(ErrorReporter.EMPTY, world.getRegistryManager(), record.departureSnapshot()));
            }
        }
        if (teto.bond.leaving() && teto.getUuid().equals(record.companionUuid())
                && world.getRegistryKey().equals(record.dimension())) {
            teto.setCanPickUpLoot(false);
            state.saveDeparture(teto);
        } else if (record.hasDeparture()) {
            // Tracking can start while vanilla is iterating the section. Defer structural changes.
            teto.setAiDisabled(true);
            teto.setCanPickUpLoot(false);
            teto.setInvulnerable(true);
            server.send(server.createTask(() -> { if (!teto.isRemoved()) teto.discard(); }));
        }
    }

    private static void auditDeparture(ServerPlayerEntity player, TetoRegistryState.CompanionRecord record) {
        // A missing entity, owner death, spectator mode or a different dimension cannot spend shared ticks.
        if (!record.canArchive()) return;
        var server = serverOf(player);
        var world = server.getWorld(record.dimension());
        if (world != null && world.getEntity(record.companionUuid()) instanceof TetoEntity teto
                && teto.isOwnerUuid(player.getUuid()) && teto.bond.leaving()) {
            if (world == player.getEntityWorld() && !player.isSpectator()
                    && (player.age < 100 || world.shouldTickEntityAt(teto.getBlockPos()))) return;
            finishDeparture(teto);
        } else if (player.age >= 100 && TetoRegistryState.get(server).finishDeparture(player.getUuid())) {
            record.page().send(player);
            // Allow normal chunk/entity loading after login, without requesting a single chunk.
            pruneDuplicates(server, player.getUuid(), null);
        }
    }

    static boolean canStartDeparture(TetoEntity teto, ServerWorld world) {
        var record = TetoRegistryState.get(world.getServer()).record(teto.getOwnerUuid());
        return teto.progression.romanceRejected() && record != null && !record.hasDeparture() && !record.needsRespawn()
                && teto.getUuid().equals(record.companionUuid()) && world.getEntity(teto.getUuid()) == teto
                && world.getRegistryKey().equals(record.dimension());
    }

    static void startDeparture(TetoEntity teto) {
        var server = ((ServerWorld) teto.getEntityWorld()).getServer();
        PENDING_RESPAWNS.remove(teto.getOwnerUuid());
        TetoRegistryState.get(server).saveDeparture(teto);
        pruneDuplicates(server, teto.getOwnerUuid(), teto);
    }

    static void finishDeparture(TetoEntity teto) {
        var server = ((ServerWorld) teto.getEntityWorld()).getServer();
        var state = TetoRegistryState.get(server);
        UUID owner = teto.getOwnerUuid();
        if (!state.saveDeparture(teto) || !state.finishDeparture(owner)) return;
        state.record(owner).page().send(server.getPlayerManager().getPlayer(owner));
        PENDING_RESPAWNS.remove(owner);
        teto.discard();
        pruneDuplicates(server, owner, null);
    }

    // ---------------------------------------------------------------------------------------------
    // Death, resurrection and spawn egg
    // ---------------------------------------------------------------------------------------------

    public static void onCompanionDeath(TetoEntity teto, @Nullable UUID owner) {
        if (owner == null || !teto.isOwnerUuid(owner) || !(teto.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        MinecraftServer server = world.getServer();
        if (server == null) {
            return;
        }
        TetoRegistryState state = TetoRegistryState.get(server);
        var record = state.record(owner);
        if (record != null && record.hasDeparture()) {
            // Called before vanilla drops equipment. A stale copy must never replace the archive.
            if (teto.getUuid().equals(record.companionUuid()) && teto.bond.leaving()) finishDeparture(teto);
            else if (!teto.isRemoved()) teto.discard();
            return;
        }
        if (!state.markDead(owner, teto)) return;
        PENDING_RESPAWNS.put(owner, (long) server.getTicks() + RESPAWN_DELAY_TICKS);
        if (server.getPlayerManager().getPlayer(owner) instanceof ServerPlayerEntity player) {
            player.sendMessage(Text.translatable("message.tetogotchi.companion_fallen", RESPAWN_DELAY_TICKS / 20).formatted(Formatting.RED), true);
        }
    }

    private static void reviveFor(ServerPlayerEntity owner, boolean atSpawnPoint) {
        SpawnTarget target = atSpawnPoint
                ? resolveReviveTarget(owner)
                : new SpawnTarget(owner.getEntityWorld(), findNearbySpot(owner.getEntityWorld(), owner.getBlockPos(), 3, false));
        if (spawnCompanion(owner, target.world(), target.pos()) == null) return;
        owner.sendMessage(Text.translatable("message.tetogotchi.companion_arrived").formatted(Formatting.LIGHT_PURPLE), true);
    }

    /** Spawn egg: restores the player's single companion at the clicked spot instead of creating duplicates. */
    @Nullable
    public static TetoEntity spawnOrRestoreForEgg(ServerPlayerEntity player, ServerWorld world, BlockPos clickedPos) {
        MinecraftServer server = serverOf(player);
        TetoRegistryState state = TetoRegistryState.get(server);
        TetoRegistryState.CompanionRecord record = state.getOrCreateRecord(player.getUuid(), world.getRegistryKey(), clickedPos);
        if (record.hasDeparture()) return null;
        PENDING_RESPAWNS.remove(player.getUuid());
        BlockPos spot = findNearbySpot(world, clickedPos, 3, false);
        TetoEntity companion = findCompanionToUse(server, record, player.getUuid());
        if (record.hasDeparture() || (companion != null && companion.bond.leaving())) return null;
        if (companion != null) {
            if (companion.solitude.active() && companion.getEntityWorld() == world) {
                companion.solitude.askForSpace(player);
                return companion;
            }
            TetoEntity active = bringCompanionTo(world, companion, spot, player.getYaw(), false);
            if (active != null) {
                state.setCompanion(player.getUuid(), active.getUuid(), world.getRegistryKey(), active.getBlockPos());
                pruneDuplicates(server, player.getUuid(), active);
                active.syncToOwner(player);
                return active;
            }
        }
        return spawnCompanion(player, world, spot);
    }

    // ---------------------------------------------------------------------------------------------
    // Movement between player and world
    // ---------------------------------------------------------------------------------------------

    /** Teleports/transfers an existing companion next to the owner and returns the active instance. */
    @Nullable
    public static TetoEntity bringCompanion(ServerPlayerEntity owner, TetoEntity companion, boolean resetFollow) {
        if (!companion.isOwnerUuid(owner.getUuid()) || companion.isRemoved() || companion.bond.leaving()
                || reserved(owner.getEntityWorld(), owner.getUuid())) return null;
        if (companion.solitude.active() && companion.getEntityWorld() == owner.getEntityWorld()) return companion;
        ServerWorld world = owner.getEntityWorld();
        BlockPos spot = findNearbySpot(world, owner.getBlockPos(), 3, false);
        return bringCompanionTo(owner, companion, world, spot, resetFollow);
    }

    @Nullable
    private static TetoEntity bringCompanionTo(ServerPlayerEntity owner, TetoEntity companion, ServerWorld targetWorld,
                                               BlockPos feetPos, boolean resetFollow) {
        wakeAndDismount(companion);
        if (companion.getEntityWorld() != targetWorld || companion.isRemoved()) {
            return transferToWorld(companion, targetWorld, feetPos, owner.getYaw(), resetFollow);
        }
        parkCompanion(companion, centerOf(feetPos), owner.getYaw(), resetFollow);
        return companion;
    }

    @Nullable
    private static TetoEntity bringCompanionTo(ServerWorld targetWorld, TetoEntity companion, BlockPos feetPos, float yaw, boolean resetFollow) {
        wakeAndDismount(companion);
        if (companion.getEntityWorld() != targetWorld || companion.isRemoved()) {
            return transferToWorld(companion, targetWorld, feetPos, yaw, resetFollow);
        }
        parkCompanion(companion, centerOf(feetPos), yaw, resetFollow);
        return companion;
    }

    private static void parkCompanion(TetoEntity companion, Vec3d spot, float yaw, boolean resetFollow) {
        companion.stopBoost();
        companion.refreshPositionAndAngles(spot.x, spot.y, spot.z, yaw, 0.0F);
        companion.setVelocity(Vec3d.ZERO);
        companion.fallDistance = 0.0F;
        companion.clearSleepingPosition();
        companion.setPose(EntityPose.STANDING);
        companion.setNoGravity(false);
        if (resetFollow) {
            companion.setMode(TetoMode.FOLLOW);
            companion.setHealth(companion.getMaxHealth());
        }
    }

    @Nullable
    private static TetoEntity transferToWorld(TetoEntity old, ServerWorld targetWorld, BlockPos feetPos, float yaw, boolean resetFollow) {
        wakeAndDismount(old);
        NbtWriteView writeView = NbtWriteView.create(ErrorReporter.EMPTY, targetWorld.getRegistryManager());
        old.writeCustomData(writeView);
        UUID ownerUuid = old.getOwnerUuid();
        TetoMode oldMode = old.mode();
        old.discard();
        TetoEntity fresh = TetogotchiEntities.TETO.create(targetWorld, SpawnReason.MOB_SUMMONED);
        if (fresh == null) {
            return null;
        }
        fresh.readCustomData(NbtReadView.create(ErrorReporter.EMPTY, targetWorld.getRegistryManager(), writeView.getNbt()));
        if (ownerUuid != null) {
            fresh.setOwnerUuid(ownerUuid);
        }
        fresh.setMode(resetFollow ? TetoMode.FOLLOW : oldMode);
        fresh.clearSleepingPosition();
        fresh.setPose(EntityPose.STANDING);
        fresh.setNoGravity(false);
        Vec3d spot = centerOf(feetPos);
        fresh.refreshPositionAndAngles(spot.x, spot.y, spot.z, yaw, 0.0F);
        fresh.setVelocity(Vec3d.ZERO);
        fresh.fallDistance = 0.0F;
        fresh.setHealth(fresh.getMaxHealth());
        targetWorld.spawnEntity(fresh);
        return fresh;
    }

    private static void wakeAndDismount(TetoEntity companion) {
        if (companion.isSleeping()) {
            companion.wakeUpFromBed();
        }
        List<Entity> passengers = new ArrayList<>(companion.getPassengerList());
        for (Entity passenger : passengers) {
            passenger.stopRiding();
        }
    }

    /** Used by the follow goal when the companion falls too far behind: brings her next to the owner. */
    public static void recallCompanion(ServerPlayerEntity owner, TetoEntity companion, boolean resetFollow) {
        MinecraftServer server = serverOf(owner);
        TetoRegistryState state = TetoRegistryState.get(server);
        var record = state.record(owner.getUuid());
        if (record != null && (record.hasDeparture() || record.needsRespawn() || (record.companionUuid() != null
                && !record.companionUuid().equals(companion.getUuid())))) return;
        TetoEntity active = bringCompanion(owner, companion, resetFollow);
        if (active != null) {
            state.setCompanion(owner.getUuid(), active.getUuid(), worldKey(active), active.getBlockPos());
            pruneDuplicates(server, owner.getUuid(), active);
            active.syncToOwner(owner);
        }
    }

    @Nullable
    public static TetoEntity spawnCompanion(ServerPlayerEntity owner, ServerWorld world, BlockPos feetPos) {
        TetoRegistryState state = TetoRegistryState.get(world.getServer());
        var record = state.getOrCreateRecord(owner.getUuid(), world.getRegistryKey(), feetPos);
        if (record.hasDeparture()) return null;
        TetoEntity companion = TetogotchiEntities.TETO.create(world, SpawnReason.MOB_SUMMONED);
        if (companion == null) {
            throw new IllegalStateException("Entity type tetogotchi:teto is not registered");
        }
        companion.setOwner(owner);
        companion.setTamed(true, false);
        companion.setMode(TetoMode.FOLLOW);
        Vec3d spot = centerOf(feetPos);
        companion.refreshPositionAndAngles(spot.x, spot.y, spot.z, owner.getYaw(), 0.0F);
        companion.setHeadYaw(owner.getYaw());
        companion.setBodyYaw(owner.getYaw());
        companion.setVelocity(Vec3d.ZERO);
        companion.fallDistance = 0.0F;
        companion.addCommandTag(ownerTag(owner.getUuid()));
        boolean pending = record.needsRespawn();
        restorePendingProgression(companion, record);
        if (!world.spawnEntity(companion)) return null;
        state.setCompanion(owner.getUuid(), companion.getUuid(), world.getRegistryKey(), companion.getBlockPos());
        pruneDuplicates(world.getServer(), owner.getUuid(), companion);
        companion.syncToOwner(owner);
        if (pending) companion.dialogue.resume(owner);
        world.spawnParticles(net.minecraft.particle.ParticleTypes.PORTAL, companion.getX(), companion.getY() + 1.0D, companion.getZ(),
                12, 0.25D, 0.5D, 0.25D, 0.05D);
        world.playSound(null, companion.getX(), companion.getY(), companion.getZ(),
                SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.NEUTRAL, 0.45F, 1.45F);
        return companion;
    }

    public static void restorePendingProgression(TetoEntity companion, TetoRegistryState.CompanionRecord record) {
        if (!record.needsRespawn() || !companion.isOwnerUuid(record.owner)) return;
        var progression = record.progressionSnapshot();
        if (progression != null) companion.applyProgressionData(TetogotchiData.fromNbt(progression));
        var personal = record.respawnSnapshot();
        if (personal != null) {
            companion.readRespawnData(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, personal));
            if (personal.getBoolean("ReturnDiary", false)) companion.diary.restoreBook();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Lookup, spawn point resolution and cleanup
    // ---------------------------------------------------------------------------------------------

    @Nullable
    private static TetoEntity findCompanionToUse(MinecraftServer server, TetoRegistryState.CompanionRecord record, UUID ownerId) {
        // A leftover duplicate cannot replace a pending snapshot, including on disconnect.
        if (record.hasDeparture() || record.needsRespawn()) return null;
        UUID companionId = record.companionUuid();
        if (companionId != null) {
            TetoEntity found = findLoadedByUuid(server, companionId);
            if (found == null && record.dimension() != null && record.lastPos() != null) {
                ServerWorld world = server.getWorld(record.dimension());
                if (world != null) {
                    // Load the recorded chunk once so an unloaded companion is recovered instead of duplicated.
                    world.getChunk(record.lastPos().getX() >> 4, record.lastPos().getZ() >> 4);
                    found = findLoadedByUuid(server, companionId);
                }
            }
            if (found != null && found.isAlive() && found.isOwnerUuid(ownerId)) {
                found.addCommandTag(ownerTag(ownerId));
                return found;
            }
        }
        for (ServerWorld world : server.getWorlds()) {
            for (Entity entity : world.iterateEntities()) {
                if (entity instanceof TetoEntity teto && teto.isAlive() && teto.isOwnerUuid(ownerId)) {
                    teto.addCommandTag(ownerTag(ownerId));
                    return teto;
                }
            }
        }
        return null;
    }

    @Nullable
    static TetoEntity loaded(ServerPlayerEntity owner) {
        MinecraftServer server = serverOf(owner);
        var record = TetoRegistryState.get(server).record(owner.getUuid());
        if (record == null || record.hasDeparture() || record.companionUuid() == null) return null;
        TetoEntity teto = findLoadedByUuid(server, record.companionUuid());
        return teto != null && teto.isAlive() && teto.isOwner(owner) ? teto : null;
    }

    public static boolean dreaming(ServerPlayerEntity owner) {
        if (!owner.canResetTimeBySleeping() || !owner.getEntityWorld().getServer().isSingleplayer()) return false;
        TetoEntity pet = loaded(owner);
        return pet != null && pet.dream.interrupt(owner);
    }

    public static void slept(ServerPlayerEntity owner, long before, long after) {
        if (!owner.canResetTimeBySleeping() || owner.isSpectator()) return;
        TetoEntity teto = loaded(owner);
        if (teto != null) teto.life.morning(owner, before, after);
    }

    @Nullable
    private static TetoEntity findLoadedByUuid(MinecraftServer server, UUID companionId) {
        for (ServerWorld world : server.getWorlds()) {
            Entity entity = world.getEntity(companionId);
            if (entity instanceof TetoEntity teto) {
                return teto;
            }
        }
        return null;
    }

    private static void pruneDuplicates(MinecraftServer server, UUID ownerId, @Nullable TetoEntity keep) {
        List<TetoEntity> duplicates = new ArrayList<>();
        for (ServerWorld world : server.getWorlds()) {
            for (Entity entity : world.iterateEntities()) {
                if (entity instanceof TetoEntity teto && teto != keep && !teto.isRemoved() && teto.isOwnerUuid(ownerId)) {
                    duplicates.add(teto);
                }
            }
        }
        duplicates.forEach(TetoEntity::discard);
    }

    private record SpawnTarget(ServerWorld world, BlockPos pos) {
    }

    /** Bed / respawn anchor if it still exists in its recorded dimension, otherwise next to the owner. */
    private static SpawnTarget resolveReviveTarget(ServerPlayerEntity owner) {
        MinecraftServer server = serverOf(owner);
        ServerPlayerEntity.Respawn respawn = owner.getRespawn();
        if (respawn != null) {
            WorldProperties.SpawnPoint spawnPoint = respawn.respawnData();
            BlockPos bedPos = spawnPoint.getPos();
            ServerWorld bedWorld = server.getWorld(spawnPoint.getDimension());
            if (bedWorld != null && isValidRespawnPoint(bedWorld, bedPos)) {
                bedWorld.getChunk(bedPos.getX() >> 4, bedPos.getZ() >> 4);
                return new SpawnTarget(bedWorld, findNearbySpot(bedWorld, bedPos, 3, false));
            }
        }
        return new SpawnTarget(owner.getEntityWorld(), findNearbySpot(owner.getEntityWorld(), owner.getBlockPos(), 3, false));
    }

    private static boolean isValidRespawnPoint(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof RespawnAnchorBlock) {
            return true;
        }
        if (state.getBlock() instanceof BedBlock) {
            BlockPos other = pos.offset(BedBlock.getDirection(world, pos));
            return world.getBlockState(other).getBlock() instanceof BedBlock;
        }
        return false;
    }

    /**
     * Finds a safe feet position around origin. The origin block itself is tried last so the companion
     * appears beside the player/bed rather than inside them.
     */
    public static BlockPos findNearbySpot(ServerWorld world, BlockPos origin, int radius, boolean allowCenter) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0 && !allowCenter) {
                    continue;
                }
                if (dx * dx + dz * dz > radius * radius + radius) {
                    continue;
                }
                BlockPos spot = safeStandAt(world, origin.add(dx, 0, dz));
                if (spot == null) {
                    continue;
                }
                double distance = dx * dx + dz * dz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = spot;
                }
            }
        }
        if (best != null) {
            return best;
        }
        BlockPos center = safeStandAt(world, origin);
        if (center != null) {
            return center;
        }
        BlockPos up = safeStandAt(world, origin.up());
        if (up != null) {
            return up;
        }
        return world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, origin);
    }

    @Nullable
    private static BlockPos safeStandAt(ServerWorld world, BlockPos origin) {
        for (int offset = 0; offset <= 2; offset++) {
            BlockPos feet = origin.up(offset);
            if (feet.getY() <= world.getBottomY() + 1 || feet.getY() >= world.getTopYInclusive() - 2) {
                continue;
            }
            if (!world.getWorldBorder().contains(feet)) {
                continue;
            }
            BlockPos below = feet.down();
            boolean solidFloor = !world.getBlockState(below).getCollisionShape(world, below).isEmpty();
            boolean space = world.getBlockState(feet).getCollisionShape(world, feet).isEmpty()
                    && world.getBlockState(feet.up()).getCollisionShape(world, feet.up()).isEmpty();
            if (solidFloor && space) {
                return feet.toImmutable();
            }
        }
        return null;
    }

    private static Vec3d centerOf(BlockPos pos) {
        return new Vec3d((double) pos.getX() + 0.5D, pos.getY(), (double) pos.getZ() + 0.5D);
    }

    private static RegistryKey<World> worldKey(Entity entity) {
        return entity.getEntityWorld().getRegistryKey();
    }

    private static String ownerTag(UUID owner) {
        return OWNER_TAG_PREFIX + owner;
    }

    private static MinecraftServer serverOf(ServerPlayerEntity player) {
        MinecraftServer server = player.getEntityWorld().getServer();
        if (server == null) {
            throw new IllegalStateException("Player is not attached to a server");
        }
        return server;
    }
}

