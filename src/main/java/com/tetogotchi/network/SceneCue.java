package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;

public record SceneCue(int entityId,int kind,int ticks) implements CustomPayload {
    public static final int GRIEF=1, THOUGHT=2, CLEAR=3, PHOTO=4;
    public static final Id<SceneCue> ID=new Id<>(Tetogotchi.id("scene_cue"));
    public static final PacketCodec<RegistryByteBuf,SceneCue> CODEC=PacketCodec.tuple(
            PacketCodecs.VAR_INT,SceneCue::entityId,PacketCodecs.VAR_INT,SceneCue::kind,PacketCodecs.VAR_INT,SceneCue::ticks,SceneCue::new);
    @Override public Id<SceneCue> getId() { return ID; }
    public static void send(ServerPlayerEntity owner,int entityId,int kind,int ticks) {
        if(owner.networkHandler!=null && ServerPlayNetworking.canSend(owner,ID))
            ServerPlayNetworking.send(owner,new SceneCue(entityId,kind,ticks));
    }
}
