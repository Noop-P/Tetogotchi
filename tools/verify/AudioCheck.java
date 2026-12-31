package com.tetogotchi.entity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.TetogotchiData;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.client.sound.OggAudioStream;
import net.minecraft.client.sound.SoundEntry;
import net.minecraft.client.sound.SoundEntryDeserializer;
import net.minecraft.registry.Registries;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

public final class AudioCheck {
    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void run() throws IOException {
        var root = Path.of("src/main/resources/assets/tetogotchi");
        var json = JsonParser.parseString(Files.readString(root.resolve("sounds.json"))).getAsJsonObject();
        var gson = new GsonBuilder().registerTypeAdapter(SoundEntry.class, new SoundEntryDeserializer()).create();
        var files = new HashSet<Path>();
        TetoSound.initialize();
        expect(json.size() == TetoSound.values().length, "Event count");
        for (var cue : TetoSound.values()) {
            var id = cue.event.value().id();
            expect(cue.range >= 24 && cue.gain >= 0.85F && cue.gain <= 1, "audibility " + id);
            expect(Registries.SOUND_EVENT.get(id) == cue.event.value(), id.toString());
            var entry = gson.fromJson(json.get(id.getPath()), SoundEntry.class);
            expect(entry.getSubtitle().equals("subtitles.tetogotchi." + id.getPath().substring(5).replaceFirst("_en$","")), "Subtitle " + id);
            if (cue == TetoSound.SHOUT) expect(entry.getSounds().size() == 2, "Shout variants");
            for (var sample : entry.getSounds()) {
                var file = root.resolve(sample.getLocation().getPath());
                expect(files.add(file) && sample.getAttenuation() == cue.range, file.toString());
                try (var stream = new OggAudioStream(Files.newInputStream(file))) {
                    expect(stream.getFormat().getChannels() == 1 && stream.getFormat().getSampleRate() == 48000,
                            "Format " + file);
                    expect(stream.readAll().remaining() > 40000, "Short buffer " + file);
                }
            }
        }
        expect(files.size() == 54, "Missing variants");
        for (int i=0;i<=10;i++) {
            var ru=TetoSound.countdown(i,"ru_ru");
            var en=TetoSound.countdown(i,"en_us");
            expect(en==TetoSound.countdown(i,"en_gb") && en.name().equals(ru.name()+"_EN"),"language pair "+i);
        }
        int checked = 0;
        for (TetoAction action : TetoAction.values()) {
            if (!action.name().contains("KISS") && action != TetoAction.GOODNIGHT_CHEEK
                    && action != TetoAction.GOODNIGHT_LIPS) continue;
            if (action.contact() <= 0) continue;
            for (boolean tired : new boolean[]{false, true}) {
                expect(TetoAudio.contact(action, false, tired) == null, "Locked kiss cue: " + action);
                expect(TetoAudio.contact(action, true, tired) == TetoSound.KISS, "Missing kiss cue: " + action);
                checked += 2;
            }
        }
        expect(checked >= 40, "Uncovered kiss gestures");
        expect(TetoAudio.contact(TetoAction.HUG, false, false) == TetoSound.GIFT, "Friendly hug");
        expect(TetoAudio.contact(TetoAction.HUG, true, false) == TetoSound.SIGH, "Close hug");
        expect(TetoAudio.contact(TetoAction.PET, false, true) == TetoSound.BREATH, "Tired pet");
        var data = new TetogotchiData();
        var branch = SkillBranch.MINING;
        data.setSkillXp(branch, branch.xpForLevel(1));
        expect(!data.consumeLevelUp(), "Replay on load");
        data.addSkillXp(branch, branch.xpForLevel(2));
        data.addSkillXp(branch, Integer.MAX_VALUE);
        expect(data.getLevel(branch) == SkillBranch.MAX_LEVEL && data.consumeLevelUp() && !data.consumeLevelUp(), "XP batch");
        System.out.println("AudioCheck: " + json.size() + " events, " + files.size() + " Minecraft OGG decodes, "
                + (checked + 5) + " reaction checks OK");
    }
}
