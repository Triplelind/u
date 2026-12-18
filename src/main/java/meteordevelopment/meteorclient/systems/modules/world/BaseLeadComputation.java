/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** Reuses a calculation only after the caller has rechecked loaded chunks and current floor observations. */
final class BaseLeadComputation {
    @FunctionalInterface
    interface Calculator {
        List<BaseLeadClusters.Lead> find(List<BaseLeadClusters.Snapshot> snapshots, List<BlockPos> floors);
    }

    private final Calculator calculator;
    private List<BaseLeadClusters.Snapshot> previousSnapshots;
    private List<BlockPos> previousFloors;
    private List<BaseLeadClusters.Lead> previousLeads;

    BaseLeadComputation() { this(BaseLeadClusters::find); }
    BaseLeadComputation(Calculator calculator) { this.calculator = calculator; }

    List<BaseLeadClusters.Lead> find(List<BaseLeadClusters.Snapshot> snapshots, List<BlockPos> floors) {
        if (previousLeads != null && snapshots.equals(previousSnapshots) && floors.equals(previousFloors)) return previousLeads;
        List<BaseLeadClusters.Snapshot> stableSnapshots = List.copyOf(snapshots);
        List<BlockPos> stableFloors = new ArrayList<>(floors.size());
        for (BlockPos pos : floors) stableFloors.add(pos.immutable());
        stableFloors = List.copyOf(stableFloors);
        // Commit all three only after a successful calculation.
        List<BaseLeadClusters.Lead> leads = List.copyOf(calculator.find(stableSnapshots, stableFloors));
        previousSnapshots = stableSnapshots;
        previousFloors = stableFloors;
        previousLeads = leads;
        return leads;
    }

    void clear() {
        previousSnapshots = null;
        previousFloors = null;
        previousLeads = null;
    }
}
