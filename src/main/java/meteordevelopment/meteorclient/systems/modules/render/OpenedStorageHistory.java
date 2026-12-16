/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Keeps opened coordinates for this connection only, with a separate set for each dimension. */
final class OpenedStorageHistory {
    private WeakReference<Object> session = new WeakReference<>(null);
    private final Map<ResourceKey<Level>, Set<BlockPos>> dimensions = new HashMap<>();

    Set<BlockPos> in(Object connection, ResourceKey<Level> dimension) {
        if (session.get() != connection) {
            clear();
            session = new WeakReference<>(connection);
        }
        return connection == null ? Set.of() : dimensions.computeIfAbsent(dimension, key -> new HashSet<>());
    }

    void clear() {
        dimensions.clear();
        session.clear();
    }
}
