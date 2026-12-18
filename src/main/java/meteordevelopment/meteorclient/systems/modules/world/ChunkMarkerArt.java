/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

/** Cartographic frame geometry in chunk-local block coordinates. */
final class ChunkMarkerArt {
    private static final double SIZE = 16, CORNER = 3;

    @FunctionalInterface
    interface Line {
        /** Accents start at the corner and fade towards the interior of the edge. */
        void draw(double x1, double z1, double x2, double z2, boolean accent);
    }

    static void border(Line line) {
        // A faint continuous perimeter preserves the exact chunk boundary.
        line.draw(0, 0, SIZE, 0, false);
        line.draw(SIZE, 0, SIZE, SIZE, false);
        line.draw(SIZE, SIZE, 0, SIZE, false);
        line.draw(0, SIZE, 0, 0, false);
        // Repeated corner lengths create a balanced compass-like frame.
        for (int i = 0; i < 4; i++) {
            double x = (i & 1) == 0 ? 0 : SIZE;
            double z = (i & 2) == 0 ? 0 : SIZE;
            double dx = x == 0 ? CORNER : -CORNER;
            double dz = z == 0 ? CORNER : -CORNER;
            line.draw(x, z, x + dx, z, true);
            line.draw(x, z, x, z + dz, true);
        }
    }

    /** Four broken arcs; small segment counts keep a recognizable complete ring. */
    static boolean arcSegment(int index, int segments) {
        if (segments < 3 || index < 0 || index >= segments) throw new IllegalArgumentException("invalid circle segment");
        return segments < 8 || ((index * 8 / segments) & 1) == 0;
    }

    private ChunkMarkerArt() {}
}
