/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.Comparator;
import java.util.HashSet;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/** Selects a bounded set of nearby entities independently of the world's iteration order. */
final class ESPMotionSelection<T> {
    // Existing trails get a small distance allowance to reduce churn at the cutoff.
    private static final double RETENTION_BLOCKS = 2.0;
    record Entry<T>(UUID id, T value, double adjustedDistance, double distanceSquared) {}

    private static final Comparator<Entry<?>> BEST_FIRST = (a, b) ->
        compare(a.adjustedDistance(), a.distanceSquared(), a.id(), b);

    private final int limit;
    private final PriorityQueue<Entry<T>> worstFirst;
    private final Set<UUID> selected = new HashSet<>();

    ESPMotionSelection(int limit) {
        if (limit < 1) throw new IllegalArgumentException("limit must be positive");
        this.limit = limit;
        worstFirst = new PriorityQueue<>(limit, BEST_FIRST.reversed());
    }

    void clear() {
        worstFirst.clear();
        selected.clear();
    }

    void offer(UUID id, T value, double distanceSquared, boolean tracked) {
        if (id == null || value == null || !Double.isFinite(distanceSquared) || distanceSquared < 0 || selected.contains(id)) return;
        double distance = Math.sqrt(distanceSquared);
        double adjusted = tracked ? Math.max(0, distance - RETENTION_BLOCKS) : distance;
        if (worstFirst.size() == limit) {
            // Compare the scalar keys first; rejected entities need no temporary Entry.
            if (compare(adjusted, distanceSquared, id, worstFirst.peek()) >= 0) return;
            selected.remove(worstFirst.remove().id());
        }
        worstFirst.add(new Entry<>(id, value, adjusted, distanceSquared));
        selected.add(id);
    }

    private static int compare(double adjusted, double distanceSquared, UUID id, Entry<?> other) {
        int result = Double.compare(adjusted, other.adjustedDistance());
        if (result == 0) result = Double.compare(distanceSquared, other.distanceSquared());
        return result == 0 ? id.compareTo(other.id()) : result;
    }

    Set<UUID> ids() { return selected; }
    Iterable<Entry<T>> entries() { return worstFirst; }
}
