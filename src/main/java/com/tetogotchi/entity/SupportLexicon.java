package com.tetogotchi.entity;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Local, bilingual phrase matching. Wildcards are word endings, never executable patterns. */
final class SupportLexicon {
    private static final Pattern SPACE = Pattern.compile("[^\\p{L}\\p{N}]+"),
            STRETCHED = Pattern.compile("(\\p{L})\\1{2,}");
    private static final Set<String> NEGATIONS = Set.of("не", "нет", "никакой", "never", "not", "no");
    private record Phrase(String topic, String[] tokens, int score) {}
    private static final Map<String, List<Phrase>> INDEX = new HashMap<>();
    private static final Set<String> TOPICS = new LinkedHashSet<>();
    private static int count;

    static {
        for (String file : List.of("people", "daily", "feelings")) load(file);
    }

    private SupportLexicon() {}

    private static void load(String file) {
        var stream = SupportLexicon.class.getResourceAsStream("/assets/tetogotchi/dialogue/" + file + ".json");
        if (stream == null) throw new IllegalStateException("Missing support vocabulary: " + file);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(entry -> {
                String topic = entry.getKey();
                if (!topic.matches("[a-z_]{1,24}") || !TOPICS.add(topic)) throw new IllegalArgumentException(topic);
                var seen = new LinkedHashSet<String>();
                for (var value : entry.getValue().getAsJsonArray()) {
                    String raw = value.getAsString().toLowerCase(Locale.ROOT).replace('ё', 'е').strip();
                    String key = raw.replaceAll("[^\\p{L}\\p{N}*]+", " ").strip();
                    if (key.isEmpty() || !seen.add(key)) continue;
                    String[] words = key.split(" ");
                    for (String word : words) {
                        if (word.indexOf('*') >= 0 && (word.indexOf('*') < 2 || word.indexOf('*') != word.length()-1))
                            throw new IllegalArgumentException("Invalid word ending: " + key);
                    }
                    int weight = 24 * words.length + Math.min(20, key.length());
                    INDEX.computeIfAbsent(bucket(words[0]), ignored -> new ArrayList<>()).add(new Phrase(topic, words, weight));
                    count++;
                }
            });
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read " + file, ex);
        }
    }

    static Set<String> topics() { return Set.copyOf(TOPICS); }
    static int size() { return count; }
    static boolean known(String topic) { return TOPICS.contains(topic); }

    static String normalize(String text) {
        if (text == null || text.length() > 256) return "";
        String lower = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё', 'е');
        return SPACE.matcher(STRETCHED.matcher(lower).replaceAll("$1")).replaceAll(" ").strip();
    }

    private static String bucket(String word) { return word.substring(0, Math.min(2, word.length())); }

    private static boolean matches(String[] line, int start, String[] words) {
        if (start + words.length > line.length) return false;
        for (int i = 0; i < words.length; i++) {
            String token = words[i];
            if (token.endsWith("*") ? !line[start+i].startsWith(token.substring(0, token.length()-1))
                    : !token.equals(line[start+i])) return false;
        }
        return true;
    }

    /** Prefer specific circumstances over a generic feeling, and the last clause after a correction. */
    static String classify(String normalized) {
        String[] line = normalized.split(" ");
        int best = 0;
        String topic = "";
        for (int i = 0; i < line.length; i++) {
            if (i > 0 && NEGATIONS.contains(line[i-1])) continue;
            for (var phrase : INDEX.getOrDefault(bucket(line[i]), List.of())) {
                int weight = phrase.score + switch (phrase.topic) {
                    case "sad", "upset", "tired", "worry", "vent" -> 0;
                    case "danger" -> 1000;
                    default -> 38;
                };
                if (weight >= best && matches(line, i, phrase.tokens)) {
                    best = weight;
                    topic = phrase.topic;
                }
            }
        }
        return topic;
    }
}
