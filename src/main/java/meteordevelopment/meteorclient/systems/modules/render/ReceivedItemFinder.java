/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;

/** A bounded snapshot of item stacks explicitly present in client-tracked data. */
final class ReceivedItemFinder {
    static final int MAX_QUERY_LENGTH = 128;
    static final int MAX_QUERY_TERMS = 8;
    static final int MAX_NAME_LENGTH = 64;
    static final int MAX_SOURCES = 512;
    static final int MAX_RESULTS = 128;

    enum Source {
        Shelf("Shelf"),
        Campfire("Campfire"),
        ShulkerItem("Shulker item");

        final String label;

        Source(String label) {
            this.label = label;
        }
    }

    enum SourceFilter {
        All,
        Shelves,
        Campfires,
        ShulkerItems;

        boolean accepts(Source source) {
            return switch (this) {
                case All -> true;
                case Shelves -> source == Source.Shelf;
                case Campfires -> source == Source.Campfire;
                case ShulkerItems -> source == Source.ShulkerItem;
            };
        }
    }

    record Entry(Source source, BlockPos pos, String itemId, String itemName, int count, double distanceSquared) {
        Entry {
            pos = pos.immutable();
        }
    }

    record Snapshot(List<Entry> entries, int searchedSources, int omittedMatches, boolean partial, long observedAt) {
        Snapshot {
            entries = List.copyOf(entries);
        }
    }

    private static final Comparator<Entry> NEAREST = Comparator.comparingDouble(Entry::distanceSquared)
        .thenComparingInt(entry -> entry.pos().getX())
        .thenComparingInt(entry -> entry.pos().getY())
        .thenComparingInt(entry -> entry.pos().getZ())
        .thenComparing(Entry::source)
        .thenComparing(Entry::itemId)
        .thenComparing(Entry::itemName)
        .thenComparingInt(Entry::count);

    private ReceivedItemFinder() {}

    static final class Query {
        private final List<String> terms;

        Query(String text) {
            String safe = text == null ? "" : text.strip();
            int end = safe.offsetByCodePoints(0, Math.min(safe.codePointCount(0, safe.length()), MAX_QUERY_LENGTH));
            safe = safe.substring(0, end).toLowerCase(Locale.ROOT);
            List<String> parsed = new ArrayList<>();
            for (String term : safe.split("\\s+")) {
                if (!term.isEmpty() && parsed.size() < MAX_QUERY_TERMS) parsed.add(term);
            }
            terms = List.copyOf(parsed);
        }

        boolean matches(String id, String name) {
            String searchableId = id.toLowerCase(Locale.ROOT).replace('_', ' ');
            String searchableName = name.toLowerCase(Locale.ROOT);
            for (String term : terms) {
                String normalized = term.replace('_', ' ');
                if (!searchableId.contains(normalized) && !searchableName.contains(normalized)) return false;
            }
            return true;
        }
    }

    static final class Collector {
        private final Query query;
        private final SourceFilter filter;
        private final int limit;
        private final double x, y, z;
        private final double rangeSquared;
        private final PriorityQueue<Entry> nearest;
        private int sources;
        private int omitted;
        private boolean partial;

        Collector(String query, SourceFilter filter, int limit, double x, double y, double z, int range) {
            if (filter == null || limit < 1 || limit > MAX_RESULTS || range < 1
                || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Invalid received item query");
            }
            this.query = new Query(query);
            this.filter = filter;
            this.limit = limit;
            this.x = x;
            this.y = y;
            this.z = z;
            this.rangeSquared = (double) range * range;
            nearest = new PriorityQueue<>(limit, NEAREST.reversed());
        }

        boolean beginSource(Source source, BlockPos pos) {
            if (source == null || pos == null || !filter.accepts(source)) return false;
            double dx = pos.getX() + 0.5 - x;
            double dy = pos.getY() + 0.5 - y;
            double dz = pos.getZ() + 0.5 - z;
            if (dx * dx + dy * dy + dz * dz > rangeSquared) return false;
            if (sources >= MAX_SOURCES) {
                partial = true;
                return false;
            }
            sources++;
            return true;
        }

        void offer(Source source, BlockPos pos, String id, String name, int count) {
            if (source == null || pos == null || id == null || id.isBlank() || count <= 0) return;
            String safeId = clean(id, MAX_QUERY_LENGTH);
            String safeName = clean(name, MAX_NAME_LENGTH);
            if (!query.matches(safeId, safeName)) return;
            double dx = pos.getX() + 0.5 - x;
            double dy = pos.getY() + 0.5 - y;
            double dz = pos.getZ() + 0.5 - z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (!Double.isFinite(distance) || distance > rangeSquared) return;
            Entry entry = new Entry(source, pos, safeId, safeName, count, distance);
            if (nearest.size() < limit) {
                nearest.add(entry);
            } else {
                omitted++;
                if (NEAREST.compare(entry, nearest.peek()) < 0) {
                    nearest.poll();
                    nearest.add(entry);
                }
            }
        }

        void markPartial() {
            partial = true;
        }

        Snapshot finish(long now) {
            List<Entry> ordered = new ArrayList<>(nearest);
            ordered.sort(NEAREST);
            return new Snapshot(ordered, sources, omitted, partial, now);
        }
    }

    static boolean fresh(long observedAt, long now, long maxAge) {
        long age = now - observedAt;
        return maxAge > 0 && age >= 0 && age < maxAge;
    }

    static String clean(String value, int maxCodePoints) {
        if (value == null || value.isBlank()) return "Item";
        StringBuilder out = new StringBuilder();
        int used = 0;
        boolean space = false;
        for (int offset = 0; offset < value.length();) {
            int cp = value.codePointAt(offset);
            offset += Character.charCount(cp);
            if (Character.isISOControl(cp) || Character.isWhitespace(cp)) {
                space = !out.isEmpty();
                continue;
            }
            if (used == maxCodePoints) {
                out.append('…');
                break;
            }
            if (space) out.append(' ');
            space = false;
            out.appendCodePoint(cp);
            used++;
        }
        return out.isEmpty() ? "Item" : out.toString();
    }
}
