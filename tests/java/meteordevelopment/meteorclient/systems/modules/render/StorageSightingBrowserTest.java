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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

public final class StorageSightingBrowserTest {
    private static final long SECOND = 1_000_000_000L;
    private static final Function<BlockEntityType<?>, String> NAMES = type -> {
        if (type == BlockEntityTypes.CHEST) return "Chest";
        if (type == BlockEntityTypes.TRAPPED_CHEST) return "Trapped chest";
        if (type == BlockEntityTypes.BARREL) return "Barrel";
        if (type == BlockEntityTypes.SHULKER_BOX) return "Shulker box";
        if (type == BlockEntityTypes.ENDER_CHEST) return "Ender chest";
        return "Other";
    };

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        filtersAndExpiration();
        ordersAndGroups();
        pagesAndSnapshots();
        rangeAndExtremeCoordinates();
        reloadedAndChangedLocations();
        randomizedNearestReference();
        invalidInputs();
    }

    private static void filtersAndExpiration() {
        var history = new StorageSightings(10);
        history.observe(new BlockPos(0, 0, 0), BlockEntityTypes.CHEST, 0);
        history.observe(new BlockPos(1, 0, 0), BlockEntityTypes.TRAPPED_CHEST, 3 * SECOND);
        history.observe(new BlockPos(2, 0, 0), BlockEntityTypes.BARREL, 5 * SECOND);
        history.observe(new BlockPos(3, 0, 0), BlockEntityTypes.SHULKER_BOX, 6 * SECOND);
        history.observe(new BlockPos(4, 0, 0), BlockEntityTypes.ENDER_CHEST, 7 * SECOND);
        history.observe(new BlockPos(5, 0, 0), BlockEntityTypes.FURNACE, 8 * SECOND);
        var all = query(history, 10 * SECOND, 10 * SECOND, StorageSightingBrowser.Category.All,
            StorageSightingBrowser.Order.Newest, "", 0);
        check(all.entries().size() == 5, "lifetime is exclusive at the expiry boundary");
        var chests = query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.Chests,
            StorageSightingBrowser.Order.Newest, " ChEsT ", 0);
        check(chests.entries().size() == 2, "chest filter includes trapped chests and ignores case");
        check(query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.EnderChests,
            StorageSightingBrowser.Order.Newest, "", 0).entries().size() == 1, "ender chest is separate");
        check(query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.Other,
            StorageSightingBrowser.Order.Newest, "", 0).entries().getFirst().type() == BlockEntityTypes.FURNACE,
            "other filter keeps nonstandard storage");
        String coordinate = new BlockPos(2, 0, 0).toShortString();
        check(query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.All,
            StorageSightingBrowser.Order.Newest, coordinate, 0).entries().getFirst().type() == BlockEntityTypes.BARREL,
            "coordinate search selects a location");
    }

    private static void ordersAndGroups() {
        var history = new StorageSightings(10);
        history.observe(new BlockPos(-1, 0, -1), BlockEntityTypes.CHEST, 2 * SECOND);
        history.observe(new BlockPos(-16, 0, -16), BlockEntityTypes.BARREL, 5 * SECOND);
        history.observe(new BlockPos(-17, 0, -1), BlockEntityTypes.CHEST, 7 * SECOND);
        history.observe(new BlockPos(20, 0, 1), BlockEntityTypes.BARREL, 9 * SECOND);
        var nearest = query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.All,
            StorageSightingBrowser.Order.Nearest, "", 0);
        check(nearest.entries().getFirst().pos().equals(new BlockPos(-1, 0, -1)), "nearest entry first");
        check(nearest.groups().size() == 3, "negative positions use floor-based chunk coordinates");
        check(StorageSightingBrowser.inChunk(nearest, new ChunkPos(-1, -1)).size() == 2,
            "two positions belong to the same negative chunk");
        var largest = query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.All,
            StorageSightingBrowser.Order.MostInChunk, "", 0);
        check(largest.groups().getFirst().chunk().equals(new ChunkPos(-1, -1)), "largest chunk first");
        check(largest.groups().getFirst().newestAgeNanos() == 5 * SECOND, "group age is its latest observation");
        check(largest.groups().getFirst().nearest().pos().equals(new BlockPos(-1, 0, -1)), "group anchor is nearest actual storage");
        var newest = query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.All,
            StorageSightingBrowser.Order.Newest, "", 0);
        check(newest.entries().getFirst().pos().equals(new BlockPos(20, 0, 1)), "newest first");
        var oldest = query(history, 10 * SECOND, 20 * SECOND, StorageSightingBrowser.Category.All,
            StorageSightingBrowser.Order.Oldest, "", 0);
        check(oldest.entries().getFirst().pos().equals(new BlockPos(-1, 0, -1)), "oldest first");
        check(StorageSightingBrowser.inChunk(oldest, new ChunkPos(40, 40)).isEmpty(), "unknown chunk is empty");
    }

    private static void pagesAndSnapshots() {
        var page = StorageSightingBrowser.page(List.of(1, 2, 3, 4, 5), 99, 2);
        check(page.index() == 2 && page.pages() == 3 && page.total() == 5 && page.entries().equals(List.of(5)), "page clamps to last");
        check(StorageSightingBrowser.page(List.of(1), -1, 10).index() == 0, "negative page clamps");
        var empty = StorageSightingBrowser.page(List.of(), Integer.MAX_VALUE, 3);
        check(empty.index() == 0 && empty.pages() == 1 && empty.entries().isEmpty(), "empty page is stable");
        try { page.entries().clear(); throw new AssertionError("page mutable"); }
        catch (UnsupportedOperationException expected) { }
        var history = new StorageSightings(4);
        history.observe(new BlockPos(0, 0, 0), BlockEntityTypes.CHEST, 1);
        var snapshot = query(history, 2, 100, StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Nearest, "", 0);
        history.clear();
        check(snapshot.entries().size() == 1, "snapshot does not change when observations are cleared");
        try { snapshot.groups().getFirst().entries().clear(); throw new AssertionError("group mutable"); }
        catch (UnsupportedOperationException expected) { }
    }

    private static void rangeAndExtremeCoordinates() {
        var history = new StorageSightings(4);
        history.observe(new BlockPos(2, 0, 0), BlockEntityTypes.CHEST, 1);
        history.observe(new BlockPos(0, 9, 0), BlockEntityTypes.BARREL, 2);
        history.observe(new BlockPos(Integer.MIN_VALUE, 0, Integer.MAX_VALUE), BlockEntityTypes.CHEST, 3);
        var close = query(history, 10, 100, StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Nearest, "", 3);
        check(close.entries().size() == 1 && close.entries().getFirst().type() == BlockEntityTypes.CHEST,
            "distance filter uses all three axes");
        check(query(history, 10, 100, StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Nearest, "", 0)
            .entries().size() == 3, "zero range is unlimited even for extreme positions");
        check(StorageSightingBrowser.age(125 * SECOND).equals("2m 5s"), "age formatting");
        check(StorageSightingBrowser.distance(1).equals("1 block"), "singular distance");
    }

    private static void reloadedAndChangedLocations() {
        var history = new StorageSightings(5);
        var pos = new BlockPos(-1, 20, -1);
        history.observe(pos, BlockEntityTypes.CHEST, 1);
        var selected = query(history, 2, 100, StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Newest, "", 0)
            .entries().getFirst();
        check(history.get(selected.pos()).seenAtNanos() == selected.seenAt(), "selected observation is current");
        history.observe(pos, BlockEntityTypes.BARREL, 3);
        check(history.get(selected.pos()).type() != selected.type(), "changed type invalidates an old menu selection");
        history.onChunkLoaded(new ChunkPos(-1, -1));
        check(history.get(pos) == null, "reloading a chunk invalidates its historical selection");
    }

    private static void randomizedNearestReference() {
        var random = new Random(64818);
        for (int run = 0; run < 100; run++) {
            var history = new StorageSightings(512);
            for (int i = 0; i < 300; i++) {
                history.observe(new BlockPos(random.nextInt(401) - 200, random.nextInt(100) - 50,
                    random.nextInt(401) - 200), BlockEntityTypes.CHEST, i);
            }
            var actual = query(history, 500, 1000, StorageSightingBrowser.Category.All,
                StorageSightingBrowser.Order.Nearest, "", 0);
            List<BlockPos> reference = new ArrayList<>();
            history.newestFirst().forEach(sighting -> reference.add(sighting.pos()));
            reference.sort(Comparator.comparingDouble(StorageSightingBrowserTest::distanceSquared)
                .thenComparing(Comparator.comparingLong((BlockPos p) -> history.get(p).seenAtNanos()).reversed())
                .thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ));
            check(actual.entries().stream().map(StorageSightingBrowser.Entry::pos).toList().equals(reference),
                "nearest ordering differs from brute-force reference");
            Set<BlockPos> grouped = new HashSet<>();
            actual.groups().forEach(group -> group.entries().forEach(entry -> {
                check(entry.chunk().equals(group.chunk()), "group contains a different chunk");
                check(grouped.add(entry.pos()), "position repeated in groups");
            }));
            check(grouped.size() == reference.size(), "grouping lost an observation");
        }
    }

    private static double distanceSquared(BlockPos pos) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        return x * x + y * y + z * z;
    }

    private static void invalidInputs() {
        expectIllegal(() -> StorageSightingBrowser.page(List.of(), 0, 0));
        expectIllegal(() -> StorageSightingBrowser.build(List.of(), Double.NaN, 0, 0, 0, 1,
            StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Nearest, "", 0, _ -> true, NAMES));
        expectIllegal(() -> StorageSightingBrowser.build(List.of(), 0, 0, 0, 0, 0,
            StorageSightingBrowser.Category.All, StorageSightingBrowser.Order.Nearest, "", 0, _ -> true, NAMES));
    }

    private static StorageSightingBrowser.Snapshot query(StorageSightings history, long now, long lifetime,
        StorageSightingBrowser.Category category, StorageSightingBrowser.Order order, String search, int range) {
        return StorageSightingBrowser.build(history.newestFirst(), 0, 0, 0, now, lifetime, category, order, search, range, _ -> true, NAMES);
    }

    private static void expectIllegal(Runnable action) {
        try { action.run(); throw new AssertionError("expected IllegalArgumentException"); }
        catch (IllegalArgumentException expected) { }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
