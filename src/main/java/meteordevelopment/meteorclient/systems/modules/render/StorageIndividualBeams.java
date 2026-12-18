/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** Keeps only the nearest live observations, avoiding an unbounded beam per container. */
final class StorageIndividualBeams {
    record Beam(BlockPos pos, double distanceSquared, int color) {}
    private static final Comparator<Beam> NEAREST = Comparator.comparingDouble(Beam::distanceSquared)
        .thenComparingInt(beam -> beam.pos().getX()).thenComparingInt(beam -> beam.pos().getY())
        .thenComparingInt(beam -> beam.pos().getZ());
    private final int limit;
    private final PriorityQueue<Beam> farthest = new PriorityQueue<>(NEAREST.reversed());

    StorageIndividualBeams(int limit) {
        if (limit < 1) throw new IllegalArgumentException("limit must be positive");
        this.limit = limit;
    }

    void clear() { farthest.clear(); }

    void offer(BlockPos pos, double distanceSquared, int color) {
        if (!Double.isFinite(distanceSquared) || distanceSquared < 0) return;
        if (farthest.size() == limit && distanceSquared > farthest.peek().distanceSquared()) return;
        Beam candidate = new Beam(pos.immutable(), distanceSquared, color);
        if (farthest.size() < limit) farthest.add(candidate);
        else if (NEAREST.compare(candidate, farthest.peek()) < 0) {
            farthest.poll();
            farthest.add(candidate);
        }
    }

    List<Beam> nearest() { return farthest.stream().sorted(NEAREST).toList(); }
}
