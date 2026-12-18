/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class ReceivedItemFinderTest {
    private static final ReceivedItemFinder.Source SHELF = ReceivedItemFinder.Source.Shelf;
    private static final ReceivedItemFinder.Source CAMPFIRE = ReceivedItemFinder.Source.Campfire;
    private static final ReceivedItemFinder.Source SHULKER = ReceivedItemFinder.Source.ShulkerItem;

    public static void main(String[] args) {
        queryMatchesNamesAndIds();
        nearestSelectionIsBounded();
        sourceAndRangeFilters();
        largeSamplesAreMarkedPartial();
        invalidInputIsRejected();
        snapshotsAreIndependent();
        textAndAgeAreBounded();
        randomizedNearestMatchesReference();
    }

    private static void queryMatchesNamesAndIds() {
        var query = new ReceivedItemFinder.Query("DIAMOND sword");
        check(query.matches("minecraft:diamond_sword", "Diamond Sword"), "name and ID matches ignore case");
        check(!query.matches("minecraft:diamond", "Diamond"), "all query terms must match");
        check(new ReceivedItemFinder.Query("diamond_sword").matches("minecraft:diamond_sword", "Blade"),
            "underscores are searchable as spaces");
        check(new ReceivedItemFinder.Query(null).matches("minecraft:stone", "Stone"), "empty query matches");
        check(new ReceivedItemFinder.Query("name minecraft").matches("minecraft:paper", "Name"),
            "terms can match name and identifier separately");
    }

    private static void nearestSelectionIsBounded() {
        var collector = collector("", ReceivedItemFinder.SourceFilter.All, 2, 64);
        offer(collector, SHELF, 10, 5, "minecraft:apple", "Apple", 3);
        offer(collector, CAMPFIRE, 1, 0, "minecraft:beef", "Beef", 1);
        offer(collector, SHULKER, -2, 0, "minecraft:diamond", "Diamond", 2);
        var snapshot = collector.finish(100);
        check(snapshot.entries().size() == 2, "retains only the limit");
        check(snapshot.entries().get(0).itemName().equals("Diamond"), "distance ties sort by coordinates");
        check(snapshot.entries().get(1).itemName().equals("Beef"), "retains nearer observations");
        check(snapshot.omittedMatches() == 1, "reports the omitted farthest match");
        check(!snapshot.partial(), "result limit is distinct from incomplete source scan");
    }

    private static void sourceAndRangeFilters() {
        var collector = collector("iron", ReceivedItemFinder.SourceFilter.Shelves, 8, 5);
        check(!collector.beginSource(CAMPFIRE, BlockPos.ZERO), "unselected source is skipped");
        check(!collector.beginSource(SHELF, new BlockPos(6, 0, 0)), "outside range is skipped");
        offer(collector, SHELF, 0, 0, "minecraft:iron_ingot", "Iron Ingot", 12);
        offer(collector, SHELF, 1, 0, "minecraft:gold_ingot", "Gold Ingot", 4);
        var result = collector.finish(101);
        check(result.entries().size() == 1, "query filters observed stacks");
        check(result.searchedSources() == 2, "counts only accepted sources");
        check(result.entries().getFirst().count() == 12, "preserves received stack count");
    }

    private static void largeSamplesAreMarkedPartial() {
        var collector = collector("", ReceivedItemFinder.SourceFilter.All, 1, 64);
        for (int i = 0; i < ReceivedItemFinder.MAX_SOURCES; i++) {
            check(collector.beginSource(SHELF, BlockPos.ZERO), "sources inside budget are visited");
        }
        check(!collector.beginSource(SHELF, BlockPos.ZERO), "source work has a fixed cap");
        var result = collector.finish(100);
        check(result.partial() && result.searchedSources() == ReceivedItemFinder.MAX_SOURCES,
            "budget exhaustion is visible");
        var overflow = collector("", ReceivedItemFinder.SourceFilter.All, 1, 64);
        overflow.markPartial();
        check(overflow.finish(100).partial(), "truncated source contents are visible");
    }

    private static void invalidInputIsRejected() {
        expectInvalid(() -> collector("", null, 2, 20));
        expectInvalid(() -> collector("", ReceivedItemFinder.SourceFilter.All, 0, 20));
        expectInvalid(() -> collector("", ReceivedItemFinder.SourceFilter.All, ReceivedItemFinder.MAX_RESULTS + 1, 20));
        expectInvalid(() -> collector("", ReceivedItemFinder.SourceFilter.All, 2, 0));
        expectInvalid(() -> new ReceivedItemFinder.Collector("", ReceivedItemFinder.SourceFilter.All, 2,
            Double.NaN, 0, 0, 20));
        var collector = collector("", ReceivedItemFinder.SourceFilter.All, 5, 20);
        check(!collector.beginSource(null, BlockPos.ZERO), "null source is rejected");
        check(!collector.beginSource(SHELF, null), "null position is rejected");
        collector.offer(SHELF, BlockPos.ZERO, null, "x", 1);
        collector.offer(SHELF, BlockPos.ZERO, "x", "x", 0);
        check(collector.finish(0).entries().isEmpty(), "invalid stacks are ignored");
    }

    private static void snapshotsAreIndependent() {
        var collector = collector("", ReceivedItemFinder.SourceFilter.All, 2, 20);
        offer(collector, SHELF, 1, 1, "minecraft:paper", "Paper", 1);
        var snapshot = collector.finish(20);
        offer(collector, SHELF, 2, 2, "minecraft:book", "Book", 1);
        check(snapshot.entries().size() == 1, "later offers cannot change an existing snapshot");
        try {
            snapshot.entries().clear();
            throw new AssertionError("snapshot entries should be immutable");
        } catch (UnsupportedOperationException expected) {
            // The browser can safely retain the observation.
        }
    }

    private static void textAndAgeAreBounded() {
        check(ReceivedItemFinder.clean("Iron\n  Sword", 64).equals("Iron Sword"), "control characters are cleaned");
        check(ReceivedItemFinder.clean("😀".repeat(65), 64).equals("😀".repeat(64) + "…"),
            "names are shortened on Unicode boundaries");
        check(ReceivedItemFinder.fresh(100, 109, 10), "unexpired observation");
        check(!ReceivedItemFinder.fresh(100, 110, 10), "observation expires at its limit");
        check(!ReceivedItemFinder.fresh(100, 99, 10), "future timestamp is not considered fresh");
        check(!ReceivedItemFinder.fresh(100, 100, 0), "invalid age limit is rejected");
    }

    private static void randomizedNearestMatchesReference() {
        Random random = new Random(1597);
        for (int round = 0; round < 50; round++) {
            int limit = 1 + random.nextInt(20);
            var collector = collector("", ReceivedItemFinder.SourceFilter.All, limit, 512);
            List<BlockPos> positions = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                BlockPos pos = new BlockPos(random.nextInt(201) - 100, 0, random.nextInt(201) - 100);
                positions.add(pos);
                if (collector.beginSource(SHELF, pos)) collector.offer(SHELF, pos, "minecraft:stone", "Stone", 1);
            }
            positions.sort((a, b) -> {
                double ad = distance(a), bd = distance(b);
                int result = Double.compare(ad, bd);
                if (result == 0) result = Integer.compare(a.getX(), b.getX());
                if (result == 0) result = Integer.compare(a.getZ(), b.getZ());
                return result;
            });
            var found = collector.finish(1).entries();
            check(found.size() == limit, "randomized sample is bounded");
            for (int i = 0; i < limit; i++) {
                check(found.get(i).pos().equals(positions.get(i)), "nearest selection matches reference");
            }
        }
    }

    private static double distance(BlockPos pos) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        return x * x + y * y + z * z;
    }

    private static ReceivedItemFinder.Collector collector(String query, ReceivedItemFinder.SourceFilter filter, int limit, int range) {
        return new ReceivedItemFinder.Collector(query, filter, limit, 0, 0, 0, range);
    }

    private static void offer(ReceivedItemFinder.Collector collector, ReceivedItemFinder.Source source, int x, int z,
                              String id, String name, int count) {
        var pos = new BlockPos(x, 0, z);
        if (collector.beginSource(source, pos)) collector.offer(source, pos, id, name, count);
    }

    private static void expectInvalid(Runnable run) {
        try {
            run.run();
            throw new AssertionError("expected invalid query rejection");
        } catch (IllegalArgumentException expected) {
            // Invalid parameters must not create an unbounded sample.
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
