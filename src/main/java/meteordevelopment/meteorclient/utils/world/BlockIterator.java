/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.world;

import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.utils.PreInit;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.function.BiConsumer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class BlockIterator {
    private static final BlockScanBatch batch = new BlockScanBatch();
    private static final List<Runnable> afterCallbacks = new ReferenceArrayList<>();

    private BlockIterator() {
    }

    @PreInit
    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(BlockIterator.class);
    }

    @EventHandler(priority = EventPriority.LOWEST - 1)
    private static void onTick(TickEvent.Pre event) {
        if (!Utils.canUpdate()) return;

        try {
            if (!batch.isEmpty()) {
                var profiler = Profiler.get();
                profiler.push("project_u_block_scan");
                try {
                    scan(mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ());
                } finally {
                    profiler.pop();
                }
            }
        } finally {
            batch.clear();
        }

        for (Runnable callback : afterCallbacks) callback.run();
        afterCallbacks.clear();
    }

    private static void scan(int px, int py, int pz) {
        int x1 = px - batch.horizontalRadius();
        int x2 = px + batch.horizontalRadius();
        int z1 = pz - batch.horizontalRadius();
        int z2 = pz + batch.horizontalRadius();
        int y1 = Math.max(mc.level.getMinY(), py - batch.verticalRadius());
        int y2 = Math.min(mc.level.getMaxY(), py + batch.verticalRadius());

        int cx1 = SectionPos.blockToSectionCoord(x1);
        int cx2 = SectionPos.blockToSectionCoord(x2);
        int cz1 = SectionPos.blockToSectionCoord(z1);
        int cz2 = SectionPos.blockToSectionCoord(z2);
        int sy1 = mc.level.getSectionIndex(y1);
        int sy2 = mc.level.getSectionIndex(y2);

        for (int cx = cx1; cx <= cx2; cx++) {
            for (int cz = cz1; cz <= cz2; cz++) {
                LevelChunk chunk = mc.level.getChunk(cx, cz);
                if (chunk.isEmpty()) continue;

                int ox = SectionPos.sectionToBlockCoord(cx);
                int oz = SectionPos.sectionToBlockCoord(cz);

                for (int sy = sy1; sy <= sy2; sy++) {
                    int oy = SectionPos.sectionToBlockCoord(mc.level.getSectionYFromSectionIndex(sy));
                    batch.scanSection(chunk.getSection(sy), ox, oy, oz, px, py, pz, y1, y2);
                    if (batch.isEmpty()) return;
                }
            }
        }
    }

    public static void register(int horizontalRadius, int verticalRadius, BiConsumer<BlockPos, BlockState> function) {
        batch.register(horizontalRadius, verticalRadius, function);
    }

    public static void iCareAboutAirBlocks() {
        batch.includeAirSections();
    }

    public static void disableCurrent() {
        batch.disableCurrent();
    }

    public static void after(Runnable callback) {
        afterCallbacks.add(callback);
    }
}
