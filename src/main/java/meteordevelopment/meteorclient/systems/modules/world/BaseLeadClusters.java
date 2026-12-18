/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Local evidence neighborhoods. Scores are heuristics, not calibrated probabilities. */
final class BaseLeadClusters {
    static final int MAX_CELLS_PER_CHUNK = 512;
    static final int MAX_TALL_CHUNK_CELLS = 2048;
    private static final int MAX_COUNT = 8;
    private static final int MAX_LEADS = 32;

    enum Kind { STORAGE, STATION, LIGHT, BUILDING, REDSTONE, FARM, CLEARING, GENERATED }
    private static final Kind[] KINDS = Kind.values();
    record Key(int x, int y, int z) {
        static Key at(BlockPos pos) { return new Key(pos.getX() >> 3, pos.getY() >> 3, pos.getZ() >> 3); }
    }
    record Cell(Key key, List<Integer> counts, BlockPos anchor) {
        Cell { counts = List.copyOf(counts); anchor = anchor == null ? null : anchor.immutable(); }
        int count(Kind kind) { return counts.get(kind.ordinal()); }
    }
    record Snapshot(List<Cell> cells, boolean truncated) {
        Snapshot { cells = List.copyOf(cells); }
    }
    record Lead(BlockPos anchor, int score, Set<Kind> evidence, boolean generatedNearby) {
        Lead { anchor = anchor.immutable(); evidence = Set.copyOf(evidence); }
    }

    /** One scan owns one accumulator. Cell counts are capped to limit repetition bias. */
    static final class Accumulator {
        private final Map<Key, MutableCell> cells = new HashMap<>();
        private final int cellLimit;
        private boolean truncated;

        Accumulator() { this(MAX_CELLS_PER_CHUNK); }

        Accumulator(int cellLimit) {
            if (cellLimit < 1 || cellLimit > MAX_TALL_CHUNK_CELLS) throw new IllegalArgumentException("invalid cell limit");
            this.cellLimit = cellLimit;
        }

        void observe(Kind kind, BlockPos pos) {
            Key key = Key.at(pos);
            MutableCell cell = cells.get(key);
            if (cell == null) {
                if (cells.size() >= cellLimit) { truncated = true; return; }
                cell = new MutableCell(key);
                cells.put(key, cell);
            }
            int i = kind.ordinal();
            if (cell.counts[i] < MAX_COUNT) cell.counts[i]++;
            if ((kind == Kind.STORAGE || kind == Kind.STATION) && (cell.anchor == null || before(pos, cell.anchor))) cell.anchor = pos.immutable();
        }

        Snapshot snapshot() {
            List<Cell> result = new ArrayList<>(cells.size());
            for (MutableCell cell : cells.values()) result.add(cell.freeze());
            return new Snapshot(result, truncated);
        }
    }

    /** Each 16-block-tall section intersects two 8-block cell layers and four X/Z cells. */
    static int capacityForSections(int sections) {
        long geometricMaximum = Math.max(0L, (long) sections) * 8;
        return (int) Math.max(MAX_CELLS_PER_CHUNK, Math.min(MAX_TALL_CHUNK_CELLS, geometricMaximum));
    }

    private static final class MutableCell {
        final Key key;
        final int[] counts = new int[KINDS.length];
        BlockPos anchor;
        MutableCell(Key key) { this.key = key; }
        Cell freeze() {
            List<Integer> values = new ArrayList<>(counts.length);
            for (int count : counts) values.add(count);
            return new Cell(key, values, anchor);
        }
    }

    static List<Lead> find(List<Snapshot> snapshots, List<BlockPos> clearedFloors) {
        return find(snapshots, clearedFloors, lead -> true);
    }

    /** The caller's filter is applied before deduplication and the result cap. */
    static List<Lead> find(List<Snapshot> snapshots, List<BlockPos> clearedFloors, Predicate<Lead> filter) {
        Map<Key, Cell> cells = new HashMap<>();
        for (Snapshot snapshot : snapshots) for (Cell cell : snapshot.cells()) cells.put(cell.key(), cell);
        Set<Key> clearings = new java.util.HashSet<>();
        for (BlockPos pos : clearedFloors) clearings.add(Key.at(pos));
        List<Lead> raw = new ArrayList<>();
        for (Cell focus : cells.values()) {
            if (focus.anchor() == null) continue;
            int[] counts = new int[KINDS.length];
            Key key = focus.key();
            // Fixed 5x3x5 cell neighborhood prevents long transitive chains linking distant bases.
            for (int dx = -2; dx <= 2; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -2; dz <= 2; dz++) {
                Key neighbor = new Key(key.x() + dx, key.y() + dy, key.z() + dz);
                Cell cell = cells.get(neighbor);
                if (cell != null) for (Kind kind : KINDS) counts[kind.ordinal()] = Math.min(MAX_COUNT, counts[kind.ordinal()] + cell.count(kind));
                if (clearings.contains(neighbor)) counts[Kind.CLEARING.ordinal()] = 1;
            }
            EnumSet<Kind> support = EnumSet.noneOf(Kind.class);
            if (counts[Kind.STORAGE.ordinal()] > 0) support.add(Kind.STORAGE);
            if (counts[Kind.STATION.ordinal()] > 0) support.add(Kind.STATION);
            if (counts[Kind.LIGHT.ordinal()] >= 2) support.add(Kind.LIGHT);
            if (counts[Kind.BUILDING.ordinal()] >= 4) support.add(Kind.BUILDING);
            if (counts[Kind.REDSTONE.ordinal()] >= 2) support.add(Kind.REDSTONE);
            if (counts[Kind.FARM.ordinal()] >= 4) support.add(Kind.FARM);
            if (counts[Kind.CLEARING.ordinal()] > 0) support.add(Kind.CLEARING);
            int score = (support.contains(Kind.STORAGE) ? 4 : 0) + (support.contains(Kind.STATION) ? 3 : 0)
                + (support.contains(Kind.LIGHT) ? 1 : 0) + (support.contains(Kind.BUILDING) ? 2 : 0)
                + (support.contains(Kind.REDSTONE) ? 3 : 0) + (support.contains(Kind.FARM) ? 2 : 0)
                + (support.contains(Kind.CLEARING) ? 2 : 0);
            boolean generated = counts[Kind.GENERATED.ordinal()] > 0;
            if (generated) score -= 3;
            // Require varied supporting categories; a huge pile of one block type cannot dominate.
            if (support.size() >= 3 && score >= 9) {
                Lead lead = new Lead(focus.anchor(), score, support, generated);
                if (filter.test(lead)) raw.add(lead);
            }
        }
        raw.sort(Comparator.comparingInt(Lead::score).reversed()
            .thenComparing(Comparator.comparingInt((Lead l) -> l.evidence().size()).reversed())
            .thenComparingInt(l -> l.anchor().getX()).thenComparingInt(l -> l.anchor().getY()).thenComparingInt(l -> l.anchor().getZ()));
        List<Lead> selected = new ArrayList<>();
        for (Lead lead : raw) {
            boolean overlap = false;
            for (Lead old : selected) if (near(lead.anchor(), old.anchor())) { overlap = true; break; }
            if (!overlap) selected.add(lead);
            if (selected.size() == MAX_LEADS) break;
        }
        return List.copyOf(selected);
    }

    private static boolean near(BlockPos a, BlockPos b) {
        long dx = (long) a.getX() - b.getX(), dy = (long) a.getY() - b.getY(), dz = (long) a.getZ() - b.getZ();
        return Math.abs(dx) <= 24 && Math.abs(dz) <= 24 && Math.abs(dy) <= 16 && dx * dx + dz * dz <= 24 * 24;
    }

    private static boolean before(BlockPos a, BlockPos b) {
        return a.getX() != b.getX() ? a.getX() < b.getX() : a.getY() != b.getY() ? a.getY() < b.getY() : a.getZ() < b.getZ();
    }

    private BaseLeadClusters() {}
}
