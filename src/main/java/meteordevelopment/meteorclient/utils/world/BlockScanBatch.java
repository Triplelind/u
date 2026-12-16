/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.world;

import meteordevelopment.meteorclient.utils.misc.Pool;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Shares block-state reads across callbacks on the client thread. */
final class BlockScanBatch {
    private final Pool<Callback> pool = new Pool<>(Callback::new);
    private final List<Callback> callbacks = new ArrayList<>();
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
    private int hRadius, vRadius;
    private boolean includeAir, disableCurrent;

    void register(int horizontalRadius, int verticalRadius, BiConsumer<BlockPos, BlockState> function) {
        hRadius = Math.max(hRadius, horizontalRadius);
        vRadius = Math.max(vRadius, verticalRadius);

        Callback callback = pool.get();
        callback.hRadius = horizontalRadius;
        callback.vRadius = verticalRadius;
        callback.function = function;
        callbacks.add(callback);
    }

    int horizontalRadius() { return hRadius; }
    int verticalRadius() { return vRadius; }
    boolean isEmpty() { return callbacks.isEmpty(); }
    void includeAirSections() { includeAir = true; }
    void disableCurrent() { disableCurrent = true; }

    void scanSection(LevelChunkSection section, int ox, int oy, int oz, int px, int py, int pz, int minY, int maxY) {
        if (callbacks.isEmpty() || (!includeAir && section.hasOnlyAir())) return;

        int startY = Math.max(minY, oy), endY = Math.min(maxY, oy + 15);
        int startZ = Math.max(pz - hRadius, oz), endZ = Math.min(pz + hRadius, oz + 15);

        for (int y = startY; y <= endY; y++) {
            int dy = Math.abs(y - py);
            for (int z = startZ; z <= endZ; z++) {
                int dz = Math.abs(z - pz);

                // All callbacks share the same center, so eligible X intervals are nested.
                int rowRadius = -1;
                for (int i = 0; i < callbacks.size(); i++) {
                    Callback callback = callbacks.get(i);
                    if (dy <= callback.vRadius && dz <= callback.hRadius) rowRadius = Math.max(rowRadius, callback.hRadius);
                }
                if (rowRadius < 0) continue;

                int startX = Math.max(px - rowRadius, ox), endX = Math.min(px + rowRadius, ox + 15);
                for (int x = startX; x <= endX; x++) {
                    BlockState state = section.getBlockState(x - ox, y - oy, z - oz);
                    position.set(x, y, z);
                    int horizontal = Math.max(Math.abs(x - px), dz);

                    for (int i = 0; i < callbacks.size();) {
                        Callback callback = callbacks.get(i);
                        if (horizontal <= callback.hRadius && dy <= callback.vRadius) {
                            disableCurrent = false;
                            callback.function.accept(position, state);
                            if (disableCurrent) {
                                release(callbacks.remove(i));
                                if (callbacks.isEmpty()) return;
                                continue;
                            }
                        }
                        i++;
                    }
                }
            }
        }
    }

    void clear() {
        for (int i = 0; i < callbacks.size(); i++) release(callbacks.get(i));
        callbacks.clear();
        hRadius = vRadius = 0;
        includeAir = disableCurrent = false;
    }

    private void release(Callback callback) {
        callback.function = null;
        pool.free(callback);
    }

    private static final class Callback {
        private int hRadius, vRadius;
        private BiConsumer<BlockPos, BlockState> function;
    }
}
