package com.tetogotchi.network;

import com.tetogotchi.Tetogotchi;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

/** One server-issued attempt. Coordinates are local to the play area, independent of GUI scale. */
public record CookingPayload(int entityId, long turnId, BlockPos station, Kind kind, int step, int target)
        implements CustomPayload {
    public enum Kind { FIRE, POT, OVEN }

    public CookingPayload {
        if (kind == null || station == null || step < 1 || step > 2 || target < 32 || target > 51)
            throw new IllegalArgumentException("Invalid cooking turn");
    }

    public CookingPayload(int entityId, long turnId, BlockPos station, boolean pot, int step, int target) {
        this(entityId, turnId, station, pot ? Kind.POT : Kind.FIRE, step, target);
    }

    public boolean pot() { return kind == Kind.POT; }

    public static final Id<CookingPayload> ID = new Id<>(Tetogotchi.id("cooking_turn"));
    static final PacketCodec<RegistryByteBuf, CookingPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, CookingPayload::entityId, PacketCodecs.LONG, CookingPayload::turnId,
            BlockPos.PACKET_CODEC, CookingPayload::station,
            PacketCodecs.indexed(i -> Kind.values()[i], Kind::ordinal), CookingPayload::kind,
            PacketCodecs.VAR_INT, CookingPayload::step, PacketCodecs.VAR_INT, CookingPayload::target, CookingPayload::new);

    @Override public Id<CookingPayload> getId() { return ID; }

    public static final int DURATION = 64;
    public static final int WIDTH = 256;
    private static final int HALF_WINDOW = 6;
    public static final int RADIUS = HALF_WINDOW * WIDTH / DURATION;
    public static final int TRACK_HEIGHT = 26, HUB = 43, INNER = 18, OUTER = 40;
    public static final int VENTS = 5, PITCH = 50, INSET = 8, VENT_WIDTH = 40, VENT_HEIGHT = 44;
    public static final int INVALID = -3;

    public String action() {
        return switch (kind) {
            case FIRE -> step == 1 ? "turn" : "lift";
            case POT -> step == 1 ? "stir" : "ladle";
            case OVEN -> step == 1 ? "damper" : "tray";
        };
    }

    /** One revolution is WIDTH units, clockwise from twelve o'clock. */
    public static double radians(int angle) { return angle * (2 * Math.PI / WIDTH); }

    private int rotate(int angle) { return pot() ? Math.floorMod(angle + (int) turnId, WIDTH) : angle; }

    public int marker(double elapsed) {
        int column = (int) Math.clamp(elapsed * WIDTH / DURATION, 0, WIDTH - 1);
        return rotate(step == 1 ? column : WIDTH - 1 - column);
    }

    public int center() { return rotate((step == 1 ? target : DURATION - target) * WIDTH / DURATION); }

    public int vent() { return Math.floorMod(turnId, VENTS); }

    /** Height relative to the centre line. The second stage cools from above. */
    public double heat(int index, double elapsed) {
        int offset = Math.floorMod(index - vent() + 2, VENTS) - 2;
        return (elapsed - target + offset * 9) * (step == 1 ? 1 : -1);
    }

    public boolean onTime(double elapsed) { return elapsed >= target - HALF_WINDOW && elapsed < target + HALF_WINDOW; }

    /** The bar keeps its original 0..255 range. For the other boards row and column share a VarInt. */
    public int point(int x, int y) {
        if (x < 0 || x >= WIDTH || y < 0) return INVALID;
        if (kind == Kind.FIRE) return y < TRACK_HEIGHT ? x : INVALID;
        if (pot()) {
            if (y > HUB + OUTER) return INVALID;
            int dx = x - HUB, dy = y - HUB, r2 = dx * dx + dy * dy;
            if (r2 < INNER * INNER || r2 > OUTER * OUTER) return INVALID;
        } else if (y >= VENT_HEIGHT || x < INSET || (x - INSET) % PITCH >= VENT_WIDTH) return INVALID;
        return y * WIDTH + x;
    }

    public boolean clickable(int position) {
        return position >= 0 && point(position % WIDTH, position / WIDTH) == position;
    }

    public boolean inside(int position) {
        if (!clickable(position)) return false;
        int x = position % WIDTH;
        if (kind == Kind.OVEN) return (x - INSET) / PITCH == vent();
        if (!pot()) return x >= center() - RADIUS && x < center() + RADIUS;
        double angle = Math.atan2(x - HUB, HUB - position / WIDTH) * WIDTH / (2 * Math.PI);
        int delta = Math.floorMod((int) Math.floor(angle) - center() + WIDTH / 2, WIDTH) - WIDTH / 2;
        return delta >= -RADIUS && delta < RADIUS;
    }

    public Outcome judge(long elapsed, int position) {
        if (elapsed >= DURATION) return Outcome.TIMEOUT;
        if (elapsed < target - HALF_WINDOW) return Outcome.EARLY;
        if (!onTime(elapsed)) return Outcome.LATE;
        return inside(position) ? Outcome.HIT : Outcome.OUTSIDE;
    }

    /** No client clock, chosen station type, target or grade is accepted. */
    public record Input(int entityId, long turnId, BlockPos station, int position) implements CustomPayload {
        public static final int READY = -1, CANCEL = -2;
        public int column() { return position < 0 ? position : position % WIDTH; }
        public static final Id<Input> ID = new Id<>(Tetogotchi.id("cooking_input"));
        static final PacketCodec<RegistryByteBuf, Input> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Input::entityId, PacketCodecs.LONG, Input::turnId,
                BlockPos.PACKET_CODEC, Input::station, PacketCodecs.VAR_INT, Input::position, Input::new);

        @Override public Id<Input> getId() { return ID; }
    }

    public enum Outcome { HIT, EARLY, LATE, OUTSIDE, TIMEOUT, CANCELLED }

    public record Result(long turnId, Outcome outcome) implements CustomPayload {
        public static final Id<Result> ID = new Id<>(Tetogotchi.id("cooking_result"));
        static final PacketCodec<RegistryByteBuf, Result> CODEC = PacketCodec.tuple(
                PacketCodecs.LONG, Result::turnId,
                PacketCodecs.indexed(i -> Outcome.values()[i], Outcome::ordinal), Result::outcome, Result::new);

        @Override public Id<Result> getId() { return ID; }
    }
}
