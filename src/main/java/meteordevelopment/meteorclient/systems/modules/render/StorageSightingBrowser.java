/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** A menu snapshot of historical locations, never a live-world claim. */
final class StorageSightingBrowser {
    enum Category { All, Chests, Barrels, Shulkers, EnderChests, Other }
    enum Order { Nearest, Newest, Oldest, MostInChunk }

    record Entry(BlockPos pos, BlockEntityType<?> type, String typeName, long seenAt, long ageNanos, double distanceSquared) {
        Entry { pos = pos.immutable(); }
        ChunkPos chunk() { return new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4); }
    }

    record Group(ChunkPos chunk, List<Entry> entries, Entry nearest, long newestAgeNanos) {
        Group { entries = List.copyOf(entries); }
    }

    record Page<T>(List<T> entries, int index, int pages, int total) {
        Page { entries = List.copyOf(entries); }
    }

    record Snapshot(List<Entry> entries, List<Group> groups) {
        Snapshot { entries = List.copyOf(entries); groups = List.copyOf(groups); }
    }

    static Snapshot build(Collection<StorageSightings.Sighting> sightings, double x, double y, double z,
                          long now, long lifetime, Category category, Order order, String search, int maxDistance,
                          Predicate<StorageSightings.Sighting> visible, Function<BlockEntityType<?>, String> nameOf) {
        if (sightings == null || category == null || order == null || visible == null || nameOf == null
            || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || lifetime <= 0 || maxDistance < 0) {
            throw new IllegalArgumentException("Invalid sightings query");
        }
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        List<Entry> entries = new ArrayList<>();
        double maxSquared = (double) maxDistance * maxDistance;
        for (StorageSightings.Sighting sighting : sightings) {
            if (sighting == null || sighting.pos() == null || sighting.type() == null) continue;
            long age = Math.max(0, now - sighting.seenAtNanos());
            if (age >= lifetime || !matches(category, sighting.type()) || !visible.test(sighting)) continue;
            BlockPos pos = sighting.pos();
            double dx = pos.getX() + 0.5 - x, dy = pos.getY() + 0.5 - y, dz = pos.getZ() + 0.5 - z;
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            if (!Double.isFinite(distanceSquared) || maxDistance != 0 && distanceSquared > maxSquared) continue;
            String typeName = nameOf.apply(sighting.type());
            if (typeName == null || typeName.isBlank()) typeName = "Storage";
            if (!query.isEmpty() && !typeName.toLowerCase(Locale.ROOT).contains(query)
                && !pos.toShortString().toLowerCase(Locale.ROOT).contains(query)) continue;
            entries.add(new Entry(pos, sighting.type(), typeName, sighting.seenAtNanos(), age, distanceSquared));
        }
        entries.sort(entryComparator(order));
        Map<ChunkPos, List<Entry>> byChunk = new HashMap<>();
        for (Entry entry : entries) byChunk.computeIfAbsent(entry.chunk(), _ -> new ArrayList<>()).add(entry);
        List<Group> groups = new ArrayList<>(byChunk.size());
        for (var chunk : byChunk.entrySet()) {
            Entry nearest = chunk.getValue().stream().min(entryComparator(Order.Nearest)).orElseThrow();
            long newest = chunk.getValue().stream().mapToLong(Entry::ageNanos).min().orElseThrow();
            groups.add(new Group(chunk.getKey(), chunk.getValue(), nearest, newest));
        }
        groups.sort(groupComparator(order));
        return new Snapshot(entries, groups);
    }

    static boolean matches(Category category, BlockEntityType<?> type) {
        boolean chest = type == BlockEntityTypes.CHEST || type == BlockEntityTypes.TRAPPED_CHEST;
        boolean barrel = type == BlockEntityTypes.BARREL;
        boolean shulker = type == BlockEntityTypes.SHULKER_BOX;
        boolean ender = type == BlockEntityTypes.ENDER_CHEST;
        return switch (category) {
            case All -> true;
            case Chests -> chest;
            case Barrels -> barrel;
            case Shulkers -> shulker;
            case EnderChests -> ender;
            case Other -> !chest && !barrel && !shulker && !ender;
        };
    }

    private static Comparator<Entry> entryComparator(Order order) {
        Comparator<Entry> coordinate = Comparator.comparingInt((Entry e) -> e.pos().getX())
            .thenComparingInt(e -> e.pos().getY()).thenComparingInt(e -> e.pos().getZ());
        Comparator<Entry> recent = Comparator.comparingLong(Entry::ageNanos).thenComparing(coordinate);
        return switch (order) {
            case Nearest -> Comparator.comparingDouble(Entry::distanceSquared).thenComparing(recent);
            case Newest, MostInChunk -> recent;
            case Oldest -> Comparator.comparingLong(Entry::ageNanos).reversed().thenComparing(coordinate);
        };
    }

    private static Comparator<Group> groupComparator(Order order) {
        Comparator<Group> coordinate = Comparator.comparingInt((Group g) -> g.chunk().x()).thenComparingInt(g -> g.chunk().z());
        Comparator<Group> recent = Comparator.comparingLong(Group::newestAgeNanos).thenComparing(coordinate);
        return switch (order) {
            case Nearest -> Comparator.comparingDouble((Group g) -> g.nearest().distanceSquared()).thenComparing(recent);
            case Newest -> recent;
            case Oldest -> Comparator.comparingLong(Group::newestAgeNanos).reversed().thenComparing(coordinate);
            case MostInChunk -> Comparator.comparingInt((Group g) -> g.entries().size()).reversed().thenComparing(recent);
        };
    }

    static List<Entry> inChunk(Snapshot snapshot, ChunkPos chunk) {
        for (Group group : snapshot.groups()) if (group.chunk().equals(chunk)) return group.entries();
        return List.of();
    }

    static <T> Page<T> page(List<T> entries, int requested, int size) {
        if (entries == null || size <= 0) throw new IllegalArgumentException("Invalid page size");
        int pages = Math.max(1, (int) (((long) entries.size() + size - 1) / size));
        int index = Math.max(0, Math.min(requested, pages - 1));
        int start = index * size;
        int end = (int) Math.min((long) start + size, entries.size());
        return new Page<>(entries.subList(start, end), index, pages, entries.size());
    }

    static String age(long nanos) { return HistoricalLocationText.age(nanos); }

    static String distance(double squared) { return HistoricalLocationText.distance(squared); }

    private StorageSightingBrowser() {}
}
