package com.tetogotchi.registry;

import com.google.gson.JsonParser;
import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class TetoRecords {
    private TetoRecords() { }
    public record Track(String title, int bpm, int offset) { }
    private static final Map<Item, Track> TRACKS = new LinkedHashMap<>();

    public static Track track(ItemStack disc) { return TRACKS.get(disc.getItem()); }

    static void initialize() {
        try (var in = new InputStreamReader(Objects.requireNonNull(TetoRecords.class.getResourceAsStream(
                "/tetogotchi-records.json")), StandardCharsets.UTF_8)) {
            for (var entry : JsonParser.parseReader(in).getAsJsonObject().entrySet()) {
                var spec = entry.getValue().getAsJsonObject();
                var track = new Track(spec.get("title").getAsString(), spec.get("bpm").getAsInt(), spec.get("offset").getAsInt());
                if (track.title.isBlank() || track.bpm < 60 || track.bpm > 200 || track.offset < 0 || track.offset > 1000)
                    throw new IllegalArgumentException("Invalid record metadata: " + entry.getKey());
                var sound = Identifier.of("tetogotchi_records", entry.getKey());
                Registry.register(Registries.SOUND_EVENT, sound, SoundEvent.of(sound, 64F));
                var key = RegistryKey.of(RegistryKeys.ITEM, Tetogotchi.id("disc_" + entry.getKey()));
                var song = RegistryKey.of(RegistryKeys.JUKEBOX_SONG, Tetogotchi.id(entry.getKey()));
                var item = new Item(new Item.Settings().registryKey(key).maxCount(1).rarity(Rarity.UNCOMMON).jukeboxPlayable(song));
                TRACKS.put(Registry.register(Registries.ITEM, key, item), track);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read Tetogotchi record metadata", ex);
        }
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> TRACKS.keySet().forEach(entries::add));
    }
}
