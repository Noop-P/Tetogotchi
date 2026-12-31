package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;

public record AffectionPayload(int entityId) implements CustomPayload {
    public static final Id<AffectionPayload> ID = new Id<>(Tetogotchi.id("affection"));
    public static final PacketCodec<RegistryByteBuf, AffectionPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, AffectionPayload::entityId, AffectionPayload::new);

    @Override public Id<AffectionPayload> getId() { return ID; }

    public static void send(ServerPlayerEntity owner, int entityId) {
        if (ServerPlayNetworking.canSend(owner, ID)) ServerPlayNetworking.send(owner, new AffectionPayload(entityId));
    }
}
