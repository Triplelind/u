/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import java.util.List;

public final class StorageGroupBrowserTest {
    public static void main(String[] args) {
        var farther = new StorageClusters.Group(20.5, 64.5, 0.5, 8);
        var negative = new StorageClusters.Group(-1.5, 64.5, 0.5, 3);
        var positive = new StorageClusters.Group(2.5, 64.5, 0.5, 4);
        var bad = new StorageClusters.Group(Double.NaN, 64, 0, 2);
        var entries = StorageGroupBrowser.nearest(List.of(farther, positive, bad, negative), 0.5, 64.5, 0.5);
        check(entries.size() == 3, "invalid centers are omitted");
        check(entries.get(0).group().equals(negative) && entries.get(1).group().equals(positive)
            && entries.get(2).group().equals(farther), "groups ordered by distance with stable coordinate ties");
        check(entries.getFirst().center().equals(new BlockPos(-2, 64, 0)), "negative center uses floor coordinates");
        check(StorageGroupBrowser.nearest(List.of(farther), Double.NaN, 0, 0).isEmpty(), "invalid origin is ignored");
        check(StorageGroupBrowser.isFresh(100, 100, 110, 10), "age at limit is accepted");
        check(!StorageGroupBrowser.isFresh(100, 100, 111, 10), "expired snapshots are rejected");
        check(!StorageGroupBrowser.isFresh(100, 101, 105, 10), "replaced snapshots are rejected");
        check(!StorageGroupBrowser.isFresh(100, 100, 99, 10), "future snapshots are rejected");
        check(!StorageGroupBrowser.isFresh(100, 100, 100, -1), "invalid lifetime is rejected");
        var selected = entries.getFirst();
        check(StorageGroupBrowser.canAct(selected, List.of(negative), 100, 104, 105, 10), "unchanged groups remain actionable after a rescan");
        check(!StorageGroupBrowser.canAct(selected, List.of(positive), 100, 104, 105, 10), "removed groups cannot be acted on");
        check(!StorageGroupBrowser.canAct(selected, List.of(negative), 100, 104, 111, 10), "expired menu observations cannot be acted on");
        check(!StorageGroupBrowser.canAct(selected, List.of(negative), 100, 94, 105, 10), "expired current results cannot be acted on");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
