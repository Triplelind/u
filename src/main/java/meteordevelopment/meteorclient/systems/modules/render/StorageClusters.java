/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Time-sliced connected components of nearby observed storage blocks. */
final class StorageClusters {
    record Group(double x, double y, double z, int blocks) {}
    private record Cell(int x, int y, int z) {}

    static final class Scan {
        private final List<BlockPos> positions;
        private final int radius, minimum;
        private final long radiusSquared;
        private final int[] parent, sizes;
        private final Map<Cell, List<Integer>> cells = new HashMap<>();
        private int point, neighbor, offset;
        private Cell currentCell;
        private List<Integer> currentNeighbors;
        private List<Group> result;

        Scan(List<BlockPos> positions, int radius, int minimum) {
            if (radius < 1 || minimum < 1) throw new IllegalArgumentException("radius and minimum must be positive");
            var unique = new LinkedHashSet<BlockPos>();
            for (BlockPos pos : positions) unique.add(pos.immutable());
            this.positions = List.copyOf(unique);
            this.radius = radius;
            this.minimum = minimum;
            this.radiusSquared = (long) radius * radius;
            parent = new int[this.positions.size()];
            sizes = new int[this.positions.size()];
            for (int i = 0; i < parent.length; i++) { parent[i] = i; sizes[i] = 1; }
        }

        /** Each budget unit visits one neighbor cell or one candidate pair. */
        void advance(int budget) {
            while (budget > 0 && point < positions.size()) {
                BlockPos pos = positions.get(point);
                if (currentCell == null) currentCell = cell(pos);
                if (neighbor == 27) {
                    cells.computeIfAbsent(currentCell, _ -> new ArrayList<>()).add(point++);
                    neighbor = 0;
                    offset = 0;
                    currentCell = null;
                    budget--;
                    continue;
                }
                if (currentNeighbors == null) {
                    Cell adjacent = new Cell(currentCell.x() + neighbor / 9 - 1, currentCell.y() + (neighbor / 3) % 3 - 1,
                        currentCell.z() + neighbor % 3 - 1);
                    currentNeighbors = cells.get(adjacent);
                    if (currentNeighbors == null) {
                        neighbor++;
                        budget--;
                        continue;
                    }
                }
                int other = currentNeighbors.get(offset++);
                BlockPos target = positions.get(other);
                long dx = (long) pos.getX() - target.getX(), dy = (long) pos.getY() - target.getY(), dz = (long) pos.getZ() - target.getZ();
                if (dx * dx + dy * dy + dz * dz <= radiusSquared) union(point, other);
                if (offset == currentNeighbors.size()) { currentNeighbors = null; neighbor++; offset = 0; }
                budget--;
            }
            if (point == positions.size() && result == null) finish();
        }

        boolean done() { return result != null; }
        List<Group> groups() {
            if (!done()) throw new IllegalStateException("scan is still running");
            return result;
        }

        private Cell cell(BlockPos pos) {
            return new Cell(Math.floorDiv(pos.getX(), radius), Math.floorDiv(pos.getY(), radius), Math.floorDiv(pos.getZ(), radius));
        }

        private int root(int i) {
            while (parent[i] != i) { parent[i] = parent[parent[i]]; i = parent[i]; }
            return i;
        }

        private void union(int a, int b) {
            a = root(a); b = root(b);
            if (a == b) return;
            if (sizes[a] < sizes[b]) { int temp = a; a = b; b = temp; }
            parent[b] = a;
            sizes[a] += sizes[b];
        }

        private void finish() {
            Map<Integer, long[]> sums = new HashMap<>();
            for (int i = 0; i < positions.size(); i++) {
                BlockPos pos = positions.get(i);
                long[] sum = sums.computeIfAbsent(root(i), _ -> new long[4]);
                sum[0] += pos.getX(); sum[1] += pos.getY(); sum[2] += pos.getZ(); sum[3]++;
            }
            List<Group> found = new ArrayList<>();
            for (long[] sum : sums.values()) if (sum[3] >= minimum) {
                found.add(new Group(sum[0] / (double) sum[3] + 0.5, sum[1] / (double) sum[3] + 0.5,
                    sum[2] / (double) sum[3] + 0.5, (int) sum[3]));
            }
            found.sort(Comparator.comparingInt(Group::blocks).reversed().thenComparingDouble(Group::x)
                .thenComparingDouble(Group::y).thenComparingDouble(Group::z));
            result = List.copyOf(found);
        }
    }
}
