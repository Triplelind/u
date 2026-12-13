/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.waypoints.TrackedWaypoint;

import java.util.ArrayList;
import java.util.List;

final class ServerLocatorView {
    private final List<Marker> markers = new ArrayList<>();
    private final List<String> bearings = new ArrayList<>();
    private boolean dirty = true;

    void invalidate() {
        dirty = true;
    }

    void clear() {
        markers.clear();
        bearings.clear();
        invalidate();
    }

    void refresh(ClientLevel world, ClientPacketListener handler, Entity viewer) {
        if (!dirty) return;
        markers.clear();
        bearings.clear();
        handler.getWaypointManager().forEachWaypoint(viewer, waypoint -> {
            String name = waypoint.id().map(uuid -> {
                Entity source = world.getEntity(uuid);
                if (source != null) return source.getName().getString();
                var entry = handler.getPlayerInfo(uuid);
                return entry == null ? uuid.toString().substring(0, 8) : entry.getProfile().name();
            }, id -> id);
            if (waypoint instanceof TrackedWaypoint.Vec3iWaypoint point) {
                Vec3i pos = point.vector;
                markers.add(new Marker("Locator: " + name, pos.getX(), pos.getY(), pos.getZ(), false));
            } else if (waypoint instanceof TrackedWaypoint.ChunkWaypoint area) {
                ChunkPos pos = area.chunkPos;
                markers.add(new Marker("Locator chunk: " + name, pos.getMinBlockX(), 0, pos.getMinBlockZ(), true));
            } else if (waypoint instanceof TrackedWaypoint.AzimuthWaypoint bearing && Float.isFinite(bearing.angle)) {
                // Vanilla yaw starts at south, while compass bearings start at north.
                long degrees = Math.floorMod(Math.round(Math.toDegrees(bearing.angle) + 180), 360);
                bearings.add("Locator: " + name + " · " + degrees + "° (bearing only)");
            }
        });
        dirty = false;
    }

    List<Marker> markers() {
        return markers;
    }

    List<String> bearings() {
        return bearings;
    }

    // ChunkAccess markers carry X/Z only. Their display height comes from the viewer.
    record Marker(String label, int x, int y, int z, boolean chunk) {}
}
