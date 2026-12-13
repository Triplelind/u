/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.settings.StorageBlockListSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Index of storage positions in the block states of loaded client chunks. */
final class StorageBlockStates {
    private static final Map<Block, BlockEntityType<?>> TYPES = new IdentityHashMap<>();

    static {
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            if (!state.hasBlockEntity()) continue;

            if (BlockEntityTypes.SHELF.isValid(state)) {
                TYPES.put(block, BlockEntityTypes.SHELF);
                continue;
            }

            for (BlockEntityType<?> type : StorageBlockListSetting.STORAGE_BLOCKS) {
                if (type.isValid(state)) {
                    TYPES.put(block, type);
                    break;
                }
            }
        }
    }

    // Chunk objects are replaced or discarded on unload; the index does not keep them alive.
    private final Map<LevelChunk, Set<BlockPos>> positions = new WeakHashMap<>();

    static BlockEntityType<?> type(BlockState state) {
        return TYPES.get(state.getBlock());
    }

    Set<BlockPos> positions(LevelChunk chunk) {
        return positions.computeIfAbsent(chunk, StorageBlockStates::scan);
    }

    void invalidate(LevelChunk chunk) {
        positions.remove(chunk);
    }

    void clear() {
        positions.clear();
    }

    void update(LevelChunk chunk, BlockPos pos, BlockState state) {
        Set<BlockPos> known = positions.get(chunk);
        if (known == null) return;

        if (type(state) != null) known.add(pos.immutable());
        else known.remove(pos);
    }

    private static Set<BlockPos> scan(LevelChunk chunk) {
        Set<BlockPos> result = new HashSet<>();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        LevelChunkSection[] sections = chunk.getSections();

        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(state -> type(state) != null)) continue;

            int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (type(section.getBlockState(x, y, z)) != null) result.add(new BlockPos(baseX + x, baseY + y, baseZ + z));
                    }
                }
            }
        }

        return result;
    }
}
