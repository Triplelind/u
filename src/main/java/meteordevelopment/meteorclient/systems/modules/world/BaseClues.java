/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Counts possible activity in one received chunk; villages and temples can also match. */
final class BaseClues {
    private static final int MIN_CIRCUITS = 3;
    private static final int MIN_CROPS = 8;

    private int circuits, crops;
    private BlockPos firstCircuit, firstCrop;

    static boolean isCircuit(Block b) {
        return b == Blocks.REDSTONE_WIRE || b == Blocks.REPEATER || b == Blocks.COMPARATOR
            || b == Blocks.OBSERVER || b == Blocks.PISTON || b == Blocks.STICKY_PISTON
            || b == Blocks.LEVER || b == Blocks.DAYLIGHT_DETECTOR || b == Blocks.TARGET
            || b == Blocks.TRIPWIRE_HOOK || b == Blocks.POWERED_RAIL
            || b == Blocks.DETECTOR_RAIL || b == Blocks.ACTIVATOR_RAIL;
    }

    static boolean isCrop(Block b) {
        return b == Blocks.WHEAT || b == Blocks.CARROTS || b == Blocks.POTATOES
            || b == Blocks.BEETROOTS || b == Blocks.NETHER_WART
            || b == Blocks.MELON_STEM || b == Blocks.ATTACHED_MELON_STEM
            || b == Blocks.PUMPKIN_STEM || b == Blocks.ATTACHED_PUMPKIN_STEM;
    }

    void observe(Block block, BlockPos pos) {
        if (isCircuit(block)) {
            circuits++;
            if (firstCircuit == null) firstCircuit = pos.immutable();
        }
        if (isCrop(block)) {
            crops++;
            if (firstCrop == null) firstCrop = pos.immutable();
        }
    }

    int circuits() { return circuits; }
    int crops() { return crops; }
    BlockPos circuitMarker() { return circuits >= MIN_CIRCUITS ? firstCircuit : null; }
    BlockPos farmMarker() { return crops >= MIN_CROPS ? firstCrop : null; }
    int score() { return (circuitMarker() == null ? 0 : 3) + (farmMarker() == null ? 0 : 3); }
}
