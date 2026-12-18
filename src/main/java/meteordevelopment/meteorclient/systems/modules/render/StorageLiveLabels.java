/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Supplier;

/** Retains the nearest visible storage labels with deterministic ties. */
final class StorageLiveLabels {
    record Entry(String name, String detail, double x, double y, double z, double distanceSquared, int color) {}

    private static final Comparator<Entry> NEAREST = Comparator.comparingDouble(Entry::distanceSquared)
        .thenComparingDouble(Entry::x).thenComparingDouble(Entry::y).thenComparingDouble(Entry::z)
        .thenComparing(Entry::name).thenComparingInt(Entry::color);
    private final PriorityQueue<Entry> entries = new PriorityQueue<>(NEAREST.reversed());

    void clear() { entries.clear(); }

    void offer(String name, double x, double y, double z, double distanceSquared, int color, int limit) {
        offer(name, null, x, y, z, distanceSquared, color, limit);
    }

    void offer(String name, Supplier<String> detail, double x, double y, double z, double distanceSquared, int color, int limit) {
        if (limit <= 0 || name == null || name.isBlank() || !Double.isFinite(x) || !Double.isFinite(y)
            || !Double.isFinite(z) || !Double.isFinite(distanceSquared) || distanceSquared < 0) return;
        Entry candidate = new Entry(name, null, x, y, z, distanceSquared, color);
        if (entries.size() >= limit && NEAREST.compare(candidate, entries.peek()) >= 0) return;
        String detailText = detail == null ? null : detail.get();
        if (entries.size() >= limit) entries.poll();
        entries.add(new Entry(name, detailText, x, y, z, distanceSquared, color));
    }

    List<Entry> nearestFirst() {
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(NEAREST);
        return sorted;
    }

    static String compactText(Entry entry) {
        long distance = Math.round(Math.sqrt(entry.distanceSquared()));
        return entry.name() + " · " + distance + (distance == 1 ? " block" : " blocks");
    }

    static String text(Entry entry) {
        String label = compactText(entry);
        return entry.detail() == null || entry.detail().isBlank() ? label : label + " · " + entry.detail();
    }
}
