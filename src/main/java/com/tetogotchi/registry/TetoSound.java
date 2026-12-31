package com.tetogotchi.registry;

import com.tetogotchi.Tetogotchi;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundEvent;

public enum TetoSound {
    UNLOCK("unlock", 0.90F, 24), LEVEL("level", 0.90F, 24), CLAIM("claim", 0.90F, 24),
    VOW("vow", 1.0F, 24), GIFT("gift", 0.95F, 24), KISS("kiss", 1.0F, 24),
    SIGH("sigh", 1.0F, 24), CHUCKLE("chuckle", 0.95F, 24), BREATH("breath", 1.0F, 24),
    NOTICE("notice", 0.95F, 24), PROTEST("protest", 1.0F, 24), SOB("sob", 0.88F, 24),
    SHOUT("shout", 0.90F, 24), BREAKDOWN("breakdown", 0.88F, 24), RELIEF("relief", 0.88F, 24),
    TEN("ten", .94F, 24), NINE("nine", .94F, 24), EIGHT("eight", .94F, 24), SEVEN("seven", .94F, 24),
    SIX("six", .94F, 24), FIVE("five", .94F, 24), FOUR("four", .94F, 24), THREE("three", .94F, 24),
    TWO("two", .94F, 24), ONE("one", .94F, 24), NEW_YEAR("new_year", .98F, 24),
    TEN_EN("ten_en", .94F, 24), NINE_EN("nine_en", .94F, 24), EIGHT_EN("eight_en", .94F, 24), SEVEN_EN("seven_en", .94F, 24),
    SIX_EN("six_en", .94F, 24), FIVE_EN("five_en", .94F, 24), FOUR_EN("four_en", .94F, 24), THREE_EN("three_en", .94F, 24),
    TWO_EN("two_en", .94F, 24), ONE_EN("one_en", .94F, 24), NEW_YEAR_EN("new_year_en", .98F, 24);

    private static final TetoSound[] RU = {NEW_YEAR, ONE, TWO, THREE, FOUR, FIVE, SIX, SEVEN, EIGHT, NINE, TEN};
    private static final TetoSound[] EN = {NEW_YEAR_EN, ONE_EN, TWO_EN, THREE_EN, FOUR_EN, FIVE_EN, SIX_EN, SEVEN_EN, EIGHT_EN, NINE_EN, TEN_EN};

    public static TetoSound countdown(int second, String language) {
        if (second<0 || second>10) throw new IllegalArgumentException("Countdown second: "+second);
        return (language.startsWith("ru") ? RU : EN)[second];
    }

    public final RegistryEntry.Reference<SoundEvent> event;
    public final float gain;
    public final int range;

    TetoSound(String key, float gain, int range) {
        var id = Tetogotchi.id("teto." + key);
        this.event = Registry.registerReference(Registries.SOUND_EVENT, id, SoundEvent.of(id, range));
        this.gain = gain;
        this.range = range;
    }

    public static void initialize() { /* Register all constants during common mod initialization. */ }
}
