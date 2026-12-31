package com.tetogotchi;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server-authoritative gameplay limits. The file is generated in {@code config/tetogotchi.json}.
 * Speed values are expressed in blocks per server tick (20 ticks = 1 second).
 */
public final class TetogotchiConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static TetogotchiConfig instance = new TetogotchiConfig();

    public double sonicTier1BlocksPerTick = 0.95D;
    public double sonicTier2BlocksPerTick = 1.65D;
    public double absoluteMaxBoostBlocksPerTick = 2.0D;
    public int sonicTier1DurationTicks = 80;
    public int sonicTier2DurationTicks = 100;
    public int sonicTier1CooldownTicks = 180;
    public int sonicTier2CooldownTicks = 140;
    public boolean allowSonicFlight = true;
    public boolean ownerNightmares = true;
    public boolean winterSnow = true;
    public boolean newYearFireworks = true;
    public double pickupRadius = 4.5D;
    public double maxCompanionDistance = 12.0D;
    public int petCooldownTicks = 15;
    public int feedCooldownTicks = 25;
    /** Total boost budget before Teto gets exhausted (60 seconds by default). */
    public int sonicMaxBoostTicks = 1200;
    /** Exhaustion after the boost budget runs out (30 seconds by default). */
    public int sonicTiredTicks = 600;
    /** Time the rider has to dismount after Teto asks before being thrown off (5 seconds). */
    public int sonicDismountGraceTicks = 100;
    /** Multiplies the configured boost speed (server-side control over boost strength). */
    public double sonicSpeedMultiplier = 1.0D;
    /** Multiplies steering sensitivity while boosting or flying. */
    public double sonicControlMultiplier = 1.0D;
    /** Movement speed multiplier while exhausted. */
    public double tiredSpeedMultiplier = 0.5D;
    public double mountJumpVelocity = 0.42D;
    public double doubleJumpVelocity = 0.72D;
    public double hyperJumpVelocity = 0.62D;
    public int hyperJumpChargeTicks = 20;
    public double flightSpeed = 0.55D;
    public double flightAscendSpeed = 0.32D;

    private TetogotchiConfig() {
    }

    public static TetogotchiConfig get() {
        return instance;
    }

    public static void load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("tetogotchi.json");
        TetogotchiConfig loaded = new TetogotchiConfig();
        if (Files.exists(path)) {
            try (Reader reader = Files.newBufferedReader(path)) {
                TetogotchiConfig parsed = GSON.fromJson(reader, TetogotchiConfig.class);
                if (parsed != null) {
                    loaded = parsed;
                }
            } catch (IOException | RuntimeException exception) {
                Tetogotchi.LOGGER.error("Could not read {}; defaults are used", path, exception);
            }
        }
        loaded.sanitize();
        instance = loaded;
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path)) {
                GSON.toJson(loaded, writer);
            }
        } catch (IOException exception) {
            Tetogotchi.LOGGER.error("Could not write {}", path, exception);
        }
    }

    private void sanitize() {
        absoluteMaxBoostBlocksPerTick = clamp(absoluteMaxBoostBlocksPerTick, 0.2D, 2.5D);
        sonicTier1BlocksPerTick = clamp(sonicTier1BlocksPerTick, 0.1D, absoluteMaxBoostBlocksPerTick);
        sonicTier2BlocksPerTick = clamp(sonicTier2BlocksPerTick, sonicTier1BlocksPerTick, absoluteMaxBoostBlocksPerTick);
        sonicTier1DurationTicks = Math.clamp(sonicTier1DurationTicks, 20, 600);
        sonicTier2DurationTicks = Math.clamp(sonicTier2DurationTicks, 20, 600);
        sonicTier1CooldownTicks = Math.clamp(sonicTier1CooldownTicks, 20, 2400);
        sonicTier2CooldownTicks = Math.clamp(sonicTier2CooldownTicks, 20, 2400);
        pickupRadius = clamp(pickupRadius, 1.5D, 12.0D);
        maxCompanionDistance = clamp(maxCompanionDistance, 4.0D, 24.0D);
        petCooldownTicks = Math.clamp(petCooldownTicks, 0, 200);
        feedCooldownTicks = Math.clamp(feedCooldownTicks, 0, 200);
        sonicMaxBoostTicks = Math.clamp(sonicMaxBoostTicks, 20, 24000);
        sonicTiredTicks = Math.clamp(sonicTiredTicks, 20, 12000);
        sonicDismountGraceTicks = Math.clamp(sonicDismountGraceTicks, 10, 1200);
        sonicSpeedMultiplier = clamp(sonicSpeedMultiplier, 0.25D, 2.0D);
        sonicControlMultiplier = clamp(sonicControlMultiplier, 0.25D, 2.5D);
        tiredSpeedMultiplier = clamp(tiredSpeedMultiplier, 0.2D, 1.0D);
        // Upgrade the old default pair without changing deliberately tuned settings.
        if (mountJumpVelocity == 0.62D && hyperJumpVelocity == 1.25D) {
            mountJumpVelocity = 0.42D;
            hyperJumpVelocity = 0.62D;
        }
        mountJumpVelocity = clamp(mountJumpVelocity, 0.25D, 1.2D);
        doubleJumpVelocity = clamp(doubleJumpVelocity, 0.25D, 1.4D);
        hyperJumpVelocity = clamp(hyperJumpVelocity, 0.4D, 2.2D);
        hyperJumpChargeTicks = Math.clamp(hyperJumpChargeTicks, 5, 100);
        flightSpeed = clamp(flightSpeed, 0.15D, 1.5D);
        flightAscendSpeed = clamp(flightAscendSpeed, 0.05D, 0.8D);
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    public double speedForTier(int tier) {
        double requested = (tier >= 2 ? sonicTier2BlocksPerTick : sonicTier1BlocksPerTick) * sonicSpeedMultiplier;
        return Math.max(0.0D, Math.min(requested, absoluteMaxBoostBlocksPerTick));
    }

    public int durationForTier(int tier) {
        return tier >= 2 ? sonicTier2DurationTicks : sonicTier1DurationTicks;
    }

    public int cooldownForTier(int tier) {
        return tier >= 2 ? sonicTier2CooldownTicks : sonicTier1CooldownTicks;
    }
}
