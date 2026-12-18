/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

public final class BaseCandidateHistoryTest {
    public static void main(String[] args) {
        var history = new BaseCandidateHistory(2);
        var one = new ChunkPos(0, 0);
        var two = new ChunkPos(1, 0);
        var three = new ChunkPos(2, 0);
        var mutable = new BlockPos.MutableBlockPos(1, 2, 3);
        var storage = new BaseCandidateHistory.Candidate(one, mutable, BaseCandidateHistory.Evidence.STORAGE, 5, true);
        mutable.set(9, 9, 9);
        check(storage.pos().equals(new BlockPos(1, 2, 3)), "observation position is immutable");
        history.observe(one, storage, true);
        history.observe(one, null, true);
        check(history.size() == 0, "removed storage clears its partial preview");
        var complete = new BaseCandidateHistory.Candidate(one, storage.pos(), BaseCandidateHistory.Evidence.STORAGE, 5, false);
        history.observe(one, complete, false);
        history.observe(one, null, true);
        check(history.get(one).equals(complete), "empty preview does not erase completed observation");
        var farm = new BaseCandidateHistory.Candidate(two, new BlockPos(17, 4, 2), BaseCandidateHistory.Evidence.FARM, 90, false);
        history.observe(two, farm, false);
        check(history.ranked(2).getFirst().equals(complete), "storage ranks above weaker clues even with a lower score");
        history.observe(one, complete, false);
        var circuit = new BaseCandidateHistory.Candidate(three, new BlockPos(33, 5, 2), BaseCandidateHistory.Evidence.CIRCUIT, 3, false);
        history.observe(three, circuit, false);
        check(history.size() == 2 && history.get(two) == null, "bounded history evicts least recently observed chunk");
        history.observe(one, null, false);
        check(history.get(one) == null, "completed scan without evidence removes obsolete clue");
        check(history.ranked(1).equals(java.util.List.of(circuit)), "ranking respects list limit");
        history.clear();
        check(history.size() == 0 && history.ranked(10).isEmpty(), "clear removes session history");
        var boundary = new BaseCandidateHistory.Candidate(one, new BlockPos(15, 2, 3), BaseCandidateHistory.Evidence.BOUNDARY_FARM, 3, false);
        history.observeBoundary(boundary);
        history.observeChunk(one, null, false);
        check(history.get(one).equals(boundary), "a single chunk rescan cannot disprove remembered cross-chunk evidence");
        var weak = new BaseCandidateHistory.Candidate(one, new BlockPos(1, 2, 3), BaseCandidateHistory.Evidence.BUILDING, 3, false);
        history.observeChunk(one, weak, false);
        check(history.get(one).equals(boundary), "weaker single-chunk evidence preserves the boundary clue");
        history.observeChunk(one, complete, false);
        history.observeBoundary(boundary);
        check(history.get(one).equals(complete), "a boundary clue does not replace stronger storage evidence");
        var directFarm = new BaseCandidateHistory.Candidate(two, new BlockPos(17, 4, 2), BaseCandidateHistory.Evidence.FARM, 3, false);
        var crossFarm = new BaseCandidateHistory.Candidate(two, new BlockPos(16, 4, 2), BaseCandidateHistory.Evidence.BOUNDARY_FARM, 3, false);
        history.observeChunk(two, directFarm, false);
        history.observeBoundary(crossFarm);
        check(history.get(two).equals(directFarm), "equal-priority direct evidence keeps its position");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
