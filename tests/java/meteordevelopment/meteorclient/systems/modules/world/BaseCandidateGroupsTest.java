/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

public final class BaseCandidateGroupsTest {
    public static void main(String[] args) {
        var storage = clue(0, -20, 0, BaseCandidateHistory.Evidence.STORAGE, true);
        var farm = clue(48, 4, 0, BaseCandidateHistory.Evidence.FARM, false);
        var redstone = clue(96, 4, 0, BaseCandidateHistory.Evidence.BOUNDARY_CIRCUIT, false);
        var high = clue(16, 30, 0, BaseCandidateHistory.Evidence.FIXTURE, false);
        var distant = clue(300, -20, 0, BaseCandidateHistory.Evidence.BUILDING, false);
        var observations = List.of(storage, farm, redstone, high, distant);
        var groups = BaseCandidateGroups.find(observations);
        check(groups.size() == 1, "isolated clues are omitted from group view");
        var group = groups.getFirst();
        check(group.clues().size() == 3 && group.clues().containsAll(List.of(storage, farm, redstone)),
            "inclusive horizontal and vertical limits form transitive links");
        check(group.representative().equals(storage) && group.types() == 3 && group.previews() == 1,
            "group counts categories and partial observations and keeps strong clues first");
        var boundaryFarm = clue(16, -20, 0, BaseCandidateHistory.Evidence.BOUNDARY_FARM, false);
        check(BaseCandidateGroups.find(List.of(farm, boundaryFarm)).getFirst().types() == 1,
            "boundary and direct versions of an evidence type are counted together");
        check(BaseCandidateGroups.find(List.of(clue(0, 0, 0, BaseCandidateHistory.Evidence.FARM, false),
            clue(49, 0, 0, BaseCandidateHistory.Evidence.FARM, false))).isEmpty(), "horizontal range is bounded");
        check(BaseCandidateGroups.find(List.of(clue(0, 0, 0, BaseCandidateHistory.Evidence.FARM, false),
            clue(16, 25, 0, BaseCandidateHistory.Evidence.FARM, false))).isEmpty(), "vertical range is bounded");
        check(BaseCandidateGroups.find(List.of(clue(0, 0, 0, BaseCandidateHistory.Evidence.FARM, false),
            clue(40, 0, 40, BaseCandidateHistory.Evidence.FARM, false))).isEmpty(), "horizontal distance uses a circle");
        check(BaseCandidateGroups.find(List.of(clue(Integer.MIN_VALUE, 0, 0, BaseCandidateHistory.Evidence.FARM, false),
            clue(Integer.MAX_VALUE, 0, 0, BaseCandidateHistory.Evidence.FARM, false))).isEmpty(), "coordinate subtraction cannot overflow");
        var shuffled = new ArrayList<>(observations);
        for (int i = 0; i < 100; i++) {
            Collections.shuffle(shuffled, new Random(i));
            var shuffledGroups = BaseCandidateGroups.find(shuffled);
            check(shuffledGroups.size() == 1 && java.util.Set.copyOf(shuffledGroups.getFirst().clues()).equals(java.util.Set.copyOf(group.clues())),
                "group membership does not depend on input order");
        }
        check(BaseCandidateGroups.find(List.of()).isEmpty(), "empty input has no groups");
        var invalid = new BaseCandidateHistory.Candidate(new ChunkPos(4, 4), new BlockPos(1, 2, 3), BaseCandidateHistory.Evidence.FARM, 3, false);
        var noisy = new ArrayList<>(observations);
        noisy.add(storage);
        noisy.add(invalid);
        noisy.add(null);
        check(BaseCandidateGroups.find(noisy).equals(groups), "invalid and duplicate observations are ignored");
        compareToBruteForce();
    }

    private static void compareToBruteForce() {
        Random random = new Random(735);
        for (int sample = 0; sample < 100; sample++) {
            var clues = new ArrayList<BaseCandidateHistory.Candidate>();
            var used = new java.util.HashSet<ChunkPos>();
            while (clues.size() < 70) {
                int chunkX = random.nextInt(19) - 9, chunkZ = random.nextInt(19) - 9;
                if (!used.add(new ChunkPos(chunkX, chunkZ))) continue;
                clues.add(clue(chunkX * 16 + random.nextInt(16), random.nextInt(81) - 40,
                    chunkZ * 16 + random.nextInt(16), BaseCandidateHistory.Evidence.FARM, false));
            }
            var expected = new java.util.HashSet<java.util.Set<BaseCandidateHistory.Candidate>>();
            var seen = new boolean[clues.size()];
            for (int i = 0; i < clues.size(); i++) {
                if (seen[i]) continue;
                var component = new java.util.HashSet<BaseCandidateHistory.Candidate>();
                var queue = new java.util.ArrayDeque<Integer>();
                seen[i] = true;
                queue.add(i);
                while (!queue.isEmpty()) {
                    var a = clues.get(queue.removeFirst());
                    component.add(a);
                    for (int j = 0; j < clues.size(); j++) {
                        var b = clues.get(j);
                        long dx = (long) a.pos().getX() - b.pos().getX();
                        long dy = (long) a.pos().getY() - b.pos().getY();
                        long dz = (long) a.pos().getZ() - b.pos().getZ();
                        if (!seen[j] && Math.abs(dy) <= 24 && dx * dx + dz * dz <= 48 * 48) {
                            seen[j] = true;
                            queue.add(j);
                        }
                    }
                }
                if (component.size() > 1) expected.add(component);
            }
            var actual = new java.util.HashSet<java.util.Set<BaseCandidateHistory.Candidate>>();
            for (var group : BaseCandidateGroups.find(clues)) actual.add(java.util.Set.copyOf(group.clues()));
            check(actual.equals(expected), "chunk-indexed search matches brute-force connectivity");
        }
    }

    private static BaseCandidateHistory.Candidate clue(int x, int y, int z, BaseCandidateHistory.Evidence evidence, boolean preview) {
        return new BaseCandidateHistory.Candidate(new ChunkPos(x >> 4, z >> 4), new BlockPos(x, y, z), evidence, 3, preview);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
