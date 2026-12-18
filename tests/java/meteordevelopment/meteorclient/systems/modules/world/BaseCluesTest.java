/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public final class BaseCluesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (Block block : new Block[] { Blocks.REDSTONE_WIRE, Blocks.REPEATER, Blocks.COMPARATOR,
            Blocks.OBSERVER, Blocks.PISTON, Blocks.POWERED_RAIL, Blocks.LEVER }) {
            check(BaseClues.isCircuit(block), "circuit block: " + block);
            check(ChunkInsights.interesting(block.defaultBlockState()), "palette retains circuit block: " + block);
        }
        for (Block block : new Block[] { Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS,
            Blocks.NETHER_WART, Blocks.ATTACHED_MELON_STEM, Blocks.PUMPKIN_STEM }) {
            check(BaseClues.isCrop(block), "crop block: " + block);
            check(ChunkInsights.interesting(block.defaultBlockState()), "palette retains crop block: " + block);
        }
        for (Block block : new Block[] { Blocks.STONE, Blocks.REDSTONE_ORE, Blocks.SUGAR_CANE,
            Blocks.CACTUS, Blocks.MELON, Blocks.CHEST }) {
            check(!BaseClues.isCircuit(block) && !BaseClues.isCrop(block), "do not count natural blocks or existing storage as new clues: " + block);
        }

        BaseClues clues = new BaseClues();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(1, 2, 3);
        clues.observe(Blocks.REDSTONE_WIRE, pos);
        pos.set(2, 2, 3);
        clues.observe(Blocks.REPEATER, pos);
        for (int i = 0; i < 7; i++) clues.observe(Blocks.WHEAT, new BlockPos(i, 8, 4));
        check(clues.score() == 0 && clues.circuitMarker() == null && clues.farmMarker() == null, "small counts stay below thresholds");
        clues.observe(Blocks.OBSERVER, pos);
        clues.observe(Blocks.CARROTS, new BlockPos(7, 8, 4));
        check(clues.circuits() == 3 && clues.crops() == 8 && clues.score() == 6, "mixed clues reach both thresholds");
        check(clues.circuitMarker().equals(new BlockPos(1, 2, 3)), "first circuit position is immutable");
        check(clues.farmMarker().equals(new BlockPos(0, 8, 4)), "farm marker is first crop");
        for (int i = 0; i < 100; i++) {
            clues.observe(Blocks.REDSTONE_WIRE, pos);
            clues.observe(Blocks.WHEAT, pos);
        }
        check(clues.score() == 6 && clues.circuits() == 103 && clues.crops() == 108, "scores are bounded while counts remain complete");
        check(new BaseClues().score() == 0, "a fresh scan does not retain previous clues");
        check(ChunkInsights.matches(ChunkInsights.View.Activity, ChunkInsights.Kind.CIRCUIT)
            && ChunkInsights.matches(ChunkInsights.View.Activity, ChunkInsights.Kind.FARM), "activity view displays new clues");
        check(!ChunkInsights.matches(ChunkInsights.View.Storage, ChunkInsights.Kind.FARM)
            && !ChunkInsights.matches(ChunkInsights.View.Underground, ChunkInsights.Kind.CIRCUIT), "other views exclude new clues");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
