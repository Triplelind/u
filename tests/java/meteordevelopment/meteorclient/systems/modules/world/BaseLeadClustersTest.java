/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import java.util.List;

public final class BaseLeadClustersTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var left = new BaseLeadClusters.Accumulator();
        var right = new BaseLeadClusters.Accumulator();
        put(left, Blocks.CHEST, 15, -20, 0);
        put(right, Blocks.CRAFTING_TABLE, 16, -20, 0);
        put(right, Blocks.TORCH, 17, -20, 0);
        put(right, Blocks.WALL_TORCH, 18, -20, 0);
        for (int x = 19; x < 23; x++) put(right, Blocks.STONE_BRICKS, x, -20, 0);
        var snapshots = List.of(left.snapshot(), right.snapshot());
        var leads = BaseLeadClusters.find(snapshots, List.of());
        check(leads.size() == 1, "combine different clues across chunk boundary and deduplicate adjacent anchors");
        var lead = leads.getFirst();
        check(lead.score() == 10 && lead.evidence().containsAll(List.of(BaseLeadClusters.Kind.STORAGE,
            BaseLeadClusters.Kind.STATION, BaseLeadClusters.Kind.LIGHT, BaseLeadClusters.Kind.BUILDING)),
            "explain the score using distinct categories");
        check(BaseLeadClusters.find(List.of(right.snapshot(), left.snapshot()), List.of()).equals(leads), "stable ordering across chunk scan order");
        check(BaseLeadClusters.find(List.of(left.snapshot()), List.of()).isEmpty(), "unloaded/missing neighbors supply no clues");
        check(BaseLeadClusters.find(List.of(), List.of(new BlockPos(0, -20, 0))).isEmpty(), "a floor alone is not a base");

        var weak = new BaseLeadClusters.Accumulator();
        for (int i = 0; i < 100; i++) put(weak, Blocks.CHEST, i % 4, 0, i % 4);
        check(BaseLeadClusters.find(List.of(weak.snapshot()), List.of()).isEmpty(), "repeated chests alone cannot manufacture confidence");
        var pair = new BaseLeadClusters.Accumulator();
        put(pair, Blocks.CHEST, 0, 0, 0);
        put(pair, Blocks.FURNACE, 1, 0, 0);
        check(BaseLeadClusters.find(List.of(pair.snapshot()), List.of()).isEmpty(), "two categories alone do not qualify");
        var floorLead = BaseLeadClusters.find(List.of(pair.snapshot()), List.of(new BlockPos(2, 0, 0)));
        check(floorLead.size() == 1 && floorLead.getFirst().evidence().contains(BaseLeadClusters.Kind.CLEARING),
            "a measured nearby cleared floor can corroborate storage and a workstation");
        check(BaseLeadClusters.find(List.of(pair.snapshot()), List.of(new BlockPos(2, 40, 0))).isEmpty(), "distant vertical floors cannot corroborate");
        put(pair, Blocks.SPAWNER, 3, 0, 0);
        check(BaseLeadClusters.find(List.of(pair.snapshot()), List.of(new BlockPos(2, 0, 0))).isEmpty(),
            "known generated structure clues lower borderline scores");
        put(pair, Blocks.REDSTONE_WIRE, 4, 0, 0);
        put(pair, Blocks.REPEATER, 5, 0, 0);
        var generated = BaseLeadClusters.find(List.of(pair.snapshot()), List.of(new BlockPos(2, 0, 0)));
        check(generated.size() == 1 && generated.getFirst().generatedNearby() && generated.getFirst().score() == 9,
            "stronger mixed evidence survives the penalty with an explicit warning");

        var chain = new BaseLeadClusters.Accumulator();
        put(chain, Blocks.CRAFTING_TABLE, 0, 0, 0);
        put(chain, Blocks.TORCH, 16, 0, 0); put(chain, Blocks.TORCH, 17, 0, 0);
        for (int x = 32; x < 36; x++) put(chain, Blocks.STONE_BRICKS, x, 0, 0);
        check(BaseLeadClusters.find(List.of(chain.snapshot()), List.of()).isEmpty(), "distant evidence is not joined by a long chain");
        var capped = new BaseLeadClusters.Accumulator();
        for (int y = 0; y < 513; y++) capped.observe(BaseLeadClusters.Kind.LIGHT, new BlockPos(0, y * 8, 0));
        check(capped.snapshot().truncated() && capped.snapshot().cells().size() == 512, "dense or tall chunks use bounded memory");
        var snapshot = left.snapshot();
        put(left, Blocks.CHEST, 14, -20, 0);
        check(snapshot.equals(snapshots.getFirst()), "published cells do not mutate during subsequent scans");
    }

    private static void put(BaseLeadClusters.Accumulator target, net.minecraft.world.level.block.Block block, int x, int y, int z) {
        ChunkInsights.observeLeadBlock(target, block, new BlockPos(x, y, z));
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
