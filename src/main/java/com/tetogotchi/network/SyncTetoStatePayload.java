package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Server-to-client lightweight state for HUD and animations: mode, action, boost, mood scales and
 * transient flags (exhaustion, flight mode, rest request, wedding paper, call command).
 * Love is 0..100 while Romance is unlocked, or -1 while hidden.
 */
public record SyncTetoStatePayload(int entityId, int mode, int action, int actionTicks,
                                   int boostTicks, int boostTier, int cooldown, int sonicTier,
                                   int joy, int sadness, int offense, int anger,
                                   int tiredTicks, int flightMode, int restTicks,
                                   int weddingPending, int called,
                                   int shyness, int diabetesTicks, int boostBudget, int maxBoostBudget,
                                   int hunger, int ringGiven, String wish, int togetherDays, int fatigue, boolean hasHome,
                                   int love) implements CustomPayload {
    public static final Id<SyncTetoStatePayload> ID = new CustomPayload.Id<>(Tetogotchi.id("sync_state"));
    public static final PacketCodec<RegistryByteBuf, SyncTetoStatePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, SyncTetoStatePayload::entityId,
            PacketCodecs.NBT_COMPOUND, SyncTetoStatePayload::toNbt,
            SyncTetoStatePayload::fromNbt
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putInt("mode", this.mode);
        nbt.putInt("action", this.action);
        nbt.putInt("actionTicks", this.actionTicks);
        nbt.putInt("boostTicks", this.boostTicks);
        nbt.putInt("boostTier", this.boostTier);
        nbt.putInt("cooldown", this.cooldown);
        nbt.putInt("sonicTier", this.sonicTier);
        nbt.putInt("joy", this.joy);
        nbt.putInt("sadness", this.sadness);
        nbt.putInt("offense", this.offense);
        nbt.putInt("anger", this.anger);
        nbt.putInt("tiredTicks", this.tiredTicks);
        nbt.putInt("flightMode", this.flightMode);
        nbt.putInt("restTicks", this.restTicks);
        nbt.putInt("weddingPending", this.weddingPending);
        nbt.putInt("called", this.called);
        nbt.putInt("shyness", this.shyness);
        nbt.putInt("diabetesTicks", this.diabetesTicks);
        nbt.putInt("boostBudget", this.boostBudget);
        nbt.putInt("maxBoostBudget", this.maxBoostBudget);
        nbt.putInt("hunger", this.hunger);
        nbt.putInt("ringGiven", this.ringGiven);
        nbt.putString("wish", this.wish != null ? this.wish : "");
        nbt.putInt("togetherDays", this.togetherDays);
        nbt.putInt("fatigue", this.fatigue);
        nbt.putBoolean("hasHome", this.hasHome);
        nbt.putInt("love", this.love);
        return nbt;
    }

    private static SyncTetoStatePayload fromNbt(int entityId, NbtCompound nbt) {
        return new SyncTetoStatePayload(entityId, nbt.getInt("mode", 0), nbt.getInt("action", 0), nbt.getInt("actionTicks", 0),
                nbt.getInt("boostTicks", 0), nbt.getInt("boostTier", 0), nbt.getInt("cooldown", 0), nbt.getInt("sonicTier", 0),
                Math.clamp(nbt.getInt("joy", 0), 0, 100), Math.clamp(nbt.getInt("sadness", 0), 0, 100),
                Math.clamp(nbt.getInt("offense", 0), 0, 100), Math.clamp(nbt.getInt("anger", 0), 0, 100),
                Math.max(0, nbt.getInt("tiredTicks", 0)), nbt.getInt("flightMode", 0), Math.max(0, nbt.getInt("restTicks", 0)),
                nbt.getInt("weddingPending", 0), nbt.getInt("called", 0),
                Math.clamp(nbt.getInt("shyness", 0), 0, 100), Math.max(0, nbt.getInt("diabetesTicks", 0)),
                Math.max(0, nbt.getInt("boostBudget", 0)), Math.max(0, nbt.getInt("maxBoostBudget", 0)),
                Math.clamp(nbt.getInt("hunger", 0), 0, 20), nbt.getInt("ringGiven", 0),
                nbt.getString("wish", ""), Math.max(0, nbt.getInt("togetherDays", 0)),
                Math.clamp(nbt.getInt("fatigue", 0), 0, 100), nbt.getBoolean("hasHome", false),
                Math.clamp(nbt.getInt("love", -1), -1, 100));
    }
}
