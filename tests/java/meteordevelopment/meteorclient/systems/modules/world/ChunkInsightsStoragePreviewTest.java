/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

public final class ChunkInsightsStoragePreviewTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ChunkPos chunk = new ChunkPos(-1, 2);
        BlockPos first = new BlockPos(-15, 10, 33), second = new BlockPos(-14, 11, 33);
        Map<BlockPos, BlockState> states = new HashMap<>();
        states.put(first, Blocks.CHEST.defaultBlockState());
        states.put(second, Blocks.BARREL.defaultBlockState());
        states.put(new BlockPos(-13, 11, 33), Blocks.FURNACE.defaultBlockState());
        var preview = ChunkInsights.storagePreview(chunk, states, 1);
        check(preview != null && preview.partial && preview.storage == 2 && preview.score == 10, "early preview counts only storage and preserves its score");
        check(preview.evidence.get(ChunkInsights.Kind.STORAGE) == 2 && preview.markers.size() == 1, "marker limit does not truncate evidence");
        Map<ChunkPos, ChunkInsights.Result> results = new HashMap<>();
        results.put(chunk, preview);
        ChunkInsights.prepareScheduledResult(results, chunk, false);
        check(results.get(chunk) == preview, "scheduling a fresh chunk keeps its early storage preview");
        ChunkInsights.prepareScheduledResult(results, chunk, true);
        check(!results.containsKey(chunk), "a replacement chunk discards the old preview");
        states.put(first, Blocks.STONE.defaultBlockState());
        preview = ChunkInsights.storagePreview(chunk, states, 5);
        check(preview != null && preview.storage == 1, "removed storage is dropped on refresh");
        states.put(second, Blocks.STONE.defaultBlockState());
        check(ChunkInsights.storagePreview(chunk, states, 5) == null, "empty refreshed preview is removed");
        states.put(first, Blocks.HOPPER.defaultBlockState());
        preview = ChunkInsights.storagePreview(chunk, states, 5);
        check(preview != null && preview.storage == 1, "newly received storage can appear before the full scan");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
