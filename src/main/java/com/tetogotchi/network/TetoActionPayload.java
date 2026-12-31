package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Client-to-server request. The client only sends an intent id; every effect (ownership, inventory,
 * XP, damage, sleep) is re-validated on the server with the sender's real player instance.
 */
public record TetoActionPayload(int entityId, Action action) implements CustomPayload {
    public static final Id<TetoActionPayload> ID = new CustomPayload.Id<>(Tetogotchi.id("teto_action"));
    public static final PacketCodec<RegistryByteBuf, TetoActionPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, TetoActionPayload::entityId,
            PacketCodecs.VAR_INT, payload -> payload.action() == null ? Action.OPEN_INVENTORY.ordinal() : payload.action().ordinal(),
            (entityId, actionOrdinal) -> new TetoActionPayload(entityId, Action.byOrdinal(actionOrdinal))
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    public enum Action {
        OPEN_INVENTORY,
        REQUEST_DATA,
        CYCLE_MODE,
        SONIC_BOOST,
        TOGGLE_MOUNT,
        CALL,
        STOP,
        APOLOGIZE,
        SIGN_WEDDING,
        BUILD_PEN,
        TOGGLE_FLIGHT,
        ASK_KISS,
        HUG,
        GIVE_RING,
        DEFINE_HOME,
        DEV_PHRASE,
        DEV_READY_NEXT,
        DEV_COMPLETE_NEXT,
        DEV_GRANT_STATS,
        DEFINE_ROOM,
        GO_HOME,
        FLIRT,
        LONG_KISS,
        COOK,
        THROW_SNOW,
        SKATE_SPIN;

        public static Action byOrdinal(int ordinal) {
            Action[] values = values();
            if (ordinal < 0 || ordinal >= values.length) {
                return OPEN_INVENTORY;
            }
            return values[ordinal];
        }
    }
}
