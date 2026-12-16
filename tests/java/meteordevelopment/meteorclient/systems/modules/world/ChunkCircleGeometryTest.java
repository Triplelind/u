/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

public final class ChunkCircleGeometryTest {
    public static void main(String[] args) {
        ChunkCircleGeometry geometry = new ChunkCircleGeometry();
        for (int segments : new int[] {3, 24, 128, 24}) {
            for (double radius : new double[] {0.5, 10, 128, 10}) {
                geometry.update(radius, segments);
                for (int i = 0; i <= segments; i++) {
                    double angle = i * Math.PI * 2 / segments;
                    check(geometry.x(i) == Math.cos(angle) * radius, "x at segment " + i);
                    check(geometry.z(i) == Math.sin(angle) * radius, "z at segment " + i);
                }
                // Updating with unchanged settings must preserve every endpoint.
                double last = geometry.z(segments);
                geometry.update(radius, segments);
                check(geometry.z(segments) == last, "unchanged settings");
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
