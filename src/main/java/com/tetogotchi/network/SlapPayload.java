package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Direction at contact, including turns during the wind-up. */
public record SlapPayload(boolean right) implements CustomPayload {
    public static final Id<SlapPayload> ID = new Id<>(Tetogotchi.id("slap"));
    public static final PacketCodec<RegistryByteBuf, SlapPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.BOOLEAN, SlapPayload::right, SlapPayload::new);

    @Override public Id<SlapPayload> getId() { return ID; }

    public static boolean fromRight(float yaw, Vec3d relative) {
        double angle = Math.toRadians(yaw);
        return -relative.x * Math.cos(angle) - relative.z * Math.sin(angle) > 0.001;
    }

    public static void send(ServerPlayerEntity target, Vec3d source) {
        if (target.networkHandler != null && ServerPlayNetworking.canSend(target, ID)) {
            ServerPlayNetworking.send(target, new SlapPayload(fromRight(target.getYaw(), source.subtract(target.getEntityPos()))));
        }
    }
}
