package com.tetogotchi.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.tetogotchi.Tetogotchi;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.MathHelper;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Client-only preferences (kept separate from the server config): UI scale for the Teto screens. */
public final class TetogotchiClientConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final float MIN_SCALE = 0.8F;
    private static final float MAX_SCALE = 1.4F;
    private static final float STEP = 0.1F;
    private static final int GAUGE_COUNT = TetoGauges.values().length;
    private static final int ALL_GAUGES = (1 << GAUGE_COUNT) - 1;

    private static boolean loaded;
    private static boolean pinkEffects = true;
    private static boolean showHud;
    private static int hudMask = ALL_GAUGES;
    private static float uiScale = 1.0F;

    private TetogotchiClientConfig() {
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("tetogotchi-client.json");
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = path();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Data data = GSON.fromJson(reader, Data.class);
            if (data != null) {
                pinkEffects = data.pinkEffects;
                showHud = data.showHud;
                // Preserve the saved choices and enable only newly added gauges by default.
                int savedBits = (1 << Math.clamp(data.hudGaugeCount, 8, GAUGE_COUNT)) - 1;
                hudMask = (data.hudMask & savedBits) | (ALL_GAUGES & ~savedBits);
                uiScale = MathHelper.clamp(data.uiScale, MIN_SCALE, MAX_SCALE);
            }
        } catch (IOException | JsonParseException exception) {
            Tetogotchi.LOGGER.warn("Could not read client config, using defaults", exception);
        }
    }

    private static void save() {
        try {
            Files.createDirectories(path().getParent());
            try (Writer writer = Files.newBufferedWriter(path(), StandardCharsets.UTF_8)) {
                Data data = new Data();
                data.uiScale = uiScale;
                data.pinkEffects = pinkEffects;
                data.showHud = showHud;
                data.hudMask = hudMask;
                data.hudGaugeCount = GAUGE_COUNT;
                GSON.toJson(data, writer);
            }
        } catch (IOException exception) {
            Tetogotchi.LOGGER.warn("Could not save client config", exception);
        }
    }

    public static float uiScale() {
        ensureLoaded();
        return uiScale;
    }

    public static float menuScale(int width, int height) {
        float preferred = 0.8F * uiScale();
        return Math.min(preferred, Math.min(width / 400F, height / 250F));
    }

    public static void stepScale(int direction) {
        ensureLoaded();
        float next = Math.round((uiScale + STEP * Math.signum(direction)) * 100.0F) / 100.0F;
        float clamped = MathHelper.clamp(next, MIN_SCALE, MAX_SCALE);
        if (clamped != uiScale) {
            uiScale = clamped;
            save();
        }
    }

    public static void resetScale() {
        ensureLoaded();
        if (uiScale != 1.0F) {
            uiScale = 1.0F;
            save();
        }
    }

    static boolean pinkEffects() {
        ensureLoaded();
        return pinkEffects;
    }

    static void toggleEffects() {
        ensureLoaded();
        pinkEffects = !pinkEffects;
        save();
    }

    public static boolean showHud() { ensureLoaded(); return showHud; }
    public static void showHud(boolean enabled) { ensureLoaded(); showHud = enabled; save(); }
    public static boolean visible(int index) { ensureLoaded(); return (hudMask & (1 << index)) != 0; }
    public static void toggleGauge(int index) { ensureLoaded(); hudMask ^= 1 << index; save(); }

    private static final class Data {
        boolean showHud;
        int hudMask = ALL_GAUGES;
        int hudGaugeCount = 8; // Configs written before Love have no count.
        boolean pinkEffects = true;
        float uiScale = 1.0F;
    }
}
