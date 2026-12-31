package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import net.minecraft.world.World;

/**
 * Pure helper functions for the stylized "Mach 2" boost. The boost is NOT real Mach 2
 * (686 m/s): Minecraft moves entities in ticks, so this is a bounded, eased stylized afterburner
 * that respects the chunk/world-border limits from {@link TetogotchiConfig}.
 */
public final class TetoBoostPhysics {
    /** Vanilla speed of sound is approximately 343 blocks/s = 17.15 blocks/tick; the boost is a gameplay tier, not literal Mach. */
    public static final int STYLIZED_MACH_TIER = 2;
    public static final double MAX_HORIZONTAL_RATIO = 0.92D;
    public static final double MIN_VERTICAL_CEILING_MARGIN = 24.0D;

    private TetoBoostPhysics() {
    }

    /** Speed cap from config, additionally clamped so callers can never exceed the configured absolute maximum. */
    public static double cappedSpeed(int tier, TetogotchiConfig config) {
        double max = config.absoluteMaxBoostBlocksPerTick;
        double requested = config.speedForTier(tier);
        return Math.max(0.0D, Math.min(requested, max));
    }

    /** Easing curve for the three-tick launch ramp: 0.45, 0.76, 1.0. */
    public static double rampFactor(int boostTicksElapsed) {
        return switch (Math.clamp(boostTicksElapsed, 0, 2)) {
            case 0 -> 0.45D;
            case 1 -> 0.76D;
            default -> 1.0D;
        };
    }

    /** True when the position is inside the world border, >= 2 blocks above the void threshold and below the ceiling margin. */
    public static boolean isWithinSafeBounds(World world, double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return false;
        }
        double margin = Math.max(2.0D, MAX_HORIZONTAL_RATIO * 8.0D);
        boolean insideHorizontal = world.getWorldBorder().contains(x - margin, z - margin)
                && world.getWorldBorder().contains(x + margin, z + margin);
        return insideHorizontal && y >= world.getBottomY() + 2.0D && y <= world.getTopYInclusive() + MIN_VERTICAL_CEILING_MARGIN;
    }

    /** Clamps horizontal velocity to the given cap, preserving direction; returns the clamped vector components. */
    public static double[] clampHorizontal(double vx, double vz, double maxSpeed) {
        double length = Math.sqrt(vx * vx + vz * vz);
        if (!Double.isFinite(length) || length <= maxSpeed || length <= 1.0E-9D) {
            return new double[]{Double.isFinite(vx) ? vx : 0.0D, Double.isFinite(vz) ? vz : 0.0D};
        }
        double scale = maxSpeed / length;
        return new double[]{vx * scale, vz * scale};
    }

    /** Returns true when the entity would enter an unloaded chunk at the proposed position (chunk load guard). */
    public static boolean wouldEnterUnloadedChunk(World world, double x, double z) {
        int chunkX = ((int) Math.floor(x)) >> 4;
        int chunkZ = ((int) Math.floor(z)) >> 4;
        return !world.isChunkLoaded(chunkX, chunkZ);
    }
}
