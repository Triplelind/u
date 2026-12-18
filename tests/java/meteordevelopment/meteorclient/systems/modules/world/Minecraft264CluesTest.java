/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;

import java.util.Map;

public final class Minecraft264CluesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Block[] crafted = { Blocks.SNOW_BRICKS, Blocks.SNOW_BRICK_SLAB, Blocks.SNOW_BRICK_STAIRS, Blocks.SNOW_BRICK_WALL,
            Blocks.PACKED_ICE_BRICKS, Blocks.PACKED_ICE_BRICK_SLAB, Blocks.PACKED_ICE_BRICK_STAIRS,
            Blocks.PACKED_ICE_BRICK_WALL, Blocks.CHISELED_PACKED_ICE,
            Blocks.CALCITE_PILLAR, Blocks.CALCITE_SLAB, Blocks.CALCITE_STAIRS, Blocks.CALCITE_WALL,
            Blocks.POLISHED_CALCITE, Blocks.POLISHED_CALCITE_SLAB, Blocks.POLISHED_CALCITE_STAIRS, Blocks.POLISHED_CALCITE_WALL,
            Blocks.POLISHED_CALCITE_BRICKS, Blocks.POLISHED_CALCITE_BRICK_SLAB, Blocks.POLISHED_CALCITE_BRICK_STAIRS,
            Blocks.POLISHED_CALCITE_BRICK_WALL };
        for (Block block : crafted) {
            check(ChunkInsights.isBuildingMaterial(block), "crafted building material: " + block);
            var section = section();
            section.setBlockState(2, 3, 4, block.defaultBlockState());
            check(section.maybeHas(ChunkInsights::interesting), "section palette includes " + block);
        }
        for (Block block : new Block[] { Blocks.CALCITE, Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.ICE_CRYSTAL, Blocks.ICICLE }) {
            check(!ChunkInsights.isBuildingMaterial(block), "natural cave block is not building evidence: " + block);
        }
        Block[] shelves = { Blocks.ACACIA_SHELF, Blocks.BAMBOO_SHELF, Blocks.BIRCH_SHELF, Blocks.CHERRY_SHELF,
            Blocks.CRIMSON_SHELF, Blocks.DARK_OAK_SHELF, Blocks.JUNGLE_SHELF, Blocks.MANGROVE_SHELF,
            Blocks.OAK_SHELF, Blocks.PALE_OAK_SHELF, Blocks.POPLAR_SHELF, Blocks.SPRUCE_SHELF, Blocks.WARPED_SHELF };
        for (Block shelf : shelves) {
            check(ChunkInsights.isStorage(shelf), "shelf counts as storage: " + shelf);
            var section = section();
            section.setBlockState(2, 3, 4, shelf.defaultBlockState());
            check(section.maybeHas(ChunkInsights::interesting), "shelf palette is scanned: " + shelf);
        }
        check(!ChunkInsights.isStorage(Blocks.SHELF_MUSHROOM) && !ChunkInsights.isStorage(Blocks.BOOKSHELF),
            "natural shelf mushrooms and ordinary bookshelves are not shelf storage");
        for (Block chest : Blocks.COPPER_CHEST.asList()) check(ChunkInsights.isStorage(chest), "all copper chest states: " + chest);
        var preview = ChunkInsights.storagePreview(new ChunkPos(0, 0), Map.of(
            new BlockPos(1, 3, 2), Blocks.POPLAR_SHELF.defaultBlockState(),
            new BlockPos(2, 3, 2), Blocks.OAK_SHELF.defaultBlockState()), 1);
        check(preview != null && preview.storage == 2 && preview.markers.size() == 1, "shelf preview counts all observed storage");
        var left = new BoundaryClues.Scan(new ChunkPos(0, 0));
        var right = new BoundaryClues.Scan(new ChunkPos(1, 0));
        for (int z = 0; z < 4; z++) {
            if (ChunkInsights.isBuildingMaterial(Blocks.SNOW_BRICKS)) left.observe(BoundaryClues.Type.BUILDING, new BlockPos(15, -40, z));
            if (ChunkInsights.isBuildingMaterial(Blocks.POLISHED_CALCITE_BRICKS)) right.observe(BoundaryClues.Type.BUILDING, new BlockPos(16, -40, z));
        }
        var index = new BoundaryClues.Index();
        index.update(left); index.update(right);
        check(index.size() == 1, "new materials can form a cross-chunk clue");
    }

    private static LevelChunkSection section() {
        return new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(),
            Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
