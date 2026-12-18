/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

import java.util.ArrayDeque;

/** A receipt for one selected location. Holds observations, never world or chunk references. */
final class StorageMarkerReceipt {
    private static final int HISTORY_LIMIT = 3;
    private static final String CURRENT_WAYPOINT = "Storage marker";
    private static final String LAST_SEEN_WAYPOINT = "Last seen storage";
    private final ArrayDeque<Observation> history = new ArrayDeque<>(HISTORY_LIMIT);
    private BlockPos pos;

    enum Status {
        BlockEntity("Storage confirmed", "Client block entity"),
        BlockState("Storage confirmed", "Received block state"),
        Scanning("Storage scan pending", "Waiting for block state scan"),
        FallbackOff("Block state scan is off", "No block entity at this location"),
        NotIndexed("Storage is not indexed yet", "No marker in scan results"),
        Filtered("Storage filtered out", "Storage type excluded in settings"),
        HiddenOpened("Previously opened marker is hidden", "Opened Rendering settings"),
        Changed("Storage no longer reported here", "Current client block state"),
        Unloaded("Chunk is no longer loaded", "Current block is unknown");

        final String label, source;

        Status(String label, String source) {
            this.label = label;
            this.source = source;
        }
    }

    record Observation(Status status, Block block, long millis) {}

    BlockPos pos() { return pos; }
    Observation current() { return history.peekFirst(); }
    Iterable<Observation> history() { return history; }

    String waypointName() {
        Observation observation = current();
        if (pos == null || observation == null) return null;
        return observation.status == Status.BlockEntity || observation.status == Status.BlockState
            ? CURRENT_WAYPOINT : LAST_SEEN_WAYPOINT;
    }

    static boolean isStorageWaypointName(String name) {
        return CURRENT_WAYPOINT.equals(name) || LAST_SEEN_WAYPOINT.equals(name);
    }

    void select(BlockPos pos) {
        if (pos.equals(this.pos)) return;
        clear();
        this.pos = pos.immutable();
    }

    boolean selectIfPresent(BlockPos pos) {
        if (pos == null) return false;
        select(pos);
        return true;
    }

    void observe(Status status, Block block, long millis) {
        if (pos == null) return;
        var previous = current();
        if (previous != null && previous.status == status && previous.block == block) return;
        if (history.size() == HISTORY_LIMIT) history.removeLast();
        history.addFirst(new Observation(status, block, millis));
    }

    void clear() {
        pos = null;
        history.clear();
    }
}
