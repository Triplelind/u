/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class BaseLeadComputationTest {
    public static void main(String[] args) {
        var calls = new AtomicInteger();
        var lead = new BaseLeadClusters.Lead(new BlockPos(1, 2, 3), 9, EnumSet.of(BaseLeadClusters.Kind.STORAGE), false);
        var calculation = new BaseLeadComputation((snapshots, floors) -> { calls.incrementAndGet(); return List.of(lead); });
        var scan = new BaseLeadClusters.Accumulator();
        scan.observe(BaseLeadClusters.Kind.STORAGE, new BlockPos(1, 2, 3));
        var snapshots = new ArrayList<BaseLeadClusters.Snapshot>();
        snapshots.add(scan.snapshot());
        var mutableFloor = new BlockPos.MutableBlockPos(3, 2, 4);
        var floors = new ArrayList<BlockPos>();
        floors.add(mutableFloor);
        var first = calculation.find(snapshots, floors);
        var same = calculation.find(new ArrayList<>(snapshots), new ArrayList<>(floors));
        check(calls.get() == 1 && first == same, "identical current data reuses the computed leads");
        mutableFloor.set(4, 2, 4);
        calculation.find(snapshots, floors);
        check(calls.get() == 2, "mutating an input position cannot mutate the cached key");
        floors.clear();
        calculation.find(snapshots, floors);
        check(calls.get() == 3, "removing floor evidence invalidates the result");
        snapshots.clear();
        calculation.find(snapshots, floors);
        check(calls.get() == 4, "unloading a chunk invalidates the result");
        scan.observe(BaseLeadClusters.Kind.STATION, new BlockPos(2, 2, 3));
        snapshots.add(scan.snapshot());
        calculation.find(snapshots, floors);
        check(calls.get() == 5, "changed chunk evidence is rescored");
        calculation.clear();
        calculation.find(snapshots, floors);
        check(calls.get() == 6, "world or dimension reset drops the previous result");
        try { first.add(lead); throw new AssertionError("cached results are mutable"); }
        catch (UnsupportedOperationException expected) { }

        var failures = new AtomicInteger();
        var retry = new BaseLeadComputation((chunks, positions) -> {
            if (failures.getAndIncrement() == 0) throw new IllegalStateException("synthetic failure");
            return List.of(lead);
        });
        try { retry.find(snapshots, floors); throw new AssertionError("failure swallowed"); }
        catch (IllegalStateException expected) { }
        check(retry.find(snapshots, floors).equals(List.of(lead)) && failures.get() == 2,
            "a failed computation does not cache a partial result");
    }

    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
}
