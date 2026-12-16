/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** Client-thread scheduler. Each queued scan receives one bounded slice before the next. */
final class ChunkScanQueue<K, W extends ChunkScanQueue.Work> {
    interface Work {
        int step(int budget);
        boolean done();
    }

    private final LinkedHashSet<K> pending = new LinkedHashSet<>();
    private final Map<K, W> active = new HashMap<>();
    private final int quantum;

    ChunkScanQueue(int quantum) {
        if (quantum <= 0) throw new IllegalArgumentException("quantum must be positive");
        this.quantum = quantum;
    }

    void schedule(K key) {
        pending.add(key);
    }

    /** A replacement or relevant block update invalidates partial observations. */
    void invalidate(K key) {
        active.remove(key);
        pending.remove(key);
        pending.add(key);
    }

    void remove(K key) {
        pending.remove(key);
        active.remove(key);
    }

    void retain(Predicate<K> keep) {
        pending.removeIf(key -> !keep.test(key));
        active.keySet().removeIf(key -> !keep.test(key));
    }

    void clear() {
        pending.clear();
        active.clear();
    }

    boolean contains(K key) {
        return pending.contains(key);
    }

    int size() {
        return pending.size();
    }

    int run(int budget, Function<K, W> create, BiConsumer<K, W> finish) {
        if (budget < 0) throw new IllegalArgumentException("budget must be nonnegative");
        int remaining = budget;
        while (remaining > 0 && !pending.isEmpty()) {
            K key = pending.removeFirst();
            W work = active.computeIfAbsent(key, create);
            int allowance = Math.min(remaining, quantum);
            int used = work.step(allowance);
            if (used <= 0 || used > allowance) throw new IllegalStateException("scan did not respect its budget");
            remaining -= used;
            if (work.done()) {
                active.remove(key);
                finish.accept(key, work);
            } else pending.add(key);
        }
        return budget - remaining;
    }
}
