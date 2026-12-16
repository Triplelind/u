package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static meteordevelopment.meteorclient.systems.modules.world.ClearedAreaDetector.*;

public final class ClearedAreaDetectorTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        check(ClearedAreas.classify(Blocks.CAVE_AIR.defaultBlockState()) == AIR, "cave air");
        check(ClearedAreas.classify(Blocks.WATER.defaultBlockState()) == 0, "water is neither a wall nor air");
        check(ClearedAreas.classify(Blocks.DEEPSLATE.defaultBlockState()) == (WALL | STONE), "natural deepslate is target stone, not a built floor");
        check(ClearedAreas.classify(Blocks.POLISHED_DEEPSLATE.defaultBlockState()) == (WALL | BUILT), "modern floor material");
        check(ClearedAreas.classify(Blocks.BEDROCK.defaultBlockState()) == (WALL | BEDROCK), "bedrock marker");
        floors();
        targetStone();
        smallerStonePatches();
        crossingPatches();
        queuedDetectorInvalidation();
        bedrockGaps();
        shafts();
        groups();
    }

    private static void floors() {
        int y = -64;
        Terrain buried = (x, by, z) -> by == y ? WALL | BEDROCK : WALL;
        check(scan(buried, y, 80, 20).floors().isEmpty(), "ordinary buried bedrock sheet");
        Terrain uncovered = (x, by, z) -> by == y ? WALL | BEDROCK : AIR;
        check(scan(uncovered, y, 80, 1).floors().equals(List.of(new Floor(y, Surface.Bedrock, 256, 7, 7))), "exposed lowest layer with headroom");
        Terrain uniformStone = (x, by, z) -> by == y ? WALL : AIR;
        check(scan(uniformStone, y, 80, 20).floors().isEmpty(), "flat natural stone");
        Terrain submerged = (x, by, z) -> by == y ? WALL | BUILT : 0;
        check(scan(submerged, y, 80, 20).floors().isEmpty(), "water/missing blocks above the floor");
        Terrain outerCornerMissing = (x, by, z) -> by == y && !(x <= 1 && z <= 1) ? WALL | BUILT : AIR;
        check(scan(outerCornerMissing, y, 80, 20).floors().isEmpty(), "a completely missing corner must not pass as rectangular");
        for (int missing : new int[] {12, 13}) {
            Terrain imperfect = (x, by, z) -> by == y + 4 && !(z == 6 && x >= 1 && x <= missing) ? WALL | BUILT : AIR;
            var floors = scan(imperfect, y, 80, 5).floors();
            check(floors.size() == (missing == 12 ? 1 : 0), "244/256 coverage threshold");
            if (!floors.isEmpty()) check(floors.getFirst().y() == -60 && floors.getFirst().cells() == 244, "actual negative elevation and sample count");
            check(scan(imperfect, y, 80, 4).floors().isEmpty(), "configured last floor excluded");
        }
        check(scan(uncovered, y, y + 1, 20).floors().isEmpty(), "build ceiling cannot supply headroom");
    }

    private static void targetStone() {
        for (int stoneY : new int[] {4, 5, 6}) {
            Terrain exposed = (x, y, z) -> y == stoneY ? WALL | STONE : AIR;
            for (int layers : new int[] {1, 80}) {
                var floors = scan(exposed, -64, 80, layers).floors();
                check(floors.size() == (stoneY == 5 ? 1 : 0), "only exact Y=5 counts, even outside the main scan");
                if (stoneY == 5) check(floors.getFirst().equals(new Floor(5, Surface.Stone, 256, 7, 7)), "stone clue reports actual floor Y");
            }
        }
        check(scan((x, y, z) -> y == 5 ? WALL | STONE : WALL, -64, 80, 80).floors().isEmpty(),
            "buried stone at the target level does not count");
        check(scan((x, y, z) -> y == 5 ? WALL | STONE : AIR, -64, 6, 80).floors().isEmpty(),
            "the target plane still needs two valid headroom layers");
    }

    private static void smallerStonePatches() {
        Terrain offset = (x, y, z) -> {
            boolean inside = x >= 7 && x <= 22 && z >= 3 && z <= 12;
            return inside && y > 5 ? AIR : inside && y == 5 ? WALL | STONE : WALL;
        };
        var left = scan(offset, -64, 80, 1);
        var right = scan((x, y, z) -> offset.at(x + 16, y, z), -64, 80, 80);
        check(left.floors().isEmpty() && left.stonePatch().equals(new Patch(7, 5, 3, 9, 10)),
            "find the smaller footprint on the first side of a chunk boundary");
        check(right.floors().isEmpty() && right.stonePatch() == null, "a strip narrower than eight is insufficient");
        check(scan((x, y, z) -> x == 11 && y == 7 ? WALL : offset.at(x, y, z),
            -64, 80, 80).stonePatch().equals(new Patch(12, 5, 3, 8, 8)),
            "an obstruction does not hide a separate unobstructed crossing area");
        var rightShifted = scan((x, y, z) -> offset.at(x + 15, y, z), -64, 80, 80);
        check(rightShifted.stonePatch().equals(new Patch(0, 5, 3, 8, 10)), "keep matching cells at the west edge");
        check(scan((x, y, z) -> (x == 11 || x == 18) && y == 7 ? WALL : offset.at(x, y, z),
            -64, 80, 80).stonePatch() == null, "headroom obstruction splits the rectangle");
        check(scan((x, y, z) -> (x == 11 || x == 18) && y == 7 ? 0 : offset.at(x, y, z),
            -64, 80, 80).stonePatch() == null, "unknown headroom cannot connect patches");
        check(scan((x, y, z) -> offset.at(x, y + 1, z), -64, 80, 80).stonePatch() == null,
            "small floor at the wrong Y stays hidden");
        check(scan((x, y, z) -> y == 5 ? WALL | STONE : AIR, -64, 80, 80).stonePatch() == null,
            "a full floor does not get a duplicate patch marker");
    }

    private static void crossingPatches() {
        Terrain corner = (x, y, z) -> {
            boolean inside = x >= 12 && x < 20 && z >= 12 && z < 20;
            return inside && y == 5 ? WALL | STONE : inside && y > 5 ? AIR : WALL;
        };
        check(scan(corner, -64, 80, 1).stonePatch().equals(new Patch(12, 5, 12, 8, 8)),
            "detect an 8x8 floor divided between four chunks");
        check(scan(corner, -64, 80, 80).stonePatch().equals(new Patch(12, 5, 12, 8, 8)),
            "target plane works inside the main vertical scan");
        check(scan((x, y, z) -> x >= 16 ? 0 : corner.at(x, y, z), -64, 80, 1).stonePatch() == null,
            "an unavailable neighboring chunk is not treated as floor or air");
        check(scan((x, y, z) -> x == 18 && z == 17 && y == 7 ? WALL : corner.at(x, y, z),
            -64, 80, 1).stonePatch() == null, "cross-boundary headroom obstruction");
        check(scan((x, y, z) -> corner.at(x, y + 1, z), -64, 80, 1).stonePatch() == null,
            "do not report a crossing patch at a different Y");
        for (int y : new int[]{5, 6, 7}) {
            check(ClearedAreas.minNeighborOffset(6, y, 5) == -1, "edge changes invalidate west/north owner");
            check(ClearedAreas.minNeighborOffset(7, y, 5) == 0, "outside the crossing apron");
        }
        check(ClearedAreas.minNeighborOffset(6, 8, 5) == 0, "unrelated layers keep the smaller shaft apron");
    }

    private static void queuedDetectorInvalidation() {
        boolean[] present = {true};
        var scans = new ChunkScanQueue<Integer, DetectorWork>(256);
        var results = new HashMap<Integer, Result>();
        scans.schedule(0);
        scans.schedule(1);
        var create = (java.util.function.Function<Integer, DetectorWork>) key -> new DetectorWork((x, y, z) -> {
            boolean floor = key == 1 || present[0];
            if (y == 5 && floor) return WALL | STONE;
            return y > 5 ? AIR : WALL;
        });
        // Both detectors have started reading the stone plane before the first one changes.
        scans.run(900, create, (key, work) -> results.put(key, work.detector.result()));
        present[0] = false;
        scans.invalidate(0);
        while (scans.size() > 0) {
            int used = scans.run(8192, create, (key, work) -> results.put(key, work.detector.result()));
            check(used > 0 && used <= 8192, "detector work stays within queue budget");
        }
        check(results.get(0).floors().isEmpty() && results.get(0).stonePatch() == null,
            "an invalidated partial scan does not report the removed floor");
        check(results.get(1).floors().size() == 1 && results.get(1).floors().getFirst().y() == 5,
            "unchanged queued chunk still reports its confirmed floor");
    }

    private static final class DetectorWork implements ChunkScanQueue.Work {
        final Scan detector;
        DetectorWork(Terrain terrain) { detector = new Scan(terrain, 5, 45, 1, 5, false); }
        @Override public int step(int budget) { return detector.step(budget); }
        @Override public boolean done() { return detector.done(); }
    }

    private static void bedrockGaps() {
        int bottom = -64;
        Terrain rectangle = (x, y, z) -> y != bottom ? WALL
            : x >= 4 && x < 7 && z >= 6 && z < 8 ? AIR : WALL | BEDROCK;
        check(new Gap(4, bottom, 6, 3, 2).equals(scan(rectangle, bottom, 30, 3).gap()),
            "rectangular gap is detected at the dimension bottom");
        check(scan((x, y, z) -> y == bottom && x == 4 && z == 6 ? WALL : rectangle.at(x, y, z),
            bottom, 30, 3).gap() == null, "irregular gap is rejected");
        check(scan((x, y, z) -> y == bottom && x == 3 && z == 6 ? 0 : rectangle.at(x, y, z),
            bottom, 30, 3).gap() == null, "unavailable rim cannot establish a bedrock pattern");
        check(scan((x, y, z) -> rectangle.at(x, y - 1, z), bottom, 30, 3).gap() == null,
            "a gap in a higher, naturally uneven layer does not count");
        check(scan((x, y, z) -> y == bottom ? AIR : WALL, bottom, 30, 3).gap() == null,
            "a missing layer is not a local pattern");
    }

    private static void shafts() {
        int min = -64;
        Terrain shaft = (x, y, z) -> x == 4 && z == 5 && y >= -40 && y < -10 ? AIR : WALL;
        check(scan(shaft, min, 40, 25).shaft().equals(new Shaft(4, -40, 5, 1, 30)), "find shaft starting well above bottom at the last configured Y");
        check(scan(shaft, min, 40, 24).shaft() == null, "shaft starting above configured height is ignored");
        Terrain broken = (x, y, z) -> x == 4 && z == 5 && y >= -40 && y < -10 && y != -25 ? AIR : WALL;
        check(scan(broken, min, 40, 30).shaft() == null, "cannot join separate air runs");
        Terrain canyon = (x, y, z) -> x >= 4 && x < 8 && z >= 4 && z < 8 ? AIR : WALL;
        check(scan(canyon, min, 40, 25).shaft() == null, "a large opening is not an enclosed shaft");
        Terrain crossBoundary = (x, y, z) -> x >= 15 && x <= 16 && z >= 15 && z <= 16 && y < min + 30 ? AIR : WALL;
        check(scan(crossBoundary, min, 40, 25).shaft().equals(new Shaft(15, min, 15, 2, 30)), "2×2 crosses both chunk boundaries");
        var unavailable = scan((x, y, z) -> x >= 16 || z >= 16 ? 0 : crossBoundary.at(x, y, z), min, 40, 25);
        check(unavailable.shaft() == null, "missing neighbor data cannot prove a wall");
    }

    private static void groups() {
        var matching = new Result(List.of(new Floor(-50, Surface.Built, 250, 7, 7)), null, null, null);
        var wrongY = new Result(List.of(new Floor(-49, Surface.Built, 256, 7, 7)), null, null, null);
        var wrongMaterial = new Result(List.of(new Floor(-50, Surface.Bedrock, 256, 7, 7)), null, null, null);
        var anchor = new ChunkPos(-3, -6);
        ChunkPos[] cells = {anchor, new ChunkPos(-2, -6), new ChunkPos(-3, -5), new ChunkPos(-2, -5)};
        for (int absent = 0; absent < 4; absent++) {
            Map<ChunkPos, Result> map = new HashMap<>();
            for (int i = 3; i >= 0; i--) if (i != absent) map.put(cells[i], matching);
            var groups = ClearedAreaDetector.groups(map);
            check(groups.size() == 1 && groups.getFirst().anchor().equals(anchor), "each missing corner still yields one canonical group");
            var group = groups.getFirst();
            check(group.members() == 3 && group.cells() == 750 && group.waypoint().getY() == -49, "evidence and actual waypoint elevation");
            BlockPos marker = group.waypoint();
            check(map.containsKey(new ChunkPos(marker.getX() >> 4, marker.getZ() >> 4)), "waypoint on matched floor");
            map.put(cells[absent], wrongY);
            check(ClearedAreaDetector.groups(map).getFirst().members() == 3, "other heights do not join");
            map.put(cells[absent], wrongMaterial);
            check(ClearedAreaDetector.groups(map).getFirst().members() == 3, "other materials do not join");
            map.put(cells[absent], matching);
            check(ClearedAreaDetector.groups(map).getFirst().members() == 4, "late chunk upgrades in place");
            map.remove(cells[0]); map.remove(cells[1]);
            check(ClearedAreaDetector.groups(map).isEmpty(), "dropping below three invalidates the group");
        }
    }

    private static Result scan(Terrain terrain, int min, int max, int layers) {
        int[] reads = {0};
        var scan = new Scan((x, y, z) -> {
            check(y >= min && y <= max, "never read outside dimension bounds");
            reads[0]++;
            return terrain.at(x, y, z);
        }, min, max, layers, 5, true);
        while (!scan.done()) {
            reads[0] = 0;
            int used = scan.step(257);
            check(used == reads[0] && used > 0 && used <= 257, "incremental scanner obeys tick budget across layer boundaries");
        }
        return scan.result();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
