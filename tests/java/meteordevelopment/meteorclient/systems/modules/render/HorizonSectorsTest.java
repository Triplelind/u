/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.UUID;

public final class HorizonSectorsTest {
    public static void main(String[] args) {
        var sectors = new HorizonSectors<String>();
        offer(sectors, "far west", 3, 4000, 16, 50, -1, 0.05);
        offer(sectors, "near west", 2, 200, 16, 52, -1, -0.05);
        offer(sectors, "first west", 1, 200, 16, 52, -1, -0.05);
        offer(sectors, "near east", 4, 100, 984, 550, 1, 0);
        offer(sectors, "around east corner", 5, 800, 976, 558, 1, 1);
        offer(sectors, "north", 6, 300, 450, 16, 0, -1);
        offer(sectors, "invalid", 0, Double.NaN, 100, 100, 0, 1);

        var visible = sectors.visible(2, 20);
        check(visible.size() == 2, "Visible arrows are capped");
        check(visible.get(0).marker().value().equals("near east") && visible.get(0).count() == 2,
            "Adjacent sectors merge across the corner even when the cap has been reached");
        check(visible.get(1).marker().value().equals("first west") && visible.get(1).count() == 3,
            "Bearings at either side of the west axis group together; equal distance breaks ties by ID");
        check(sectors.visible(12, 5).size() == 4, "More room preserves separate bearings");

        sectors.clear();
        var name = UUID.fromString("00000000-0000-0000-0000-000000000002");
        for (int i = 1; i <= 10_000; i++) sectors.offer("dense", name, i, 0, 16, 52, -1, 0);
        var dense = sectors.visible(6, 20);
        check(dense.size() == 1 && dense.getFirst().count() == 10_000 && dense.getFirst().marker().distance() == 1,
            "Dense directions keep only one representative and a count");
        sectors.clear();
        check(sectors.visible(6, 20).isEmpty(), "Clearing the frame drops previous bearings");
    }

    private static void offer(HorizonSectors<String> sectors, String name, long id, double distance, double x, double y, double vx, double vy) {
        sectors.offer(name, new UUID(0, id), distance, 0, x, y, vx, vy);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
