/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import java.util.function.Predicate;

/** Independent reference cases for menu filtering, grouping and immutable observations. */
public final class StorageSightingBrowserReferenceTest {
    private static final long SECOND = 1_000_000_000L;
    private static final long NOW = 1000 * SECOND;
    private static final long LIFE = 300 * SECOND;
    private static final Function<BlockEntityType<?>, String> NAME = type -> {
        if (type == BlockEntityTypes.CHEST) return "Chest";
        if (type == BlockEntityTypes.TRAPPED_CHEST) return "Trapped chest";
        if (type == BlockEntityTypes.BARREL) return "Barrel";
        if (type == BlockEntityTypes.SHULKER_BOX) return "Shulker box";
        if (type == BlockEntityTypes.ENDER_CHEST) return "Ender chest";
        return "Furnace";
    };

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        referenceAcrossFiltersAndOrders();
        groupingAndPaginationPreserveEveryPosition();
        mutablePositionsCannotAlterSnapshot();
        unusualInputsAndFormatting();
    }

    private static void referenceAcrossFiltersAndOrders() {
        Random random = new Random(619113);
        for (int run = 0; run < 50; run++) {
            List<StorageSightings.Sighting> observations = fixture(random);
            int range = run % 2 == 0 ? 0 : 550;
            String search = run % 3 == 0 ? "chest" : "";
            var category = StorageSightingBrowser.Category.values()[run % StorageSightingBrowser.Category.values().length];
            Predicate<StorageSightings.Sighting> visible = sighting -> sighting.pos().getX() % 3 != 0;
            for (var order : StorageSightingBrowser.Order.values()) {
                var actual = StorageSightingBrowser.build(observations, 0, 0, 0, NOW, LIFE, category, order, search, range, visible, NAME);
                List<StorageSightings.Sighting> expected = observations.stream()
                    .filter(s -> NOW - s.seenAtNanos() < LIFE)
                    .filter(visible)
                    .filter(s -> referenceCategory(category, s.type()))
                    .filter(s -> search.isEmpty() || NAME.apply(s.type()).toLowerCase(java.util.Locale.ROOT).contains(search))
                    .filter(s -> range == 0 || distanceSquared(s.pos()) <= (double) range * range)
                    .sorted(referenceOrder(order)).toList();
                check(actual.entries().stream().map(StorageSightingBrowser.Entry::pos).toList()
                    .equals(expected.stream().map(StorageSightings.Sighting::pos).toList()), "filtered ordering differs from reference");
                check(actual.entries().stream().allMatch(entry -> entry.ageNanos() < LIFE), "expired result leaked");
            }
        }
    }

    private static void groupingAndPaginationPreserveEveryPosition() {
        Random random = new Random(461912);
        for (int run = 0; run < 40; run++) {
            List<StorageSightings.Sighting> observations = fixture(random);
            var result = StorageSightingBrowser.build(observations, 0, 0, 0, NOW, LIFE,
                StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.MostInChunk, "", 0, _ -> true, NAME);
            Map<ChunkPos, List<StorageSightingBrowser.Entry>> grouped = new HashMap<>();
            for (var entry : result.entries()) grouped.computeIfAbsent(entry.chunk(), _ -> new ArrayList<>()).add(entry);
            check(result.groups().size() == grouped.size(), "chunk count differs from reference");
            int previousCount = Integer.MAX_VALUE;
            long previousAge = -1;
            for (var group : result.groups()) {
                var expected = grouped.get(group.chunk());
                check(expected != null && group.entries().equals(expected), "chunk contents changed");
                check(group.entries().size() <= previousCount, "largest group ordering");
                if (group.entries().size() == previousCount) check(group.newestAgeNanos() >= previousAge, "group age tie ordering");
                previousCount = group.entries().size();
                previousAge = group.newestAgeNanos();
                double minDistance = expected.stream().mapToDouble(StorageSightingBrowser.Entry::distanceSquared).min().orElseThrow();
                check(group.nearest().distanceSquared() == minDistance, "group anchor must be a real nearest observation");
                check(StorageSightingBrowser.inChunk(result, group.chunk()).equals(expected), "chunk selection differs from group");
            }
            List<StorageSightingBrowser.Entry> paginated = new ArrayList<>();
            var first = StorageSightingBrowser.page(result.entries(), 0, 7);
            for (int index = 0; index < first.pages(); index++) {
                var page = StorageSightingBrowser.page(result.entries(), index, 7);
                check(page.entries().size() <= 7 && page.total() == result.entries().size(), "invalid page metadata");
                paginated.addAll(page.entries());
            }
            check(paginated.equals(result.entries()), "pagination lost or duplicated locations");
        }
    }

    private static void mutablePositionsCannotAlterSnapshot() {
        var mutable = new BlockPos.MutableBlockPos(1, -30, -17);
        var raw = new ArrayList<StorageSightings.Sighting>();
        raw.add(new StorageSightings.Sighting(mutable, BlockEntityTypes.CHEST, NOW));
        var result = StorageSightingBrowser.build(raw, 0, 0, 0, NOW, LIFE,
            StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Nearest, "", 0, _ -> true, NAME);
        mutable.set(200, 40, 30);
        check(result.entries().getFirst().pos().equals(new BlockPos(1, -30, -17)), "snapshot retained mutable position");
        check(result.groups().getFirst().chunk().equals(new ChunkPos(0, -2)), "chunk changed with source position");
    }

    private static void unusualInputsAndFormatting() {
        var raw = new ArrayList<StorageSightings.Sighting>();
        raw.add(null);
        raw.add(new StorageSightings.Sighting(null, BlockEntityTypes.CHEST, 0));
        raw.add(new StorageSightings.Sighting(BlockPos.ZERO, null, 0));
        raw.add(new StorageSightings.Sighting(new BlockPos(0, 0, 0), BlockEntityTypes.CHEST, NOW + SECOND));
        var result = StorageSightingBrowser.build(raw, 0, 0, 0, NOW, LIFE,
            StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Newest, null, 0, _ -> true, _ -> null);
        check(result.entries().size() == 1 && result.entries().getFirst().ageNanos() == 0, "future or invalid observations");
        check(result.entries().getFirst().typeName().equals("Storage"), "unknown type name fallback");
        check(StorageSightingBrowser.age(-1).equals("0s"), "negative display age");
        check(StorageSightingBrowser.age(60 * SECOND).equals("1m 0s"), "minute boundary");
        check(StorageSightingBrowser.distance(4).equals("2 blocks"), "plural distance");
        check(StorageSightingBrowser.page(result.entries(), 0, Integer.MAX_VALUE).entries().size() == 1, "large page size");
    }

    private static List<StorageSightings.Sighting> fixture(Random random) {
        var types = List.of(BlockEntityTypes.CHEST, BlockEntityTypes.TRAPPED_CHEST, BlockEntityTypes.BARREL,
            BlockEntityTypes.SHULKER_BOX, BlockEntityTypes.ENDER_CHEST, BlockEntityTypes.FURNACE);
        List<StorageSightings.Sighting> result = new ArrayList<>();
        for (int i = 0; i < 350; i++) {
            // Unique x coordinates keep the fixture faithful to the one-observation-per-position cache.
            BlockPos pos = new BlockPos(i * 3 - 525, random.nextInt(401) - 200, random.nextInt(81) - 40);
            result.add(new StorageSightings.Sighting(pos, types.get(random.nextInt(types.size())),
                NOW - random.nextInt(400) * SECOND));
        }
        return result;
    }

    private static boolean referenceCategory(StorageSightingBrowser.Category category, BlockEntityType<?> type) {
        return switch (category) {
            case All -> true;
            case Chests -> type == BlockEntityTypes.CHEST || type == BlockEntityTypes.TRAPPED_CHEST;
            case Barrels -> type == BlockEntityTypes.BARREL;
            case Shulkers -> type == BlockEntityTypes.SHULKER_BOX;
            case EnderChests -> type == BlockEntityTypes.ENDER_CHEST;
            case Other -> type == BlockEntityTypes.FURNACE;
        };
    }

    private static Comparator<StorageSightings.Sighting> referenceOrder(StorageSightingBrowser.Order order) {
        Comparator<StorageSightings.Sighting> coordinates = Comparator.comparingInt((StorageSightings.Sighting s) -> s.pos().getX())
            .thenComparingInt(s -> s.pos().getY()).thenComparingInt(s -> s.pos().getZ());
        Comparator<StorageSightings.Sighting> newest = Comparator.comparingLong(StorageSightings.Sighting::seenAtNanos).reversed().thenComparing(coordinates);
        return switch (order) {
            case Nearest -> Comparator.comparingDouble((StorageSightings.Sighting s) -> distanceSquared(s.pos())).thenComparing(newest);
            case Newest, MostInChunk -> newest;
            case Oldest -> Comparator.comparingLong(StorageSightings.Sighting::seenAtNanos).thenComparing(coordinates);
        };
    }

    private static double distanceSquared(BlockPos pos) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        return x * x + y * y + z * z;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
