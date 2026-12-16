/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

/** Reuses the same circle offsets for all chunk markers until the settings change. */
final class ChunkCircleGeometry {
    private double radius = Double.NaN;
    private double[] x = new double[0], z = new double[0];

    void update(double radius, int segments) {
        if (this.radius == radius && x.length == segments + 1) return;
        this.radius = radius;
        if (x.length != segments + 1) {
            x = new double[segments + 1];
            z = new double[segments + 1];
        }
        for (int i = 0; i <= segments; i++) {
            double angle = i * Math.PI * 2 / segments;
            x[i] = Math.cos(angle) * radius;
            z[i] = Math.sin(angle) * radius;
        }
    }

    double x(int index) { return x[index]; }
    double z(int index) { return z[index]; }
}
