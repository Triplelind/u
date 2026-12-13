/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.misc;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Tracks entries across complete client snapshots, including removals and later re-entry. */
final class PlayerWatchTracker {
    private final Set<UUID> previous = new HashSet<>();
    private final Set<UUID> current = new HashSet<>();

    boolean observe(UUID id) {
        return current.add(id) && !previous.contains(id);
    }

    boolean enter(UUID id) {
        return previous.add(id) && !current.contains(id);
    }

    void remove(UUID id) {
        previous.remove(id);
        current.remove(id);
    }

    boolean contains(UUID id) {
        return current.contains(id);
    }

    void finish() {
        previous.clear();
        previous.addAll(current);
        current.clear();
    }

    void reset() {
        previous.clear();
        current.clear();
    }

    static boolean isStaff(String name, List<String> staffNames) {
        return staffNames.stream().anyMatch(configured -> configured.trim().equalsIgnoreCase(name));
    }
}
