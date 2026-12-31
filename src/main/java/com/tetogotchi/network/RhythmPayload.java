package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.RhythmGame;
import com.tetogotchi.entity.RhythmGame.Grade;
import com.tetogotchi.entity.RhythmGame.Score;
import com.tetogotchi.entity.TetoEntity;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Util;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Common payloads and server-thread session ownership. */
public final class RhythmPayload {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private RhythmPayload() {}

    public record Open(long session, int bpm, int firstMillis, int rounds) implements CustomPayload {
        public static final Id<Open> ID = new Id<>(Tetogotchi.id("rhythm_open"));
        static final PacketCodec<RegistryByteBuf, Open> CODEC = PacketCodec.tuple(
                PacketCodecs.LONG, Open::session, PacketCodecs.VAR_INT, Open::bpm,
                PacketCodecs.VAR_INT, Open::firstMillis, PacketCodecs.VAR_INT, Open::rounds, Open::new);

        @Override public Id<Open> getId() { return ID; }
    }

    /** The only client message. No client clock, beat index or claimed score. */
    public record Input(long session, int lane) implements CustomPayload {
        public static final int READY = RhythmGame.LANES;
        public static final int CANCEL = READY + 1;
        public static final Id<Input> ID = new Id<>(Tetogotchi.id("rhythm_input"));
        static final PacketCodec<RegistryByteBuf, Input> CODEC = PacketCodec.tuple(
                PacketCodecs.LONG, Input::session, PacketCodecs.VAR_INT, Input::lane, Input::new);

        @Override public Id<Input> getId() { return ID; }
    }

    public enum Status { PLAYING, FINISHED, CANCELLED }

    public record Update(long session, Score score, Status status) implements CustomPayload {
        public static final Id<Update> ID = new Id<>(Tetogotchi.id("rhythm_update"));
        private static final PacketCodec<RegistryByteBuf, Score> SCORE = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Score::judged, PacketCodecs.VAR_INT, Score::hits,
                PacketCodecs.VAR_INT, Score::combo, PacketCodecs.VAR_INT, Score::best,
                PacketCodecs.VAR_INT, Score::points,
                PacketCodecs.indexed(i -> Grade.values()[i], Grade::ordinal), Score::last, Score::new);
        static final PacketCodec<RegistryByteBuf, Update> CODEC = PacketCodec.tuple(
                PacketCodecs.LONG, Update::session, SCORE, Update::score,
                PacketCodecs.indexed(i -> Status.values()[i], Status::ordinal), Update::status, Update::new);

        @Override public Id<Update> getId() { return ID; }
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(Open.ID, Open.CODEC);
        PayloadTypeRegistry.playS2C().register(Update.ID, Update.CODEC);
        PayloadTypeRegistry.playC2S().register(Input.ID, Input.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Input.ID, (input, context) -> {
            ServerPlayerEntity owner = context.player();
            Session session = SESSIONS.get(owner.getUuid());
            if (session != null && session.owner == owner && session.id == input.session()) {
                session.input(input.lane());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (SESSIONS.isEmpty()) return;
            // Completion may itself trigger companion logic that cancels another session.
            for (Session session : List.copyOf(SESSIONS.values())) session.tick();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Session session = SESSIONS.get(handler.player.getUuid());
            if (session != null && session.owner == handler.player) {
                SESSIONS.remove(handler.player.getUuid());
                session.teto.endRhythm();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SESSIONS.clear());
    }

    public static boolean start(ServerPlayerEntity owner, TetoEntity teto, int bpm, int offsetMillis,
                                long elapsedTicks, long songTicks) {
        if (!eligible(owner, teto) || SESSIONS.containsKey(owner.getUuid())
                || !ServerPlayNetworking.canSend(owner, Open.ID) || !ServerPlayNetworking.canSend(owner, Update.ID)) {
            return false;
        }
        long id = ThreadLocalRandom.current().nextLong();
        RhythmGame game = RhythmGame.plan(id, bpm, offsetMillis, elapsedTicks, songTicks);
        if (game == null) return false;
        SESSIONS.put(owner.getUuid(), new Session(id, owner, teto, game));
        ServerPlayNetworking.send(owner, new Open(id, bpm, game.beatMillis(0), game.rounds()));
        return true;
    }

    private static boolean eligible(ServerPlayerEntity owner, TetoEntity teto) {
        return owner != null && teto != null && owner.isAlive() && !owner.isDisconnected() && !owner.isSpectator()
                && teto.isAlive() && owner.getEntityWorld() == teto.getEntityWorld() && teto.isOwner(owner)
                && owner.squaredDistanceTo(teto) <= 64.0;
    }

    private static Session sessionFor(TetoEntity teto) {
        if (teto == null || !(teto.getEntityWorld() instanceof ServerWorld)) return null;
        Session session = SESSIONS.get(teto.getOwnerUuid());
        return session != null && session.teto == teto ? session : null;
    }

    public static boolean playing(TetoEntity teto) {
        return sessionFor(teto) != null;
    }

    public static void cancel(TetoEntity teto) {
        Session session = sessionFor(teto);
        if (session != null) session.end(Status.CANCELLED);
    }

    private static final class Session {
        final long id;
        final ServerPlayerEntity owner;
        final TetoEntity teto;
        final RhythmGame game;
        final long sentAt = Util.getMeasuringTimeMs();
        long readyAt = -1;
        int reported, animatedBeat = -1;

        Session(long id, ServerPlayerEntity owner, TetoEntity teto, RhythmGame game) {
            this.id = id;
            this.owner = owner;
            this.teto = teto;
            this.game = game;
        }

        void input(int lane) {
            if (lane == Input.CANCEL) {
                end(Status.CANCELLED);
                return;
            }
            long now = Util.getMeasuringTimeMs();
            if (lane == Input.READY && readyAt == -1 && now - sentAt < game.beatMillis(0)) {
                // READY and each subsequent press travel back from the same screen.
                // Subtract their common path once; a repeated READY cannot move the beat grid.
                readyAt = Math.min(now, sentAt + RhythmGame.MAX_RTT_MS);
                teto.beginRhythm(id, game);
            } else if (readyAt != -1 && lane >= 0 && lane < RhythmGame.LANES) {
                game.press(lane, now - readyAt);
            }
        }

        void tick() {
            if (SESSIONS.get(owner.getUuid()) != this) return;
            long now = Util.getMeasuringTimeMs();
            if (!eligible(owner, teto) || (readyAt == -1 && now - sentAt >= game.beatMillis(0))) {
                end(Status.CANCELLED);
                return;
            }
            if (readyAt == -1) return;
            long elapsed = now - readyAt;
            int beat = game.nearestBeat(elapsed);
            if (beat >= 0 && beat < game.beats() && beat > animatedBeat && elapsed >= game.beatMillis(beat) - 100) {
                animatedBeat = beat;
                teto.rhythmBeat(game.lane(beat), RhythmGame.playerBeat(beat), Math.round(1200F / game.bpm()));
            }
            game.advance(elapsed);
            if (elapsed >= game.endMillis()) {
                end(Status.FINISHED);
            } else if (reported != game.score().judged()) {
                reported = game.score().judged();
                ServerPlayNetworking.send(owner, new Update(id, game.score(), Status.PLAYING));
            }
        }

        void end(Status status) {
            if (!SESSIONS.remove(owner.getUuid(), this)) return;
            teto.endRhythm();
            Score score = game.score();
            if (!owner.isDisconnected()) ServerPlayNetworking.send(owner, new Update(id, score, status));
            if (status == Status.FINISHED) {
                teto.rhythmResult(owner, score.won(game.total()), score.hits(), game.total());
            }
        }
    }
}
