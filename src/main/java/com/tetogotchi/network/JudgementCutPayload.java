package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;

public record JudgementCutPayload(int entityId) implements CustomPayload {
    public static final Id<JudgementCutPayload> ID = new Id<>(Tetogotchi.id("judgement_cut"));
    public static final PacketCodec<RegistryByteBuf, JudgementCutPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, JudgementCutPayload::entityId, JudgementCutPayload::new);

    @Override public Id<JudgementCutPayload> getId() { return ID; }

    public static void send(ServerPlayerEntity owner, int entityId) {
        if (owner.networkHandler != null && ServerPlayNetworking.canSend(owner, ID)) {
            ServerPlayNetworking.send(owner, new JudgementCutPayload(entityId));
        }
    }
}
