/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Session-only observations; entries never contain inventory data or live chunk references. */
final class StorageSightings {
    private final int capacity;
    private final LinkedHashMap<BlockPos, Sighting> entries = new LinkedHashMap<>();
    private final Map<ChunkPos, Set<BlockPos>> chunks = new HashMap<>();

    record Sighting(BlockPos pos, BlockEntityType<?> type, long seenAtNanos) {}

    StorageSightings(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    void observe(BlockPos pos, BlockEntityType<?> type, long now) {
        BlockPos key = pos.immutable();
        remove(key);
        while (entries.size() >= capacity) remove(entries.firstEntry().getKey());
        entries.put(key, new Sighting(key, type, now));
        chunks.computeIfAbsent(chunkOf(key), _ -> new HashSet<>()).add(key);
    }

    Sighting get(BlockPos pos) { return entries.get(pos); }

    void remove(BlockPos pos) {
        Sighting previous = entries.remove(pos);
        if (previous == null) return;
        ChunkPos chunk = chunkOf(previous.pos());
        Set<BlockPos> positions = chunks.get(chunk);
        positions.remove(previous.pos());
        if (positions.isEmpty()) chunks.remove(chunk);
    }

    void onChunkLoaded(ChunkPos chunk) {
        Set<BlockPos> positions = chunks.remove(chunk);
        if (positions != null) for (BlockPos pos : positions) entries.remove(pos);
    }

    void expire(long now, long lifetime) {
        while (!entries.isEmpty() && now - entries.firstEntry().getValue().seenAtNanos() >= lifetime) {
            remove(entries.firstEntry().getKey());
        }
    }

    Collection<Sighting> newestFirst() {
        return entries.reversed().values();
    }

    private static ChunkPos chunkOf(BlockPos pos) {
        return new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
    }

    static boolean leavesView(ChunkPos pos, int centerX, int centerZ, int radius) {
        return Math.abs((long) pos.x() - centerX) > radius || Math.abs((long) pos.z() - centerZ) > radius;
    }

    void clear() {
        entries.clear();
        chunks.clear();
    }
}
