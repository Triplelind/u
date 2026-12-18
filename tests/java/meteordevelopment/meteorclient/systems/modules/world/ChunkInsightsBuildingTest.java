/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public final class ChunkInsightsBuildingTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (Block block : new Block[] { Blocks.OAK_PLANKS, Blocks.BAMBOO_PLANKS, Blocks.GLASS,
            block("red_stained_glass_pane"), block("blue_concrete"), Blocks.STONE_BRICKS,
            Blocks.DEEPSLATE_TILE_STAIRS, Blocks.QUARTZ_BLOCK }) {
            check(ChunkInsights.isBuildingMaterial(block), "building material: " + block);
            check(ChunkInsights.interesting(block.defaultBlockState()), "palette includes material: " + block);
        }
        for (Block block : new Block[] { Blocks.STONE, Blocks.DEEPSLATE, Blocks.OAK_LOG, Blocks.SAND }) {
            check(!ChunkInsights.isBuildingMaterial(block), "natural terrain is not material evidence: " + block);
        }
        for (Block block : new Block[] { block("red_bed"), Blocks.BEACON, Blocks.LODESTONE,
            Blocks.RESPAWN_ANCHOR, Blocks.JUKEBOX, Blocks.GRINDSTONE, Blocks.STONECUTTER, Blocks.LOOM }) {
            check(ChunkInsights.isCrafted(block), "base fixture: " + block);
            check(ChunkInsights.interesting(block.defaultBlockState()), "palette includes fixture: " + block);
        }
        check(ChunkInsights.materialScore(7) == 0, "small scattered material count is ignored");
        check(ChunkInsights.materialScore(8) == 3, "building materials reach default activity threshold");
        check(ChunkInsights.materialScore(1000) == 3, "material score is bounded");
        check(ChunkInsights.matches(ChunkInsights.View.Activity, ChunkInsights.Kind.BUILDING_MATERIAL), "activity shows buildings");
        check(!ChunkInsights.matches(ChunkInsights.View.Storage, ChunkInsights.Kind.BUILDING_MATERIAL), "storage view excludes buildings");
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
