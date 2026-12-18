/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapId;

import java.util.LinkedHashMap;
import java.util.Map;

public final class MapTargetsTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var type = Holder.direct(new MapDecorationType(Identifier.parse("minecraft:ancient_city"), true, false));
        var rows = new LinkedHashMap<String, MapDecorations.Entry>();
        rows.put("target", new MapDecorations.Entry(type, -12.25, 230.75, 90));
        rows.put("nan", new MapDecorations.Entry(type, Double.NaN, 0, 0));
        rows.put("infinite", new MapDecorations.Entry(type, 0, Double.POSITIVE_INFINITY, 0));
        rows.put("outside", new MapDecorations.Entry(type, 30_000_001, 0, 0));
        var snapshot = MapTargets.read(new MapId(42), new MapDecorations(rows));
        check(snapshot.markers().size() == 1 && !snapshot.truncated(), "Invalid coordinates are ignored");
        var marker = snapshot.markers().getFirst();
        check(marker.name().equals("ancient city") && marker.blockX() == -13 && marker.blockZ() == 230, "Coordinates use floor, including negative values");
        check(snapshot.mapId().id() == 42 && marker.key().equals("target"), "Map and marker identities survive selection");
        check(MapTargets.read(null, new MapDecorations(rows)) == null && MapTargets.read(new MapId(1), null) == null,
            "Missing map ID or component is unavailable");
        check(MapTargets.valid(-30_000_000, 30_000_000), "World-coordinate edge is accepted");
        rows.clear();
        for (int i = 0; i < 65; i++) rows.put("id" + i, new MapDecorations.Entry(type, i, 0, 0));
        var capped = MapTargets.read(new MapId(1), new MapDecorations(rows));
        check(capped.markers().size() == 64 && capped.truncated(), "Marker list is bounded and reports truncation");
        rows.clear();
        check(capped.markers().size() == 64, "The snapshot does not change with its source");
        check(MapTargets.read(new MapId(1), new MapDecorations(Map.of())).markers().isEmpty(), "Empty components have no markers");

        near(MapTargets.bearing(0, 10, 0), 0, "South is ahead facing south");
        near(MapTargets.bearing(-10, 0, 0), 90, "West is right facing south");
        near(MapTargets.bearing(10, 0, 0), -90, "East is left facing south");
        near(MapTargets.bearing(0, -10, 0), -180, "North is behind facing south");
        near(MapTargets.bearing(0, 10, 720), 0, "Wrapped yaw is normalized");
        check(MapTargets.direction(-180).equals("Behind") && MapTargets.direction(2).equals("Ahead")
            && MapTargets.direction(90).equals("Right 90°"), "Direction text uses the horizontal bearing");
    }

    private static void near(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 0.001, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
