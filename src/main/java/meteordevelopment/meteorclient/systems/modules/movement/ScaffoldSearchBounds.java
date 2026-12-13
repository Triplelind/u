/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.movement;

/** Bounds the support search to the configured range, world height, and the player's reach. */
record ScaffoldSearchBounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
    static ScaffoldSearchBounds around(double x, double y, double z, double eyeY, double requestedRange, double reach, int bottomY, int topY) {
        // An adjacent support block and its face can extend beyond the eye's interaction radius.
        double limit = reach + 3.0;
        return new ScaffoldSearchBounds(
            lower(x, x, requestedRange, limit), upper(x, x, requestedRange, limit),
            Math.max(bottomY, lower(y, eyeY, requestedRange, limit)), Math.min(topY, upper(y, eyeY, requestedRange, limit)),
            lower(z, z, requestedRange, limit), upper(z, z, requestedRange, limit)
        );
    }

    private static int lower(double center, double eye, double range, double limit) {
        return (int) Math.floor(Math.max(center - range, eye - limit));
    }

    private static int upper(double center, double eye, double range, double limit) {
        return (int) Math.ceil(Math.min(center + range, eye + limit)) - 1;
    }
}
