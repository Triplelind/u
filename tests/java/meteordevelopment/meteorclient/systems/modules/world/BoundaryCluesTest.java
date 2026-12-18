/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;

public final class BoundaryCluesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        eastWestAcrossNegativeCoordinates();
        northSouthAndRevalidation();
        unrelatedEvidenceDoesNotCombine();
    }

    private static void eastWestAcrossNegativeCoordinates() {
        var index = new BoundaryClues.Index();
        var left = new BoundaryClues.Scan(new ChunkPos(-1, 0));
        var right = new BoundaryClues.Scan(new ChunkPos(0, 0));
        for (int z = 3; z <= 6; z++) {
            left.observe(BoundaryClues.Type.BUILDING, new BlockPos(-1, -8, z));
            right.observe(BoundaryClues.Type.BUILDING, new BlockPos(0, -7, z));
        }
        index.update(left);
        check(index.size() == 0, "a single loaded chunk cannot create a cross-chunk clue");
        index.update(right);
        check(index.size() == 1, "overlapping windows join evidence across lane and negative-height boundaries");
        var hit = index.groups().values().iterator().next().getFirst();
        check(hit.type() == BoundaryClues.Type.BUILDING && hit.count() == 8 && hit.pos().getX() == -1,
            "matching group has an actual anchor and exact count");
        var remembered = ChunkInsights.boundaryCandidate(hit);
        check(remembered.chunk().equals(new ChunkPos(-1, 0)) && remembered.pos().equals(hit.pos())
            && remembered.evidence() == BaseCandidateHistory.Evidence.BOUNDARY_BUILDING && !remembered.preview(),
            "cross-chunk clue is eligible for the waypoint history at its actual location");
        index.invalidate(new ChunkPos(0, 0));
        check(index.size() == 0 && index.groups().isEmpty(), "unload or invalidation removes dependent clues");
        index.update(right);
        check(index.size() == 1, "reloading a matching neighbor restores the clue");
        index.clear();
        check(index.size() == 0 && index.groups().isEmpty(), "world reset clears all matches");
    }

    private static void northSouthAndRevalidation() {
        var index = new BoundaryClues.Index();
        var north = new BoundaryClues.Scan(new ChunkPos(1, -1));
        var south = new BoundaryClues.Scan(new ChunkPos(1, 0));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(20, 12, -1);
        north.observe(BoundaryClues.Type.CIRCUIT, cursor);
        cursor.set(21, 12, -1);
        north.observe(BoundaryClues.Type.CIRCUIT, cursor);
        south.observe(BoundaryClues.Type.CIRCUIT, new BlockPos(20, 12, 0));
        index.update(south);
        index.update(north);
        check(index.size() == 1, "redstone matches regardless of chunk arrival order");
        var hit = index.groups().values().iterator().next().getFirst();
        check(hit.pos().equals(new BlockPos(20, 12, -1)), "anchor is immutable");
        index.invalidate(north.chunk);
        check(index.size() == 0, "block changes remove stale clues before rescan");
        var replacement = new BoundaryClues.Scan(north.chunk);
        replacement.observe(BoundaryClues.Type.CIRCUIT, new BlockPos(20, 12, -1));
        index.update(replacement);
        check(index.size() == 0, "rescanned evidence below threshold is not restored");
        replacement = new BoundaryClues.Scan(north.chunk);
        for (int x = 20; x < 23; x++) replacement.observe(BoundaryClues.Type.CIRCUIT, new BlockPos(x, 12, -1));
        index.update(replacement);
        check(index.size() == 0, "a chunk with a full threshold uses its ordinary marker");
    }

    private static void unrelatedEvidenceDoesNotCombine() {
        var index = new BoundaryClues.Index();
        var a = new BoundaryClues.Scan(new ChunkPos(0, 0));
        var b = new BoundaryClues.Scan(new ChunkPos(1, 0));
        for (int z = 0; z < 4; z++) {
            a.observe(BoundaryClues.Type.FARM, new BlockPos(15, 0, z));
            b.observe(BoundaryClues.Type.FARM, new BlockPos(16, 40, z));
            b.observe(BoundaryClues.Type.BUILDING, new BlockPos(16, 0, z));
        }
        index.update(a);
        index.update(b);
        check(index.size() == 0, "different types or distant heights do not combine");
        var c = new BoundaryClues.Scan(new ChunkPos(1, 0));
        for (int z = 12; z < 16; z++) c.observe(BoundaryClues.Type.FARM, new BlockPos(16, 0, z));
        index.update(c);
        check(index.size() == 0, "distant positions along the edge do not combine");
        try {
            a.observe(BoundaryClues.Type.FARM, new BlockPos(16, 0, 0));
            throw new AssertionError("out-of-chunk position accepted");
        } catch (IllegalArgumentException expected) { }
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
