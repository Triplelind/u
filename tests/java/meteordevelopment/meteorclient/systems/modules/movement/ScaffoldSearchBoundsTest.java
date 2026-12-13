/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.movement;

public final class ScaffoldSearchBoundsTest {
    public static void main(String[] args) {
        ScaffoldSearchBounds negative = ScaffoldSearchBounds.around(-1.2, -62.2, -10.8, -60.6, 4, 4.5, -64, 319);
        check(negative.minX() == -6 && negative.maxX() == 2, "negative X uses floor and exclusive upper bound");
        check(negative.minZ() == -15 && negative.maxZ() == -7, "negative Z uses floor and exclusive upper bound");
        check(negative.minY() == -64, "search stays above the world bottom");

        ScaffoldSearchBounds high = ScaffoldSearchBounds.around(2.5, 319, 2.5, 320.6, 8, 4.5, -64, 319);
        check(high.maxY() == 319, "world maximum Y remains searchable");

        ScaffoldSearchBounds huge = ScaffoldSearchBounds.around(0.5, 64, -0.5, 65.6, 1_000_000, 4.5, -64, 319);
        check(huge.maxX() - huge.minX() <= 16 && huge.maxZ() - huge.minZ() <= 16, "huge settings remain bounded by reach");

        for (double x : new double[] {-12.8, -0.1, 0.2, 9.9}) {
            checkReachableCandidates(x, -61.3, -x - 0.3, 1.62, 12, 4.5, -64, 319);
            checkReachableCandidates(x, 318.2, -x - 0.3, 1.62, 12, 4.5, -64, 319);
        }
        System.out.println("ScaffoldSearchBoundsTest passed");
    }

    private static void checkReachableCandidates(double px, double py, double pz, double eyeHeight, double range, double reach, int minY, int maxY) {
        double eyeY = py + eyeHeight;
        ScaffoldSearchBounds bounds = ScaffoldSearchBounds.around(px, py, pz, eyeY, range, reach, minY, maxY);
        for (int x = (int) Math.floor(px - range); x < px + range; x++) {
            for (int y = Math.max(minY, (int) Math.floor(py - range)); y <= maxY && y < py + range; y++) {
                for (int z = (int) Math.floor(pz - range); z < pz + range; z++) {
                    // A support can be one block away from the candidate in any direction.
                    int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                    for (int[] side : sides) {
                        double dx = axisDistance(px, x + side[0]);
                        double dy = axisDistance(eyeY, y + side[1]);
                        double dz = axisDistance(pz, z + side[2]);
                        if (dx * dx + dy * dy + dz * dz <= (reach + 1) * (reach + 1)) {
                            check(x >= bounds.minX() && x <= bounds.maxX() && y >= bounds.minY() && y <= bounds.maxY()
                                && z >= bounds.minZ() && z <= bounds.maxZ(), "reachable candidate excluded at " + x + "," + y + "," + z);
                        }
                    }
                }
            }
        }
    }

    private static double axisDistance(double point, int min) {
        return Math.max(0, Math.max(min - point, point - (min + 1)));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
