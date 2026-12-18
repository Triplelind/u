/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.world;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.state.BlockState;

import java.util.IdentityHashMap;
import java.util.Map;

/** Shared recognition of storage from client block states. */
public final class StorageBlocks {
    private static final BlockEntityType<?>[] STORAGE_BLOCKS = new BlockEntityType[]{
        BlockEntityTypes.BARREL,
        BlockEntityTypes.BLAST_FURNACE,
        BlockEntityTypes.BREWING_STAND,
        BlockEntityTypes.CAMPFIRE,
        BlockEntityTypes.CHEST,
        BlockEntityTypes.CHISELED_BOOKSHELF,
        BlockEntityTypes.CRAFTER,
        BlockEntityTypes.DISPENSER,
        BlockEntityTypes.DECORATED_POT,
        BlockEntityTypes.DROPPER,
        BlockEntityTypes.ENDER_CHEST,
        BlockEntityTypes.FURNACE,
        BlockEntityTypes.HOPPER,
        BlockEntityTypes.SHULKER_BOX,
        BlockEntityTypes.SMOKER,
        BlockEntityTypes.TRAPPED_CHEST,
    };

    private StorageBlocks() {}

    public static BlockEntityType<?>[] configurableTypes() {
        return STORAGE_BLOCKS.clone();
    }

    private static Map<Block, BlockEntityType<?>> buildTypes() {
        Map<Block, BlockEntityType<?>> types = new IdentityHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            if (!state.hasBlockEntity()) continue;

            if (BlockEntityTypes.SHELF.isValid(state)) {
                types.put(block, BlockEntityTypes.SHELF);
                continue;
            }

            for (BlockEntityType<?> type : STORAGE_BLOCKS) {
                if (type.isValid(state)) {
                    types.put(block, type);
                    break;
                }
            }
        }
        return types;
    }

    private static final class BlockTypes {
        static final Map<Block, BlockEntityType<?>> TYPES = buildTypes();
    }

    public static BlockEntityType<?> type(BlockState state) {
        return BlockTypes.TYPES.get(state.getBlock());
    }

    /** Chunk scoring uses a narrower evidence set than the render module. */
    public static boolean isChunkEvidence(BlockState state) {
        BlockEntityType<?> type = type(state);
        return type == BlockEntityTypes.CHEST || type == BlockEntityTypes.TRAPPED_CHEST
            || type == BlockEntityTypes.ENDER_CHEST || type == BlockEntityTypes.SHULKER_BOX
            || type == BlockEntityTypes.BARREL || type == BlockEntityTypes.HOPPER
            || type == BlockEntityTypes.DROPPER || type == BlockEntityTypes.DISPENSER
            || type == BlockEntityTypes.CRAFTER || type == BlockEntityTypes.SHELF;
    }
}
