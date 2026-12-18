/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.world.level.ChunkPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Groups remembered observations connected by nearby links, including historical observations. */
final class BaseCandidateGroups {
    static final int HORIZONTAL_LINK = 48;
    static final int VERTICAL_LINK = 24;
    record Group(List<BaseCandidateHistory.Candidate> clues, int types, int previews) {
        Group { clues = List.copyOf(clues); }
        BaseCandidateHistory.Candidate representative() { return clues.getFirst(); }
    }

    /** The caller supplies the existing ranked history, which determines display order. */
    static List<Group> find(List<BaseCandidateHistory.Candidate> observations) {
        // History normally has one observation per chunk; ignore malformed or duplicate
        // entries so an inconsistent snapshot cannot crash the menu.
        List<BaseCandidateHistory.Candidate> valid = new ArrayList<>();
        Map<ChunkPos, Integer> byChunk = new HashMap<>();
        for (var clue : observations) {
            if (clue == null || clue.chunk() == null || clue.evidence() == null
                || (clue.pos().getX() >> 4) != clue.chunk().x() || (clue.pos().getZ() >> 4) != clue.chunk().z()
                || byChunk.containsKey(clue.chunk())) continue;
            byChunk.put(clue.chunk(), valid.size());
            valid.add(clue);
        }

        // A 48-block link cannot cross more than three 16-block chunk boundaries.
        // At most 49 chunk lookups per observation find connected components without
        // loading chunks. Hash lookups make the search expected O(n), with O(n) memory.
        int[] componentFor = new int[valid.size()];
        java.util.Arrays.fill(componentFor, -1);
        int componentCount = 0;
        ArrayDeque<Integer> pending = new ArrayDeque<>();
        for (int i = 0; i < valid.size(); i++) {
            if (componentFor[i] != -1) continue;
            int component = componentCount++;
            componentFor[i] = component;
            pending.addLast(i);
            while (!pending.isEmpty()) {
                var clue = valid.get(pending.removeFirst());
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        var index = byChunk.get(new ChunkPos(clue.chunk().x() + dx, clue.chunk().z() + dz));
                        if (index != null && componentFor[index] == -1 && linked(clue, valid.get(index))) {
                            componentFor[index] = component;
                            pending.addLast(index);
                        }
                    }
                }
            }
        }
        // Visit the ranked input once more so both groups and members retain its order.
        List<List<BaseCandidateHistory.Candidate>> components = new ArrayList<>();
        for (int i = 0; i < componentCount; i++) components.add(new ArrayList<>());
        for (int i = 0; i < valid.size(); i++) components.get(componentFor[i]).add(valid.get(i));
        List<Group> groups = new ArrayList<>();
        for (var clues : components) {
            if (clues.size() < 2) continue;
            Set<Integer> types = new HashSet<>();
            int previews = 0;
            for (var clue : clues) {
                // Direct and across-chunk versions of the same clue are one type.
                types.add(clue.evidence().priority);
                if (clue.preview()) previews++;
            }
            groups.add(new Group(clues, types.size(), previews));
        }
        return List.copyOf(groups);
    }

    private static boolean linked(BaseCandidateHistory.Candidate a, BaseCandidateHistory.Candidate b) {
        long dx = (long) a.pos().getX() - b.pos().getX();
        long dy = (long) a.pos().getY() - b.pos().getY();
        long dz = (long) a.pos().getZ() - b.pos().getZ();
        return Math.abs(dx) <= HORIZONTAL_LINK && Math.abs(dz) <= HORIZONTAL_LINK
            && Math.abs(dy) <= VERTICAL_LINK && dx * dx + dz * dz <= HORIZONTAL_LINK * HORIZONTAL_LINK;
    }
}
