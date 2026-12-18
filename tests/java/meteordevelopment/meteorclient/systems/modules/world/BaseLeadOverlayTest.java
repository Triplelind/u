/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class BaseLeadOverlayTest {
    public static void main(String[] args) {
        var evidence = EnumSet.of(BaseLeadClusters.Kind.STORAGE, BaseLeadClusters.Kind.STATION, BaseLeadClusters.Kind.LIGHT);
        var lead = new BaseLeadClusters.Lead(new BlockPos(2, -40, 3), 10, evidence, true);
        check(BaseLeadOverlay.label(lead, 42).equals("Possible base | storage + workstation +1 more | 42m | generated clue nearby"),
            "label exposes evidence, distance and known generated-structure caveat");
        var calls = new AtomicInteger();
        var cache = new BaseLeadOverlay();
        java.util.function.Supplier<List<BaseLeadClusters.Lead>> compute = () -> { calls.incrementAndGet(); return List.of(lead); };
        cache.tick(true, false, compute);
        check(cache.leads().equals(List.of(lead)) && calls.get() == 1, "initial lead is computed immediately");
        for (int i = 0; i < 19; i++) cache.tick(true, false, compute);
        check(calls.get() == 1, "do not recompute every frame or tick");
        cache.tick(true, false, compute);
        check(calls.get() == 1, "unchanged evidence does not trigger unnecessary work");
        for (int i = 0; i < 19; i++) { cache.invalidate(); cache.tick(true, false, compute); }
        check(cache.leads().isEmpty(), "changed block data immediately hides old leads");
        cache.invalidate(); cache.tick(true, false, compute);
        check(calls.get() == 2 && cache.leads().size() == 1, "repeated invalidation cannot indefinitely delay refresh");
        cache.tick(true, true, compute);
        check(calls.get() == 3, "cleared area source toggles trigger refresh");
        for (int i = 0; i < 20; i++) cache.tick(true, true, compute);
        check(calls.get() == 4, "active cleared-area observations are periodically rechecked");
        cache.tick(false, false, compute);
        check(cache.leads().isEmpty() && calls.get() == 4, "disabled overlay clears cached evidence");
        cache.tick(true, false, compute);
        check(calls.get() == 5, "reactivation recomputes instead of reusing old world state");
        cache.chunkChanged(new ChunkPos(50, -50));
        check(cache.leads().size() == 1, "distant updates retain current leads until the next refresh");
        for (int i = 0; i < 20; i++) cache.tick(true, false, compute);
        check(calls.get() == 6, "distant changes are incorporated on the next refresh");
        cache.chunkChanged(new ChunkPos(3, -3));
        check(cache.leads().isEmpty(), "nearby chunk updates immediately hide potentially stale leads");

        var chunk = new ChunkPos(0, 0);
        var result = new ChunkInsights.Result(chunk, List.of(), 12, 2, 0,
            Map.of(ChunkInsights.Kind.STORAGE, 2, ChunkInsights.Kind.BUILD, 1, ChunkInsights.Kind.LIGHT, 9), false);
        check(ChunkInsights.activityLabel(result).equals("Storage: 2 | Fixtures: 1"), "show specific counts in useful priority order");
        var partial = new ChunkInsights.Result(chunk, List.of(), 5, 1, 0, Map.of(ChunkInsights.Kind.STORAGE, 1), true);
        check(ChunkInsights.activityLabel(partial).equals("Storage preview: 1"), "partial scans are labeled as previews");
        var empty = new ChunkInsights.Result(chunk, List.of(), 3, 0, 0, Map.of(), false);
        check(ChunkInsights.activityLabel(empty).equals("Possible activity"), "unknown evidence remains an uncertain activity clue");
    }

    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
}
