package com.tetogotchi.client;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.MathHelper;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Follow playback, including the separate celebration initiated by LastSurprise. */
public final class CountdownMouth {
    private static final Map<String,int[]> LINES = load();
    private static long onset;
    private static int[] line;
    private static int speaker = -1;
    private CountdownMouth() {}

    private static Map<String,int[]> load() {
        try (var stream = CountdownMouth.class.getResourceAsStream("/assets/tetogotchi/countdown_mouth.json")) {
            if (stream == null) throw new IOException("Missing countdown_mouth.json");
            var reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
            Map<String,int[]> data = new Gson().fromJson(reader, new TypeToken<Map<String,int[]>>() {});
            if (data == null || data.size()!=22 || data.values().stream().anyMatch(a -> a==null || a.length<2))
                throw new IOException("Invalid mouth timing data");
            return data;
        } catch (IOException | RuntimeException ex) {
            Tetogotchi.LOGGER.error("Cannot read countdown mouth timing",ex);
            return Map.of();
        }
    }

    static void register() {
        var client = MinecraftClient.getInstance();
        client.getSoundManager().registerListener((sound, set, range) -> {
            var id = sound.getId();
            if (!id.getNamespace().equals("tetogotchi") || client.player == null || client.world == null) return;
            int[] levels = LINES.get(id.getPath());
            if (levels == null || !(client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet)
                    || !pet.isOwner(client.player) || pet.isSleeping() || !pet.isAlive()) return;
            if (!sound.isRelative() && pet.squaredDistanceTo(sound.getX(),sound.getY(),sound.getZ()) > 2) return;
            speaker = pet.getId();
            onset = System.nanoTime();
            line = levels;
        });
    }

    static void reset() { line = null; speaker = -1; }

    static float sample(int[] levels, float ms) {
        if (ms<=0 || !Float.isFinite(ms) || ms >= (levels.length-2)*25) return 0;
        float frame = ms/25F+.5F;
        int i = (int)frame;
        float t = frame-i;
        return MathHelper.clamp(MathHelper.lerp(t*t*(3-2*t),levels[i],levels[i+1])/255F,0,1);
    }

    public static float opening(TetoEntity pet) {
        if (line==null || pet.getId()!=speaker || pet.isSleeping() || !pet.isAlive()) return 0;
        float ms = (System.nanoTime()-onset)/1_000_000F;
        if (ms >= (line.length-2)*25) { reset(); return 0; }
        return sample(line,ms);
    }
}
