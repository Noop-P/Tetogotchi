package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/** Client-to-server reward claim for a ready progression node; the server re-validates everything. */
public record ClaimNodePayload(int entityId, String nodeId) implements CustomPayload {
    public static final Id<ClaimNodePayload> ID = new CustomPayload.Id<>(Tetogotchi.id("claim_node"));
    public static final PacketCodec<RegistryByteBuf, ClaimNodePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, ClaimNodePayload::entityId,
            PacketCodecs.STRING, ClaimNodePayload::nodeId,
            ClaimNodePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
