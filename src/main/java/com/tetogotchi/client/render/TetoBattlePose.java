package com.tetogotchi.client.render;

import com.tetogotchi.entity.RhythmGame;
import net.minecraft.util.math.MathHelper;

/** Blend neighbouring accents at render frequency. The player's four counts are a continuous clap. */
final class TetoBattlePose {
    private record Accent(float side, float level, float right, float left, float open) {}
    private static final Accent[] MOVES = {
        new Accent(-1, 0, -0.56F, -1.30F, 0.12F), new Accent(0, -1, -0.69F, -0.74F, 0.29F),
        new Accent(0, 1, -2.42F, -2.29F, 0.48F), new Accent(1, 0, -1.30F, -0.56F, 0.12F)
    };
    private static final Accent CLAP = new Accent(0, 0, -1.39F, -1.39F, 0);
    private static final Accent REST = new Accent(0, 0, 0, 0, 0);

    private TetoBattlePose() {}

    private static Accent at(RhythmGame game, int beat) {
        if (beat < 0 || beat >= game.beats()) return REST;
        return RhythmGame.playerBeat(beat) ? CLAP : MOVES[game.lane(beat)];
    }

    static boolean play(TetoEntityModel m, RhythmGame game, long elapsed, TetoPoseAnimator.Drill d) {
        float phase = (elapsed - game.beatMillis(0)) * (game.bpm() / 60000F);
        if (phase < -1 || phase >= game.beats()) return false;
        int index = MathHelper.floor(phase);
        float f = phase - index;
        float t = f * f * (3 - 2 * f);
        Accent a = at(game, index), b = at(game, index + 1);
        float side = MathHelper.lerp(t, a.side, b.side);
        float level = MathHelper.lerp(t, a.level, b.level);
        float opening = MathHelper.lerp(t, a.open, b.open);
        float clap = MathHelper.lerp(t, a == CLAP ? 1 : 0, b == CLAP ? 1 : 0);
        float pulse = (1 + MathHelper.cos(2 * (float)Math.PI * f)) * 0.5F;
        float cross = clap * (0.08F + 0.45F * pulse);
        float weight = a == REST ? t : b == REST ? 1 - t : 1;
        var root = m.getRootPart();
        root.originX += 2.2F * side;
        root.originY += -1.95F * level + 0.42F * pulse * weight;
        m.body.roll = -0.23F * side;
        m.body.pitch = -0.14F * level;
        m.head.pitch += -0.29F * level + 0.15F * pulse * weight;
        m.head.roll -= 0.18F * side;
        m.head.yaw += 0.38F * side;
        m.rightArm.pitch = MathHelper.lerp(t, a.right, b.right);
        m.leftArm.pitch = MathHelper.lerp(t, a.left, b.left);
        m.rightArm.roll = opening + 1.24F * Math.max(0, -side);
        m.leftArm.roll = -opening - 1.24F * Math.max(0, side);
        m.rightArm.yaw = -cross - 0.54F * Math.max(0, side);
        m.leftArm.yaw = cross + 0.54F * Math.max(0, -side);
        m.leftLeg.pitch += 0.48F * Math.max(0, level);
        m.rightLeg.pitch += 0.55F * Math.min(0, level);
        m.rightLeg.roll += 0.18F * weight + 0.19F * side;
        m.leftLeg.roll -= 0.18F * weight - 0.19F * side;
        d.swayAdd += 0.28F * side;
        d.liftAdd += 0.19F * level;
        return true;
    }
}
