package com.tetogotchi.entity;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.world.LightType;

/** The owner chooses both beds. A quest reward never changes a saved address. */
final class TetoHome {
    private final TetoEntity teto;
    private GlobalPos home, room;
    private boolean asked;
    private int nextWarning;

    TetoHome(TetoEntity teto) { this.teto = teto; }

    void write(WriteView view) {
        if (home != null) view.put("TetoHome", GlobalPos.CODEC, home);
        if (room != null) view.put("TetoRoom", GlobalPos.CODEC, room);
        view.putBoolean("TetoRoomAsked", asked);
    }

    void read(ReadView view) {
        home = view.read("TetoHome", GlobalPos.CODEC).orElse(null);
        room = view.read("TetoRoom", GlobalPos.CODEC).filter(this::separateBed).orElse(null);
        asked = view.getBoolean("TetoRoomAsked", room != null);
    }

    boolean defined() { return home != null; }

    boolean usePantry(ServerPlayerEntity owner, java.util.function.Predicate<net.minecraft.block.entity.ChestBlockEntity> use) {
        if (!teto.isOwner(owner) || !teto.newYear.host(owner) || home == null
                || home.dimension() != owner.getEntityWorld().getRegistryKey() || !home.pos().isWithinDistance(owner.getEntityPos(),64)
                || !owner.getEntityWorld().isChunkLoaded(home.pos()) || !teto.rest.valid(home.pos(), false)) return false;
        var world = owner.getEntityWorld();
        for (var pos : BlockPos.iterateOutwards(home.pos(),10,4,10)) {
            if (!world.isChunkLoaded(pos) || !world.getBlockState(pos).isOf(net.minecraft.block.Blocks.CHEST)
                    || !IceRink.allowed(owner,teto,pos) || net.minecraft.block.ChestBlock.isChestBlocked(world,pos)
                    || !(world.getBlockEntity(pos) instanceof net.minecraft.block.entity.ChestBlockEntity chest)
                    || chest.isLocked() || chest.getLootTable() != null) continue;
            if (use.test(chest)) { chest.markDirty(); return true; }
        }
        return false;
    }

    Text address() {
        return home == null ? Text.translatable("chat.tetogotchi.memory_no_home")
                : Text.translatable("chat.tetogotchi.memory_home", home.pos().toShortString(), home.dimension().getValue().toString());
    }

    private boolean separateBed(GlobalPos bed) {
        return home != null && home.dimension().equals(bed.dimension()) && !home.pos().equals(bed.pos())
                && home.pos().getSquaredDistance(bed.pos()) <= 24 * 24;
    }

    private boolean allowed(ServerPlayerEntity owner) {
        return !teto.solitude.active() && teto.isAlive() && owner.isAlive() && !owner.isSpectator() && teto.isOwner(owner)
                && owner.getEntityWorld() == teto.getEntityWorld() && teto.squaredDistanceTo(owner) <= 576;
    }

    void mark(ServerPlayerEntity owner, boolean personal) {
        if (!allowed(owner)) return;
        ServerWorld world = owner.getEntityWorld();
        BlockPos head = teto.rest.nearest(owner.getBlockPos(), 4, false, null);
        if (head == null) {
            owner.sendMessage(Text.translatable("message.tetogotchi.home_no_bed"), true);
            return;
        }
        GlobalPos bed = GlobalPos.create(world.getRegistryKey(), head);
        if (personal) {
            if (!separateBed(bed) || !teto.rest.valid(home.pos(), false) || !teto.rest.valid(head, true)) {
                owner.sendMessage(Text.translatable("message.tetogotchi.room_invalid"), true);
                return;
            }
            room = bed;
            asked = true;
            teto.sayChat("room_ready");
        } else {
            if (!bed.equals(home)) room = null;
            home = bed;
            owner.sendMessage(Text.translatable("message.tetogotchi.home_defined", head.toShortString()), true);
            if (!asked) {
                asked = true;
                teto.sayChat("room_ask");
            }
            checkMilestone();
        }
        teto.rest.cancelRoute();
        teto.syncToOwner(owner);
    }

    void checkMilestone() {
        if (!teto.canDefineRomanceHome() || !(teto.getOwner() instanceof ServerPlayerEntity owner)
                || !allowed(owner) || teto.isSleeping()) return;
        ServerWorld world = owner.getEntityWorld();
        if (home != null && home.dimension().equals(world.getRegistryKey()) && home.pos().isWithinDistance(owner.getEntityPos(), 12)
                && teto.rest.valid(home.pos(), false) && world.getLightLevel(LightType.BLOCK, home.pos()) >= 8) {
            teto.completeRomanceHome(world, home.pos());
        } else if (teto.houseHintCooldown <= 0 && !teto.dialogue.busy()) {
            teto.houseHintCooldown = TetoEntity.DAY_TICKS;
            teto.dialogue.pause();
            teto.sayChat("house_hint");
        }
    }

    BlockPos destination(boolean sleep) {
        if (home == null || !home.dimension().equals(teto.getEntityWorld().getRegistryKey()) || !teto.rest.valid(home.pos(), false)) return null;
        if (room != null && teto.rest.valid(room.pos(), true)) return room.pos();
        if (!sleep || teto.rest.valid(home.pos(), true)) return home.pos();
        return teto.rest.nearest(home.pos(), TetoEntity.BED_SEARCH_RADIUS, true, null);
    }

    void go(ServerPlayerEntity owner) {
        if (!allowed(owner)) return;
        if (teto.isSleeping() || teto.isResting() || teto.isOffended() || teto.hasPassengers() || teto.hasVehicle()
                || teto.isBoosting() || teto.isFrightened() || teto.isEscapingFluid() || teto.isOnFire()
                || teto.getTarget() != null || teto.life.dating() || teto.buildingPen()) {
            owner.sendMessage(Text.translatable("message.tetogotchi.home_busy"), true);
            return;
        }
        teto.calledTicks = teto.regroupTicks = 0;
        teto.rest.cancelRoute();
        teto.setMode(TetoMode.FOLLOW);
        teto.rest.seek(true);
    }

    void unavailable(boolean command) {
        if (command || teto.age >= nextWarning) {
            nextWarning = teto.age + 1200;
            if (teto.getOwner() instanceof ServerPlayerEntity owner) {
                owner.sendMessage(Text.translatable(home == null ? "message.tetogotchi.home_missing"
                        : !home.dimension().equals(teto.getEntityWorld().getRegistryKey()) ? "message.tetogotchi.home_dimension"
                        : "message.tetogotchi.home_blocked"), false);
            }
        }
        if (command) teto.setMode(TetoMode.STAY);
    }
}
