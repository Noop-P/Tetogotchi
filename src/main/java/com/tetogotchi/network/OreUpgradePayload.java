package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Client-to-server request to spend one ore from the player's own inventory on a branch.
 * The client sends only slot and branch id; the server checks the actual item against the
 * {@code tetogotchi:upgrade_ores} tag and computes XP from {@code OreUpgradeTable}.
 */
public record OreUpgradePayload(int entityId, int inventorySlot, Identifier branchId) implements CustomPayload {
    public static final Id<OreUpgradePayload> ID = new CustomPayload.Id<>(Tetogotchi.id("ore_upgrade"));
    public static final PacketCodec<RegistryByteBuf, OreUpgradePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, OreUpgradePayload::entityId,
            PacketCodecs.VAR_INT, OreUpgradePayload::inventorySlot,
            Identifier.PACKET_CODEC, OreUpgradePayload::branchId,
            OreUpgradePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
