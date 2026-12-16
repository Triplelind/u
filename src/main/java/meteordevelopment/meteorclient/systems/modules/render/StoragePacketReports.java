/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;

import java.util.Collection;
import java.util.LinkedHashMap;

/** Bounded, short-lived reports; these are server claims, not confirmed inventories. */
final class StoragePacketReports {
    static final int CAPACITY = 256;
    private final LinkedHashMap<BlockPos, Report> reports = new LinkedHashMap<>();

    record Report(BlockPos pos, BlockEntityType<?> type, String label, long time) {}

    static BlockEntityType<?> actionType(Block block, int action, int data) {
        if (action != 1 || data < 0) return null;
        if (block == Blocks.CHEST) return BlockEntityTypes.CHEST;
        if (block == Blocks.TRAPPED_CHEST) return BlockEntityTypes.TRAPPED_CHEST;
        if (block == Blocks.ENDER_CHEST) return BlockEntityTypes.ENDER_CHEST;
        if (block instanceof ShulkerBoxBlock) return BlockEntityTypes.SHULKER_BOX;
        return null;
    }

    static String activityLabel(String typeName, int openCount) {
        return typeName + (openCount > 0 ? ": reported open (count " + openCount + ")" : ": reported closed");
    }

    void add(BlockPos pos, BlockEntityType<?> type, String label, long time) {
        BlockPos key = pos.immutable();
        reports.remove(key);
        if (reports.size() >= CAPACITY) reports.remove(reports.keySet().iterator().next());
        reports.put(key, new Report(key, type, label, time));
    }

    void expire(long now, long lifetime) {
        var it = reports.values().iterator();
        while (it.hasNext()) {
            if (now - it.next().time() >= lifetime) it.remove();
            else break;
        }
    }

    void clear() { reports.clear(); }
    Collection<Report> reports() { return reports.values(); }
    Collection<Report> newestFirst() { return reports.reversed().values(); }
}
