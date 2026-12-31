package com.tetogotchi.entity;

import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Only active companions receive birth notifications; unloaded entities are never kept alive. */
public final class TetoBreeding {
    private static final Set<TetoAttention> ACTIVE = Collections.newSetFromMap(new WeakHashMap<>());

    private TetoBreeding() {}

    static synchronized void track(TetoAttention attention, boolean active) {
        if (active) ACTIVE.add(attention);
        else ACTIVE.remove(attention);
    }

    public static void onBred(ServerWorld world, AnimalEntity first, AnimalEntity second) {
        TetoAttention[] watchers;
        synchronized (TetoBreeding.class) {
            if (ACTIVE.isEmpty()) return;
            watchers = ACTIVE.toArray(TetoAttention[]::new);
        }
        for (var watcher : watchers) watcher.bred(world, first, second);
    }
}
