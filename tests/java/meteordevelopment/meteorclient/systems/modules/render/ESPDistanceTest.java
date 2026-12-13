/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

public final class ESPDistanceTest {
    public static void main(String[] args) {
        check(ESPDistance.fadeAlpha(0, 0) == 1, "Zero fade distance disables fading");
        check(ESPDistance.fadeAlpha(0, 4) == 0, "An entity at the camera is fully faded");
        check(ESPDistance.fadeAlpha(0.09, 4) == 0, "The near-camera cutoff is transparent");
        check(ESPDistance.fadeAlpha(4, 4) == 0.5, "Half the fade distance has half opacity");
        check(ESPDistance.fadeAlpha(16, 4) == 1, "Opacity reaches full at the configured distance");
        check(ESPDistance.fadeAlpha(25, 4) == 1, "Entities beyond the fade distance stay opaque");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
