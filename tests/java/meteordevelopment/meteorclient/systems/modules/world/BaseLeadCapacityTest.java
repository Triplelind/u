/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;

import java.util.List;

public final class BaseLeadCapacityTest {
    public static void main(String[] args) {
        check(BaseLeadClusters.capacityForSections(24) == 512, "ordinary worlds retain their allocation limit");
        check(BaseLeadClusters.capacityForSections(64) == 512, "64 sections fit the original cap");
        check(BaseLeadClusters.capacityForSections(200) == 1600, "two layers of four cells per section");
        check(BaseLeadClusters.capacityForSections(Integer.MAX_VALUE) == 2048, "unusual data must remain bounded");
        check(BaseLeadClusters.capacityForSections(-1) == 512, "negative section counts do not overflow");
        expectIllegal(0);
        expectIllegal(2049);

        var oldLimit = new BaseLeadClusters.Accumulator();
        var expanded = new BaseLeadClusters.Accumulator(BaseLeadClusters.capacityForSections(200));
        // Fill all 1,600 possible cells in a tall chunk. The final storage and station
        // would have been dropped when the fixed 512-cell cap was reached.
        for (int layer = 0; layer < 400; layer++) {
            for (int x : new int[] {0, 8}) for (int z : new int[] {0, 8}) {
                BlockPos pos = new BlockPos(x, layer * 8, z);
                oldLimit.observe(BaseLeadClusters.Kind.LIGHT, pos);
                expanded.observe(BaseLeadClusters.Kind.LIGHT, pos);
            }
        }
        BlockPos high = new BlockPos(8, 399 * 8, 8);
        for (var accumulator : List.of(oldLimit, expanded)) {
            accumulator.observe(BaseLeadClusters.Kind.STORAGE, high);
            accumulator.observe(BaseLeadClusters.Kind.STATION, high);
            for (int i = 0; i < 4; i++) accumulator.observe(BaseLeadClusters.Kind.BUILDING, high);
        }
        check(oldLimit.snapshot().truncated(), "fixed cap must expose incomplete coverage");
        check(BaseLeadClusters.find(List.of(oldLimit.snapshot()), List.of()).isEmpty(), "old cap fixture must omit the high clue");
        var complete = expanded.snapshot();
        check(!complete.truncated() && complete.cells().size() == 1600, "geometry-sized scan should keep every cell");
        var leads = BaseLeadClusters.find(List.of(complete), List.of());
        check(leads.size() == 1 && leads.getFirst().anchor().equals(high), "high-altitude lead should be retained");
    }

    private static void expectIllegal(int limit) {
        try {
            new BaseLeadClusters.Accumulator(limit);
            throw new AssertionError("invalid limit accepted");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
