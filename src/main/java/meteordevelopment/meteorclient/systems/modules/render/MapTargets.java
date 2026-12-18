/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.saveddata.maps.MapId;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Reads coordinates from an item component; map display pixels are not world coordinates. */
final class MapTargets {
    static final int MAX_MARKERS = 64;
    private static final double WORLD_LIMIT = 30_000_000;

    record Marker(String key, String type, double x, double z) {
        String name() {
            String path = type.substring(type.indexOf(':') + 1).replace('_', ' ');
            int count = path.codePointCount(0, path.length());
            return count > 32 ? path.substring(0, path.offsetByCodePoints(0, 32)) + "…" : path;
        }
        int blockX() { return (int) Math.floor(x); }
        int blockZ() { return (int) Math.floor(z); }
    }
    record Snapshot(MapId mapId, List<Marker> markers, boolean truncated) {}

    private MapTargets() {}

    static Snapshot read(MapId id, MapDecorations decorations) {
        if (id == null || decorations == null) return null;
        List<Marker> markers = new ArrayList<>();
        boolean truncated = false;
        for (Map.Entry<String, MapDecorations.Entry> row : decorations.decorations().entrySet()) {
            var value = row.getValue();
            if (row.getKey() == null || value == null || value.type() == null || value.type().value() == null) continue;
            double x = value.x(), z = value.z();
            if (!valid(x, z)) continue;
            if (markers.size() == MAX_MARKERS) { truncated = true; break; }
            markers.add(new Marker(row.getKey(), value.type().value().assetId().toString(), x, z));
        }
        return new Snapshot(id, List.copyOf(markers), truncated);
    }

    static boolean valid(double x, double z) {
        return Double.isFinite(x) && Double.isFinite(z) && Math.abs(x) <= WORLD_LIMIT && Math.abs(z) <= WORLD_LIMIT;
    }

    /** Signed bearing relative to Minecraft camera yaw: positive turns right. */
    static double bearing(double dx, double dz, double yaw) {
        double angle = Math.toDegrees(Math.atan2(-dx, dz)) - yaw;
        return ((angle % 360 + 540) % 360) - 180;
    }

    static String direction(double angle) {
        if (Math.abs(angle) < 8) return "Ahead";
        if (Math.abs(angle) >= 172) return "Behind";
        return (angle < 0 ? "Left " : "Right ") + Math.round(Math.abs(angle)) + "°";
    }
}
