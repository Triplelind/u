/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.settings.StorageBlockListSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/** Index of storage positions in the block states of loaded client chunks. */
final class StorageBlockStates {
    private static final int CHUNK_SCAN_SLICE = 1024;
    private static final int INITIAL_SCAN_PREFIX = 64;

    private static Map<Block, BlockEntityType<?>> buildTypes() {
        Map<Block, BlockEntityType<?>> types = new IdentityHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            if (!state.hasBlockEntity()) continue;

            if (BlockEntityTypes.SHELF.isValid(state)) {
                types.put(block, BlockEntityTypes.SHELF);
                continue;
            }

            for (BlockEntityType<?> type : StorageBlockListSetting.STORAGE_BLOCKS) {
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

    // Completed entries must not keep unloaded chunks alive. Only pending scans own a chunk reference.
    private final Map<LevelChunk, Set<BlockPos>> positions = new WeakHashMap<>();
    private final LinkedHashMap<ChunkPos, Pending> pending = new LinkedHashMap<>();
    private final Predicate<BlockState> isStorage;
    private record Pending(LevelChunk chunk, Scan scan) {}

    StorageBlockStates() {
        this(state -> type(state) != null);
    }

    StorageBlockStates(Predicate<BlockState> isStorage) {
        this.isStorage = isStorage;
    }

    static BlockEntityType<?> type(BlockState state) {
        return BlockTypes.TYPES.get(state.getBlock());
    }

    Set<BlockPos> positions(LevelChunk chunk) {
        Set<BlockPos> known = positions.get(chunk);
        if (known != null) return known;
        Pending job = pending.get(chunk.getPos());
        return job != null && job.chunk == chunk ? job.scan.positions : Set.of();
    }

    boolean isPending(LevelChunk chunk) {
        Pending job = pending.get(chunk.getPos());
        return job != null && job.chunk == chunk;
    }

    void queue(LevelChunk chunk) {
        if (positions.containsKey(chunk)) return;
        Pending current = pending.get(chunk.getPos());
        if (current == null || current.chunk != chunk) restart(chunk);
    }

    void restart(LevelChunk chunk) {
        Set<BlockPos> known = positions.remove(chunk);
        Pending current = pending.get(chunk.getPos());
        if (known == null && current != null && current.chunk == chunk) known = current.scan.positions;
        int firstY = chunk.getSectionYFromSectionIndex(0);
        // The first 64 blocks of the first section are already reached almost immediately.
        BlockPos[] recheck = known == null ? new BlockPos[0] : known.stream()
            .filter(pos -> (pos.getY() >> 4) != firstY || sectionOffset(pos) >= INITIAL_SCAN_PREFIX)
            .toArray(BlockPos[]::new);
        pending.putLast(chunk.getPos(), new Pending(chunk, new Scan(chunk.getPos(), firstY, isStorage, recheck)));
    }

    private static int sectionOffset(BlockPos pos) {
        return (pos.getX() & 15) | ((pos.getZ() & 15) << 4) | ((pos.getY() & 15) << 8);
    }

    void tick(int budget, Function<ChunkPos, LevelChunk> loaded) {
        while (budget > 0 && !pending.isEmpty()) {
            var entry = pending.pollFirstEntry();
            Pending job = entry.getValue();
            if (loaded.apply(entry.getKey()) != job.chunk) {
                budget--;
                continue;
            }

            // Share the tick across chunks when there is a backlog; let a lone scan use the full budget.
            int slice = pending.isEmpty() ? budget : Math.min(budget, CHUNK_SCAN_SLICE);
            var sections = job.chunk.getSections();
            budget -= job.scan.advance(sections, slice);
            if (job.scan.done(sections.length)) positions.put(job.chunk, job.scan.positions);
            else pending.putLast(entry.getKey(), job);
        }
    }

    void clear() {
        positions.clear();
        pending.clear();
    }

    void update(LevelChunk chunk, BlockPos pos, BlockState state) {
        Set<BlockPos> known = positions.get(chunk);
        if (known == null) {
            Pending job = pending.get(chunk.getPos());
            if (job == null || job.chunk != chunk) return;
            known = job.scan.positions;
        }
        if (isStorage.test(state)) known.add(pos.immutable());
        else known.remove(pos);
    }

    static final class Scan {
        final Set<BlockPos> positions = new HashSet<>();
        private final int baseX, baseZ, firstSectionY;
        private final Predicate<BlockState> isStorage;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private final BlockPos[] recheck;
        private int section, offset, recheckOffset;
        private boolean inspectSection, scanTurn;

        Scan(ChunkPos pos, int firstSectionY, Predicate<BlockState> isStorage) {
            this(pos, firstSectionY, isStorage, new BlockPos[0]);
        }

        Scan(ChunkPos pos, int firstSectionY, Predicate<BlockState> isStorage, BlockPos[] recheck) {
            baseX = pos.getMinBlockX();
            baseZ = pos.getMinBlockZ();
            this.firstSectionY = firstSectionY;
            this.isStorage = isStorage;
            this.recheck = recheck;
        }

        boolean done(int sectionCount) { return section >= sectionCount && recheckOffset >= recheck.length; }

        // A palette check and each individual block read each consume one unit.
        int advance(LevelChunkSection[] sections, int budget) {
            int used = 0;
            while (used < budget && !done(sections.length)) {
                used++;
                // Alternate rechecks and the normal scan so a dense prior index cannot starve newly added storage.
                if (recheckOffset < recheck.length && (!scanTurn || section >= sections.length)) {
                    BlockPos previous = recheck[recheckOffset++];
                    int index = (previous.getY() >> 4) - firstSectionY;
                    if (index >= 0 && index < sections.length
                        && isStorage.test(sections[index].getBlockState(previous.getX() & 15, previous.getY() & 15, previous.getZ() & 15))) {
                        positions.add(previous);
                    } else positions.remove(previous);
                    scanTurn = true;
                    continue;
                }

                scanTurn = false;
                LevelChunkSection part = sections[section];
                if (!inspectSection) {
                    if (part.hasOnlyAir() || !part.maybeHas(isStorage)) section++;
                    else inspectSection = true;
                    continue;
                }

                int x = offset & 15, z = (offset >> 4) & 15, y = offset >> 8;
                BlockState state = part.getBlockState(x, y, z);
                if (isStorage.test(state)) {
                    cursor.set(baseX + x, SectionPos.sectionToBlockCoord(firstSectionY + section) + y, baseZ + z);
                    positions.add(cursor.immutable());
                }
                if (++offset == 4096) {
                    offset = 0;
                    section++;
                    inspectSection = false;
                }
            }
            return used;
        }
    }
}
