/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Orders observed group centers without treating them as confirmed storage blocks. */
final class StorageGroupBrowser {
    record Entry(StorageClusters.Group group, BlockPos center, double distanceSquared) {}

    static List<Entry> nearest(List<StorageClusters.Group> groups, double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return List.of();
        List<Entry> result = new ArrayList<>();
        for (StorageClusters.Group group : groups) {
            if (group == null || group.blocks() < 1 || !Double.isFinite(group.x())
                || !Double.isFinite(group.y()) || !Double.isFinite(group.z())) continue;
            double dx = group.x() - x, dy = group.y() - y, dz = group.z() - z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (!Double.isFinite(distance)) continue;
            result.add(new Entry(group, BlockPos.containing(group.x(), group.y(), group.z()), distance));
        }
        result.sort(Comparator.comparingDouble(Entry::distanceSquared)
            .thenComparingInt(entry -> entry.center().getX())
            .thenComparingInt(entry -> entry.center().getY())
            .thenComparingInt(entry -> entry.center().getZ())
            .thenComparing(Comparator.comparingInt((Entry entry) -> entry.group().blocks()).reversed()));
        return List.copyOf(result);
    }

    static boolean isFresh(long captured, long latest, long now, long maxAge) {
        long age = now - captured;
        return captured == latest && maxAge >= 0 && age >= 0 && age <= maxAge;
    }

    static boolean canAct(Entry entry, List<StorageClusters.Group> groups, long captured, long latest, long now, long maxAge) {
        return isFresh(captured, captured, now, maxAge)
            && isFresh(latest, latest, now, maxAge)
            && groups.contains(entry.group());
    }
}
