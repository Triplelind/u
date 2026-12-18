/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded session history of observations, not a claim that a base still exists. */
final class BaseCandidateHistory {
    enum Evidence {
        BUILDING("Building", 1, false), FARM("Farm", 2, false), CIRCUIT("Redstone", 3, false),
        FIXTURE("Fixture", 4, false), STORAGE("Storage", 5, false),
        BOUNDARY_BUILDING("Building across chunks", 1, true),
        BOUNDARY_FARM("Farm across chunks", 2, true),
        BOUNDARY_CIRCUIT("Redstone across chunks", 3, true);
        final String label;
        final int priority;
        final boolean boundary;
        Evidence(String label, int priority, boolean boundary) {
            this.label = label; this.priority = priority; this.boundary = boundary;
        }
    }

    record Candidate(ChunkPos chunk, BlockPos pos, Evidence evidence, int score, boolean preview) {
        Candidate { pos = pos.immutable(); }
    }

    private final Map<ChunkPos, Candidate> entries = new LinkedHashMap<>();
    private final int limit;

    BaseCandidateHistory(int limit) {
        if (limit < 1) throw new IllegalArgumentException("limit must be positive");
        this.limit = limit;
    }

    void observe(ChunkPos pos, Candidate candidate, boolean preview) {
        Candidate old = entries.get(pos);
        if (candidate == null) {
            // A partial preview cannot disprove an earlier completed scan.
            if (!preview || old != null && old.preview()) entries.remove(pos);
            return;
        }
        if (!pos.equals(candidate.chunk()) || preview != candidate.preview()) throw new IllegalArgumentException("mismatched observation");
        entries.remove(pos);
        entries.put(pos, candidate);
        if (entries.size() > limit) entries.remove(entries.keySet().iterator().next());
    }

    void observeChunk(ChunkPos pos, Candidate candidate, boolean preview) {
        Candidate previous = entries.get(pos);
        // A partial view of one chunk cannot disprove an earlier two-chunk observation.
        if (!preview && previous != null && previous.evidence().boundary
            && (candidate == null || candidate.evidence().priority < previous.evidence().priority)) return;
        observe(pos, candidate, preview);
    }

    void observeBoundary(Candidate candidate) {
        if (!candidate.evidence().boundary || candidate.preview()) throw new IllegalArgumentException("not a boundary observation");
        Candidate previous = entries.get(candidate.chunk());
        if (previous != null && (previous.evidence().priority > candidate.evidence().priority
            || previous.evidence().priority == candidate.evidence().priority && !previous.evidence().boundary)) return;
        observe(candidate.chunk(), candidate, false);
    }

    Candidate get(ChunkPos pos) { return entries.get(pos); }
    int size() { return entries.size(); }
    List<Candidate> snapshot() { return List.copyOf(entries.values()); }
    void clear() { entries.clear(); }

    List<Candidate> ranked(int max) {
        List<Candidate> candidates = new ArrayList<>(entries.values());
        candidates.sort(Comparator.comparingInt((Candidate c) -> c.evidence().priority).reversed()
            .thenComparing(Comparator.comparingInt(Candidate::score).reversed())
            .thenComparingInt(c -> c.chunk().x()).thenComparingInt(c -> c.chunk().z()));
        return List.copyOf(candidates.subList(0, Math.min(max, candidates.size())));
    }
}
