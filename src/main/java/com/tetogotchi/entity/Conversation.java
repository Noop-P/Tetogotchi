package com.tetogotchi.entity;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** A single offer. A delayed offer gets one fresh invitation, never the old button ID. */
final class Conversation {
    enum Topic {
        BREAD(0), SLEEP(0), GIFT(1), GARDEN(7), MINE(7), JOKE(5), HUG(6), MEMORY(7), SUNSET(8), KISS(10, 2), DATE(10, 5),
        HEART(10, 1), LONG_KISS(10, 2);
        final int friendship;
        final int romance;
        Topic(int friendship) { this(friendship, -1); }
        Topic(int friendship, int romance) { this.friendship = friendship; this.romance = romance; }
        boolean available(int friends, int hearts) { return friends >= friendship && hearts >= romance; }
        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    private Topic active;
    private int variant;
    private int serial = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
    private int remaining;
    private boolean delayed, repeated;
    int id() { return serial; }
    boolean pending() { return active != null && !delayed; }
    boolean repeated() { return repeated; }
    boolean occupied() { return active != null; }
    Topic topic() { return active; }
    String key() { return active == Topic.HEART ? "heart_" + variant : active.key(); }
    boolean available(int friends, int hearts) {
        return active != null && active.available(friends, hearts) && (active != Topic.HEART || variant <= pool(hearts));
    }

    static int pool(int hearts) { return 21 * Math.clamp(hearts, 0, 5); }

    static int nextVariant(int last, int hearts) {
        int size = pool(hearts);
        if (size == 0) throw new IllegalArgumentException("Romance locked");
        // 11 is coprime to every tier size: visit every entry before repeating.
        return last <= 0 || last > size ? 1 : (last - 1 + 11) % size + 1;
    }

    int askHeart(int number) {
        if (number < 1 || number > pool(5)) throw new IllegalArgumentException("Unknown conversation");
        int id = ask(Topic.HEART);
        variant = number;
        return id;
    }

    int ask(Topic topic) {
        if (occupied()) throw new IllegalStateException("Invitation already open");
        active = topic;
        repeated = delayed = false;
        return renew();
    }

    private int renew() {
        remaining = 600;
        serial = serial == Integer.MAX_VALUE ? 1 : serial + 1;
        return serial;
    }

    Topic tick(boolean safe) {
        if (active == null || --remaining > 0) return null;
        if (delayed) {
            remaining = 0;
            if (!safe) return null;
            repeated = true;
            delayed = false;
            renew();
            return active;
        }
        active = null;
        return null;
    }

    Topic answer(boolean owner, int id, String choice) {
        if (!owner || !pending() || id != serial) return null;
        if (choice.equals("later") && !repeated) {
            delayed = true;
            remaining = 600;
            return null;
        }
        if (!choice.equals("yes") && !choice.equals("no") && !choice.equals("later")) return null;
        Topic accepted = choice.equals("yes") ? active : null;
        active = null;
        return accepted;
    }

    String snapshot() {
        if (active == null) return "";
        return active.name() + ":" + serial + ":" + remaining + ":" + delayed + ":" + repeated
                + (active == Topic.HEART ? ":" + variant : "");
    }

    static Conversation restore(String value) {
        Conversation c = new Conversation();
        String[] parts = value.split(":", 7);
        if (parts.length == 5 || parts.length == 6) {
            try {
                c.active = Topic.valueOf(parts[0]);
                if (c.active == Topic.HEART) {
                    if (parts.length != 6) return new Conversation();
                    c.variant = Integer.parseInt(parts[5]);
                    if (c.variant < 1 || c.variant > pool(5)) return new Conversation();
                }
                c.serial = Math.max(1, Integer.parseInt(parts[1]));
                c.remaining = Math.clamp(Integer.parseInt(parts[2]), 0, 600);
                c.delayed = Boolean.parseBoolean(parts[3]);
                c.repeated = Boolean.parseBoolean(parts[4]);
            } catch (IllegalArgumentException invalid) {
                return new Conversation();
            }
        }
        return c;
    }
}
