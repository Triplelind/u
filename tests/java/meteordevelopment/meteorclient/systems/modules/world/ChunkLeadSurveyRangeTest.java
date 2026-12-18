/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.Random;

public final class ChunkLeadSurveyRangeTest {
    public static void main(String[] args) {
        BlockPos origin = BlockPos.ZERO;
        check(true, new ChunkPos(0, 0), origin, 0);
        check(false, new ChunkPos(1, 0), origin, 15);
        check(true, new ChunkPos(1, 0), origin, 16);
        check(true, new ChunkPos(-1, 0), origin, 1);
        check(false, new ChunkPos(-1, -1), origin, 1);
        check(true, new ChunkPos(-1, -1), origin, 2);
        check(false, new ChunkPos(Integer.MAX_VALUE, Integer.MAX_VALUE),
            new BlockPos(Integer.MIN_VALUE, 0, Integer.MIN_VALUE), 128);
        compareAgainstBlockEnumeration();
    }

    private static void compareAgainstBlockEnumeration() {
        Random random = new Random(77519);
        for (int i = 0; i < 2000; i++) {
            int centerX = random.nextInt(401) - 200;
            int centerZ = random.nextInt(401) - 200;
            int chunkX = random.nextInt(51) - 25;
            int chunkZ = random.nextInt(51) - 25;
            int radius = random.nextInt(65);
            boolean expected = false;
            for (int x = chunkX * 16; x < chunkX * 16 + 16 && !expected; x++) {
                for (int z = chunkZ * 16; z < chunkZ * 16 + 16; z++) {
                    long dx = x - centerX, dz = z - centerZ;
                    if (dx * dx + dz * dz <= (long) radius * radius) {
                        expected = true;
                        break;
                    }
                }
            }
            check(expected, new ChunkPos(chunkX, chunkZ), new BlockPos(centerX, 64, centerZ), radius);
        }
    }

    private static void check(boolean expected, ChunkPos chunk, BlockPos center, int radius) {
        boolean actual = ChunkInsights.surveyChunkInRange(chunk, center, radius);
        if (actual != expected) throw new AssertionError("range mismatch for " + chunk + " at " + center + " radius " + radius);
    }
}
