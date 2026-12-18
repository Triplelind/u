/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Matches bounded groups on opposite sides of loaded chunk edges; generated structures can match too. */
final class BoundaryClues {
    enum Type {
        BUILDING(8, "Possible building across chunks"),
        FARM(8, "Possible farm across chunks"),
        CIRCUIT(3, "Possible redstone across chunks");
        final int threshold;
        final String label;
        Type(int threshold, String label) { this.threshold = threshold; this.label = label; }
    }
    private enum Side { WEST, EAST, NORTH, SOUTH }
    private record CellKey(int vertical, int horizontal, Type type) {}
    private static final class Cell {
        int count;
        final BlockPos first;
        Cell(BlockPos pos) { first = pos.immutable(); }
    }
    record Hit(Type type, BlockPos pos, int count) {}
    record Edge(ChunkPos first, ChunkPos second) {}

    /** One scan belongs to one chunk and is no longer modified after it is submitted to the index. */
    static final class Scan {
        final ChunkPos chunk;
        private final EnumMap<Side, Map<CellKey, Cell>> sides = new EnumMap<>(Side.class);
        Scan(ChunkPos chunk) { this.chunk = chunk; }

        void observe(Type type, BlockPos pos) {
            int x = pos.getX() - chunk.getMinBlockX(), z = pos.getZ() - chunk.getMinBlockZ();
            if (x < 0 || x >= 16 || z < 0 || z >= 16) throw new IllegalArgumentException("position outside chunk");
            if (x < 4) add(Side.WEST, z, type, pos);
            if (x >= 12) add(Side.EAST, z, type, pos);
            if (z < 4) add(Side.NORTH, x, type, pos);
            if (z >= 12) add(Side.SOUTH, x, type, pos);
        }

        private void add(Side side, int along, Type type, BlockPos pos) {
            var cells = sides.computeIfAbsent(side, _ -> new HashMap<>());
            // Overlapping 8-wide and 16-high windows avoid losing clues at bin boundaries.
            int h = along >> 2, v = pos.getY() >> 3;
            for (int dh = -1; dh <= 0; dh++) {
                if (h + dh < 0 || h + dh > 3) continue;
                for (int dv = -1; dv <= 0; dv++) {
                    Cell cell = cells.computeIfAbsent(new CellKey(v + dv, h + dh, type), _ -> new Cell(pos));
                    if (cell.count < type.threshold) cell.count++;
                }
            }
        }
        private Map<CellKey, Cell> cells(Side side) { return sides.getOrDefault(side, Map.of()); }
    }

    static final class Index {
        private final Map<ChunkPos, Scan> chunks = new HashMap<>();
        private final Map<Edge, List<Hit>> edges = new HashMap<>();
        private final Map<Edge, List<Hit>> view = java.util.Collections.unmodifiableMap(edges);
        private int count;

        List<Hit> update(Scan scan) {
            chunks.put(scan.chunk, scan);
            List<Hit> observed = new ArrayList<>();
            for (Edge edge : edgesFor(scan.chunk)) {
                refresh(edge);
                List<Hit> hits = edges.get(edge);
                if (hits != null) observed.addAll(hits);
            }
            return List.copyOf(observed);
        }
        void invalidate(ChunkPos pos) {
            chunks.remove(pos);
            for (Edge edge : edgesFor(pos)) remove(edge);
        }
        void clear() { chunks.clear(); edges.clear(); count = 0; }
        int size() { return count; }
        Map<Edge, List<Hit>> groups() { return view; }

        private void refresh(Edge edge) {
            remove(edge);
            Scan first = chunks.get(edge.first), second = chunks.get(edge.second);
            if (first == null || second == null) return;
            boolean east = edge.first.x() != edge.second.x();
            var a = first.cells(east ? Side.EAST : Side.SOUTH);
            var b = second.cells(east ? Side.WEST : Side.NORTH);
            EnumMap<Type, Hit> best = new EnumMap<>(Type.class);
            for (var entry : a.entrySet()) {
                Cell other = b.get(entry.getKey());
                if (other == null) continue;
                Cell cell = entry.getValue();
                Type type = entry.getKey().type();
                int total = cell.count + other.count;
                // A full threshold on one side already triggers the ordinary chunk scan.
                if (cell.count >= type.threshold || other.count >= type.threshold || total < type.threshold) continue;
                Hit hit = new Hit(type, cell.first, total);
                Hit previous = best.get(type);
                if (previous == null || better(hit, previous)) best.put(type, hit);
            }
            if (!best.isEmpty()) {
                List<Hit> hits = List.copyOf(best.values());
                edges.put(edge, hits);
                count += hits.size();
            }
        }
        private void remove(Edge edge) {
            List<Hit> removed = edges.remove(edge);
            if (removed != null) count -= removed.size();
        }
    }

    private static boolean better(Hit a, Hit b) {
        if (a.count != b.count) return a.count > b.count;
        if (a.pos.getY() != b.pos.getY()) return a.pos.getY() < b.pos.getY();
        if (a.pos.getX() != b.pos.getX()) return a.pos.getX() < b.pos.getX();
        return a.pos.getZ() < b.pos.getZ();
    }
    private static List<Edge> edgesFor(ChunkPos p) {
        return List.of(new Edge(new ChunkPos(p.x() - 1, p.z()), p), new Edge(p, new ChunkPos(p.x() + 1, p.z())),
            new Edge(new ChunkPos(p.x(), p.z() - 1), p), new Edge(p, new ChunkPos(p.x(), p.z() + 1)));
    }

    private BoundaryClues() {}
}
