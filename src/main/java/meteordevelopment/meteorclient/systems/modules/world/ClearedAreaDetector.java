/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Measures terrain shapes. A match describes geometry, not its origin. */
final class ClearedAreaDetector {
    static final int AIR = 1, WALL = 2, BEDROCK = 4, BUILT = 8, STONE = 16;
    static final int SHAFT_LENGTH = 30;
    private static final int SIDE = 19; // Include the walls of 2×2 shafts anchored at the east/south edge.
    private static final int INNER = 0x1fffe;
    private static final int MIN_FLOOR = 244; // 95% of 256, rounded up.

    private static final int MIN_PATCH_SIDE = 8;
    private static final int CROSS_SIDE = 16 + MIN_PATCH_SIDE - 1;

    enum Surface { Bedrock, Built, Stone }
    record Floor(int y, Surface surface, int cells, int x, int z) {}
    record Shaft(int x, int y, int z, int width, int length) {}
    record Gap(int x, int y, int z, int width, int depth) {}
    record Patch(int x, int y, int z, int width, int depth) {}
    record Result(List<Floor> floors, Shaft shaft, Gap gap, Patch stonePatch) {}
    record LayerKey(int y, Surface surface) {}
    record Group(ChunkPos anchor, LayerKey layer, int members, int cells, BlockPos waypoint) {}
    private record GroupKey(ChunkPos anchor, LayerKey layer) {}

    @FunctionalInterface
    interface Terrain {
        /** Chunk-local X and Z, including -1 through 22 for neighboring checks. Zero means unavailable. */
        int at(int x, int y, int z);
    }

    static final class Scan {
        private final Terrain terrain;
        private final int minY, maxFloorY, lastY, targetY;
        private final boolean checkBedrock, separateTarget;
        private final Layer[] layers = {new Layer(), new Layer(), new Layer()};
        private final int[] narrow = new int[256], wide = new int[256];
        private final List<Floor> floors = new ArrayList<>();
        private int y, offset, layer, completedLayers;
        private Shaft shaft;
        private Gap gap;
        private boolean targetOnly;
        private final boolean validTarget;
        private final int[] crossRows = new int[CROSS_SIDE];
        private boolean crossing, crossDone;
        private int crossOffset;
        private Patch stonePatch;

        Scan(Terrain terrain, int minY, int maxY, int floorLayers, int targetY, boolean checkBedrock) {
            this.terrain = terrain;
            this.minY = minY;
            this.targetY = targetY;
            this.checkBedrock = checkBedrock;
            validTarget = targetY >= minY && targetY <= maxY - 2;
            y = minY;
            maxFloorY = Math.min(maxY - 2, minY + floorLayers - 1);
            lastY = Math.min(maxY, minY + floorLayers - 1 + SHAFT_LENGTH - 1);
            separateTarget = targetY > lastY - 2 && targetY >= minY && targetY <= maxY - 2;
        }

        int step(int budget) {
            int used = 0;
            while (used < budget && !done()) {
                if (crossing) {
                    int plane = crossOffset / (CROSS_SIDE * CROSS_SIDE);
                    int cell = crossOffset % (CROSS_SIDE * CROSS_SIDE);
                    int x = cell % CROSS_SIDE, z = cell / CROSS_SIDE;
                    int flags = terrain.at(x, targetY + plane, z);
                    int bit = 1 << x;
                    if (plane == 0 && (flags & STONE) != 0) crossRows[z] |= bit;
                    else if (plane > 0 && (flags & AIR) == 0) crossRows[z] &= ~bit;
                    used++;
                    if (++crossOffset == 3 * CROSS_SIDE * CROSS_SIDE) {
                        stonePatch = findCrossingPatch();
                        crossDone = true;
                    }
                    continue;
                }
                Layer current = layers[layer];
                int x = offset % SIDE, z = offset / SIDE;
                int flags = terrain.at(x - 1, y, z - 1);
                int bit = 1 << x;
                if ((flags & AIR) != 0) current.air[z] |= bit;
                if ((flags & WALL) != 0) current.wall[z] |= bit;
                if ((flags & BEDROCK) != 0) current.bedrock[z] |= bit;
                if ((flags & BUILT) != 0) current.built[z] |= bit;
                if ((flags & STONE) != 0) current.stone[z] |= bit;
                used++;
                if (++offset != SIDE * SIDE) continue;

                if (!targetOnly) {
                    inspectShafts(current);
                    if (checkBedrock && y == minY) gap = inspectGap(current);
                }
                if (++completedLayers >= 3) {
                    Layer below = layers[(layer + 1) % 3], middle = layers[(layer + 2) % 3];
                    if (!targetOnly && y - 2 <= maxFloorY) {
                        inspectFloor(below.bedrock, middle, current, Surface.Bedrock);
                        inspectFloor(below.built, middle, current, Surface.Built);
                    }
                    if (y - 2 == targetY && !inspectFloor(below.stone, middle, current, Surface.Stone)) {
                        stonePatch = inspectStonePatch(below, middle, current);
                    }
                }
                offset = 0;
                y++;
                layer = (layer + 1) % 3;
                layers[layer].clear();
                if (!targetOnly && y > lastY && separateTarget) {
                    targetOnly = true;
                    y = targetY;
                    completedLayers = 0;
                    for (Layer l : layers) l.clear();
                }
                if (mainDone() && validTarget && stonePatch == null
                    && floors.stream().noneMatch(floor -> floor.surface() == Surface.Stone)) crossing = true;
            }
            return used;
        }

        private boolean mainDone() { return y > (targetOnly ? targetY + 2 : lastY); }

        boolean done() {
            if (crossing) return crossDone;
            return mainDone() && (!validTarget || stonePatch != null
                || floors.stream().anyMatch(floor -> floor.surface() == Surface.Stone));
        }
        Result result() { return new Result(List.copyOf(floors), shaft, gap, stonePatch); }

        private Patch findCrossingPatch() {
            int full = (1 << MIN_PATCH_SIDE) - 1;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (x + MIN_PATCH_SIDE <= 16 && z + MIN_PATCH_SIDE <= 16) continue;
                    int mask = full << x;
                    boolean matches = true;
                    for (int row = z; row < z + MIN_PATCH_SIDE; row++) {
                        if ((crossRows[row] & mask) != mask) { matches = false; break; }
                    }
                    if (matches) return new Patch(x, targetY, z, MIN_PATCH_SIDE, MIN_PATCH_SIDE);
                }
            }
            return null;
        }

        private Gap inspectGap(Layer l) {
            int left = 17, right = 0, front = 17, back = 0, airCount = 0, bedrockCount = 0;
            for (int z = 1; z <= 16; z++) {
                int air = l.air[z] & INNER;
                bedrockCount += Integer.bitCount(l.bedrock[z] & INNER);
                if (air == 0) continue;
                left = Math.min(left, Integer.numberOfTrailingZeros(air));
                right = Math.max(right, 31 - Integer.numberOfLeadingZeros(air));
                front = Math.min(front, z);
                back = z;
                airCount += Integer.bitCount(air);
            }
            int width = right - left + 1, depth = back - front + 1;
            if (bedrockCount < 192 || width < 2 || depth < 2 || airCount != width * depth) return null;

            int rim = (1 << (right + 2)) - (1 << (left - 1));
            if ((l.bedrock[front - 1] & rim) != rim || (l.bedrock[back + 1] & rim) != rim) return null;
            int sides = (1 << (left - 1)) | (1 << (right + 1));
            for (int z = front; z <= back; z++) if ((l.bedrock[z] & sides) != sides) return null;
            return new Gap(left - 1, minY, front - 1, width, depth);
        }

        private boolean inspectFloor(int[] material, Layer middle, Layer top, Surface surface) {
            int count = 0, closest = Integer.MAX_VALUE, bestX = 0, bestZ = 0;
            int corners = 0;
            for (int z = 1; z <= 16; z++) {
                int open = material[z] & middle.air[z] & top.air[z] & INNER;
                count += Integer.bitCount(open);
                if (z <= 2 || z >= 15) {
                    int shift = z <= 2 ? 0 : 2;
                    if ((open & (3 << 1)) != 0) corners |= 1 << shift;
                    if ((open & (3 << 15)) != 0) corners |= 2 << shift;
                }
                for (int xs = open; xs != 0; xs &= xs - 1) {
                    int x = Integer.numberOfTrailingZeros(xs);
                    int dx = x - 8, dz = z - 8;
                    int distance = dx * dx + dz * dz;
                    if (distance < closest) { closest = distance; bestX = x - 1; bestZ = z - 1; }
                }
            }
            if (count < MIN_FLOOR || corners != 15) return false;
            floors.add(new Floor(y - 2, surface, count, bestX, bestZ));
            return true;
        }

        private Patch inspectStonePatch(Layer floor, Layer middle, Layer top) {
            Patch best = null;
            int bestArea = 0;
            for (int front = 1; front <= 17 - MIN_PATCH_SIDE; front++) {
                int columns = INNER;
                for (int back = front; back <= 16; back++) {
                    // The intersection contains only columns that match across every row.
                    columns &= floor.stone[back] & middle.air[back] & top.air[back];
                    if (Integer.bitCount(columns) < MIN_PATCH_SIDE) break;
                    int depth = back - front + 1;
                    if (depth < MIN_PATCH_SIDE) continue;
                    for (int runs = columns; runs != 0; ) {
                        int left = Integer.numberOfTrailingZeros(runs);
                        int width = Integer.numberOfTrailingZeros(~(runs >>> left));
                        runs &= ~(((1 << width) - 1) << left);
                        int area = width * depth;
                        if (width < MIN_PATCH_SIDE || area <= bestArea) continue;
                        best = new Patch(left - 1, y - 2, front - 1, width, depth);
                        bestArea = area;
                    }
                }
            }
            return best;
        }

        private void inspectShafts(Layer l) {
            for (int z = 1; z <= 16; z++) {
                int air = l.air[z], wall = l.wall[z];
                int one = air & (wall << 1) & (wall >>> 1) & l.wall[z - 1] & l.wall[z + 1];
                int southAir = l.air[z + 1], southWall = l.wall[z + 1];
                int two = air & (air >>> 1) & southAir & (southAir >>> 1)
                    & (wall << 1) & (wall >>> 2) & (southWall << 1) & (southWall >>> 2)
                    & l.wall[z - 1] & (l.wall[z - 1] >>> 1) & l.wall[z + 2] & (l.wall[z + 2] >>> 1);
                for (int x = 1; x <= 16; x++) {
                    int index = (z - 1) * 16 + x - 1, bit = 1 << x;
                    narrow[index] = (one & bit) != 0 ? narrow[index] + 1 : 0;
                    wide[index] = (two & bit) != 0 ? wide[index] + 1 : 0;
                    retainShaft(x - 1, z - 1, 1, narrow[index]);
                    retainShaft(x - 1, z - 1, 2, wide[index]);
                }
            }
        }

        private void retainShaft(int x, int z, int width, int length) {
            if (length < SHAFT_LENGTH || shaft != null && (length < shaft.length() || length == shaft.length() && width <= shaft.width())) return;
            shaft = new Shaft(x, y - length + 1, z, width, length);
        }
    }

    private static final class Layer {
        final int[] air = new int[SIDE], wall = new int[SIDE], bedrock = new int[SIDE], built = new int[SIDE], stone = new int[SIDE];
        void clear() {
            java.util.Arrays.fill(air, 0);
            java.util.Arrays.fill(wall, 0);
            java.util.Arrays.fill(bedrock, 0);
            java.util.Arrays.fill(built, 0);
            java.util.Arrays.fill(stone, 0);
        }
    }

    static List<Group> groups(Map<ChunkPos, Result> results) {
        Map<ChunkPos, Map<LayerKey, Floor>> floors = new HashMap<>();
        Set<GroupKey> candidates = new HashSet<>();
        results.forEach((pos, result) -> {
            if (result.floors().isEmpty()) return;
            var layers = floors.computeIfAbsent(pos, _ -> new HashMap<>());
            for (Floor floor : result.floors()) {
                var key = new LayerKey(floor.y(), floor.surface());
                layers.put(key, floor);
                for (int dz = -1; dz <= 0; dz++) for (int dx = -1; dx <= 0; dx++) {
                    candidates.add(new GroupKey(new ChunkPos(pos.x() + dx, pos.z() + dz), key));
                }
            }
        });
        List<Group> groups = new ArrayList<>();
        for (GroupKey key : candidates) {
            int count = 0, cells = 0, closest = Integer.MAX_VALUE;
            BlockPos waypoint = null;
            for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++) {
                ChunkPos pos = new ChunkPos(key.anchor().x() + dx, key.anchor().z() + dz);
                var layers = floors.get(pos);
                Floor floor = layers == null ? null : layers.get(key.layer());
                if (floor == null) continue;
                count++;
                cells += floor.cells();
                int x = dx * 16 + floor.x() - 16, z = dz * 16 + floor.z() - 16;
                int distance = x * x + z * z;
                if (distance < closest) { closest = distance; waypoint = position(pos, floor); }
            }
            if (count >= 3) groups.add(new Group(key.anchor(), key.layer(), count, cells, waypoint));
        }
        return groups;
    }

    static BlockPos position(ChunkPos pos, Floor floor) {
        return new BlockPos(pos.getMinBlockX() + floor.x(), floor.y() + 1, pos.getMinBlockZ() + floor.z());
    }

    private ClearedAreaDetector() {}
}
