/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import java.util.Map;

import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Cell.FLOOR;
import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Cell.LAVA;
import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Cell.OPEN;
import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Cell.UNCERTAIN;
import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Hazard.DROP;
import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Hazard.NO_LANDING;
import static meteordevelopment.meteorclient.systems.modules.player.DescentProbe.Hazard.VOID;

public final class DescentProbeTest {
    public static void main(String[] args) {
        // A close landing blocks lava behind it. A measured drop is reported at the inclusive threshold.
        expect(null, scan(64, -64, 16, 4, Map.of(62, FLOOR, 61, LAVA)));
        expect(new DescentProbe.Warning(DROP, 4), scan(64, -64, 16, 4, Map.of(60, FLOOR)));
        expect(new DescentProbe.Warning(DescentProbe.Hazard.LAVA, 6), scan(64, -64, 16, 4, Map.of(58, LAVA)));

        // Water and partial supports are classified as uncertain by the adapter.
        expect(new DescentProbe.Warning(DescentProbe.Hazard.UNCERTAIN, 3),
            scan(64, -64, 16, 4, Map.of(61, UNCERTAIN, 58, LAVA)));
        expect(new DescentProbe.Warning(NO_LANDING, 4), scan(64, -64, 4, 4, Map.of(59, LAVA)));

        // At the last world row, solid floor is a landing and open space is a void warning.
        expect(new DescentProbe.Warning(VOID, 2), scan(-62, -64, 2, 4, Map.of()));
        expect(null, scan(-62, -64, 2, 4, Map.of(-64, FLOOR)));
        expect(new DescentProbe.Warning(VOID, 0), scan(0, 0, 16, 4, Map.of()));
    }

    private static DescentProbe.Warning scan(int floor, int min, int limit, int drop, Map<Integer, DescentProbe.Cell> cells) {
        return DescentProbe.inspect(floor, min, limit, drop, y -> {
            if (y < min || y >= floor || y < floor - limit) throw new AssertionError("Read outside scan: " + y);
            return cells.getOrDefault(y, OPEN);
        });
    }

    private static void expect(DescentProbe.Warning expected, DescentProbe.Warning actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
