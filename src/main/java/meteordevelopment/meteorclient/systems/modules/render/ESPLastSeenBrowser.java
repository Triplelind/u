/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Read-only menu snapshots of historical entity locations. */
final class ESPLastSeenBrowser {
    enum Order { Nearest, Newest, Oldest }

    record Observation(UUID id, String name, String kind, double x, double y, double z, long seenAt) {}
    record Entry(Observation observation, long ageNanos, double distanceSquared) {}
    record Page(List<Entry> entries, int index, int pages, int total) {
        Page { entries = List.copyOf(entries); }
    }

    static List<Entry> filter(Collection<Observation> observations, double x, double y, double z, long now,
                              long lifetime, Order order, String search, int maxDistance) {
        if (observations == null || order == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
            || lifetime < 0 || maxDistance < 0) throw new IllegalArgumentException("Invalid last-seen query");
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        double limitSquared = (double) maxDistance * maxDistance;
        List<Entry> result = new ArrayList<>();
        for (Observation observation : observations) {
            if (observation == null || observation.id() == null || observation.name() == null || observation.kind() == null
                || !Double.isFinite(observation.x()) || !Double.isFinite(observation.y()) || !Double.isFinite(observation.z())) continue;
            long age = Math.max(0, now - observation.seenAt());
            if (lifetime != 0 && age >= lifetime) continue;
            double dx = observation.x() - x, dy = observation.y() - y, dz = observation.z() - z;
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            if (!Double.isFinite(distanceSquared) || maxDistance != 0 && distanceSquared > limitSquared) continue;
            if (!query.isEmpty() && !observation.name().toLowerCase(Locale.ROOT).contains(query)
                && !observation.kind().toLowerCase(Locale.ROOT).contains(query)) continue;
            result.add(new Entry(observation, age, distanceSquared));
        }
        Comparator<Entry> tie = Comparator.comparing(entry -> entry.observation().id());
        Comparator<Entry> recent = Comparator.comparingLong(Entry::ageNanos).thenComparing(tie);
        Comparator<Entry> comparator = switch (order) {
            case Nearest -> Comparator.comparingDouble(Entry::distanceSquared).thenComparing(recent);
            case Newest -> recent;
            case Oldest -> Comparator.comparingLong(Entry::ageNanos).reversed().thenComparing(tie);
        };
        result.sort(comparator);
        return List.copyOf(result);
    }

    static Page page(List<Entry> entries, int requested, int size) {
        if (entries == null || size < 1) throw new IllegalArgumentException("Invalid page size");
        int pages = Math.max(1, (int) (((long) entries.size() + size - 1) / size));
        int index = Math.max(0, Math.min(requested, pages - 1));
        int start = index * size;
        int end = (int) Math.min((long) start + size, entries.size());
        return new Page(entries.subList(start, end), index, pages, entries.size());
    }

    private ESPLastSeenBrowser() {}
}
