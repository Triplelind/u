/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

/** A narrow, level deepslate passage is a clue, not proof of player activity. */
final class DeepTunnelDetector {
    static final int NEIGHBOR_REACH = 3;
    private static final int MIN_LENGTH = NEIGHBOR_REACH + 1;

    /** All predicates return false for unavailable terrain. */
    interface Blocks {
        boolean air(int x, int y, int z);
        boolean solidWall(int x, int y, int z);
        boolean deepFloor(int x, int y, int z);
    }

    private DeepTunnelDetector() {}

    static boolean startsAt(Blocks blocks, int x, int y, int z, int minX, int maxX, int minZ, int maxZ) {
        if (y >= 0 || !inside(x, z, minX, maxX, minZ, maxZ) || !blocks.deepFloor(x, y - 1, z)) return false;
        return startsAlong(blocks, x, y, z, 1, 0, minX, maxX, minZ, maxZ)
            || startsAlong(blocks, x, y, z, 0, 1, minX, maxX, minZ, maxZ);
    }

    private static boolean startsAlong(Blocks blocks, int x, int y, int z, int dx, int dz, int minX, int maxX, int minZ, int maxZ) {
        if (!section(blocks, x, y, z, dx, dz)) return false;
        int previousX = x - dx, previousZ = z - dz;
        if (inside(previousX, previousZ, minX, maxX, minZ, maxZ) && section(blocks, previousX, y, previousZ, dx, dz)) return false;
        for (int i = 1; i < MIN_LENGTH; i++) {
            int nextX = x + dx * i, nextZ = z + dz * i;
            if (!section(blocks, nextX, y, nextZ, dx, dz)) return false;
        }
        return true;
    }

    private static boolean section(Blocks blocks, int x, int y, int z, int dx, int dz) {
        return blocks.deepFloor(x, y - 1, z) && blocks.air(x, y, z) && blocks.air(x, y + 1, z)
            && blocks.solidWall(x, y + 2, z)
            && blocks.solidWall(x - dz, y, z - dx) && blocks.solidWall(x + dz, y, z + dx)
            && blocks.solidWall(x - dz, y + 1, z - dx) && blocks.solidWall(x + dz, y + 1, z + dx);
    }

    private static boolean inside(int x, int z, int minX, int maxX, int minZ, int maxZ) {
        // The anchor belongs to this chunk; probes may cross into available neighbors.
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }
}
