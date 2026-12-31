package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;

/** The server supplies the next page. The client acknowledges only the page it opened. */
public record DeparturePage(boolean cruelty, int index) implements CustomPayload {
    private static final String[] PARTING = {"game", "soul", "mod"};
    private static final String[] CRUELTY = {"good", "soul", "game", "today", "crime", "abuse", "sweet", "can", "mod", "villain", "last"};
    public static final Id<DeparturePage> ID = new Id<>(Tetogotchi.id("departure_page"));
    public static final PacketCodec<RegistryByteBuf, DeparturePage> CODEC = PacketCodec.tuple(
            PacketCodecs.BOOLEAN, DeparturePage::cruelty, PacketCodecs.VAR_INT, DeparturePage::index, DeparturePage::new);

    public DeparturePage { index = Math.clamp(index, 0, (cruelty ? CRUELTY : PARTING).length - 1); }
    @Override public Id<DeparturePage> getId() { return ID; }
    public String key() { return "screen.tetogotchi.departure." + (cruelty ? CRUELTY : PARTING)[index]; }
    public DeparturePage next() { return new DeparturePage(cruelty, index + 1); }
    public void send(ServerPlayerEntity owner) {
        if (owner != null && owner.networkHandler != null && ServerPlayNetworking.canSend(owner, ID))
            ServerPlayNetworking.send(owner, this);
    }
}
