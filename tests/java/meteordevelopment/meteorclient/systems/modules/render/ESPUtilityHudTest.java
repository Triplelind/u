/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import org.joml.Vector2d;

import java.util.Random;

public final class ESPUtilityHudTest {
    public static void main(String[] args) {
        rangeAndHeight();
        cardinalHeadings();
        rotationPreservesRadius();
        healthAndHeightText();
    }

    private static void rangeAndHeight() {
        check(ESP.withinDistance(1_000_000, 0), "Zero disables the label range limit");
        check(ESP.withinDistance(256, 16), "Right on the render boundary is inside");
        check(!ESP.withinDistance(256.01, 16), "Anything past the render boundary is out");
        check(!ESP.withinDistance(-1, 0), "Negative distances must not reach the layout");
        check(!ESP.withinDistance(Double.NaN, 0), "NaN must not reach the layout even in unlimited mode");
        check(ESP.radarIncludes(256, -8, 16, 8), "The lower edge of the radar height band is included");
        check(!ESP.radarIncludes(256, 8.01, 16, 8), "Height is a separate filter from horizontal range");
        check(ESP.radarIncludes(1, 400, 16, 0), "Zero height setting includes every finite elevation");
        check(!ESP.radarIncludes(1, Double.POSITIVE_INFINITY, 16, 0), "Invalid altitude is rejected");
    }

    private static void cardinalHeadings() {
        Vector2d point = new Vector2d();
        ESP.rotateRadar(0, 10, 0, 1, point);
        check(point.x == 0 && point.y == -10, "South is forward at yaw zero");
        ESP.rotateRadar(-10, 0, 1, 0, point);
        check(point.x == 0 && point.y == -10, "West is forward at yaw 90");
        ESP.rotateRadar(-10, 0, 0, 1, point);
        check(point.x == 10 && point.y == 0, "West is right when looking south");
        ESP.rotateRadar(0, -10, 0, -1, point);
        check(point.x == 0 && point.y == -10, "North is forward at yaw 180");
    }

    private static void rotationPreservesRadius() {
        Random random = new Random(2026);
        Vector2d point = new Vector2d();
        for (int i = 0; i < 500; i++) {
            double x = random.nextDouble(-256, 256);
            double z = random.nextDouble(-256, 256);
            double angle = random.nextDouble(-Math.PI, Math.PI);
            ESP.rotateRadar(x, z, Math.sin(angle), Math.cos(angle), point);
            check(Math.abs(point.lengthSquared() - x * x - z * z) < 1e-8,
                "Rotating the radar must not change the apparent distance");
        }
    }

    private static void healthAndHeightText() {
        check(ESP.healthFraction(6, 24) == 0.25, "Health uses the observed maximum");
        check(ESP.healthFraction(100, 20) == 1, "No overflow beyond the panel");
        check(ESP.healthFraction(-10, 20) == 0, "Negative health cannot reverse the bar");
        check(ESP.healthFraction(10, 0) == 0 && ESP.healthFraction(Float.NaN, 20) == 0,
            "Missing or invalid observations leave the bar empty");
        check(ESP.heightText(-1).equals("1 block below"), "A lower target is labeled below");
        check(ESP.heightText(0.2).equals("Same height"), "Sub-block motion does not change the height line");
        check(ESP.heightText(2).equals("2 blocks above"), "An elevated target is labeled above");
        check(ESP.heightText(Double.NaN).equals("Height unknown"), "Invalid height is labeled unknown");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
