/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.movement;

import java.util.HashMap;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Random;

import static meteordevelopment.meteorclient.systems.modules.movement.WalkingRoute.Cell.*;

public final class WalkingRouteTest {
    public static void main(String[] args) {
        var start = new WalkingRoute.Step(-3, 64, 0);
        var target = new WalkingRoute.Step(3, 64, 0);
        Fixture corridor = new Fixture();
        for (int x = -3; x <= 3; x++) for (int z = -1; z <= 1; z++) corridor.stand(x, 64, z);
        corridor.put(0, 64, 0, BLOCKED);
        var search = new WalkingRoute(start, target, corridor::get, 8, 256);
        check(search.advance(1) == null, "A search yields after its tick allowance");
        var detour = finish(search, 2);
        check(detour.destination() && detour.steps().size() == 9 && detour.steps().getLast().equals(target),
            "Finds the shortest cardinal detour to an exact walkable target");
        check(detour.equals(finish(new WalkingRoute(start, target, corridor::get, 8, 256), 64)),
            "Tick slicing does not change the result on fixed terrain");
        assertWalkable(detour, corridor);
        corridor.put(3, 64, 0, BLOCKED);
        var neighbor = finish(new WalkingRoute(start, target, corridor::get, 8, 256), 32);
        check(neighbor.destination() && !neighbor.steps().getLast().equals(target), "A waypoint in an obstacle uses a walkable neighbor");
        Fixture unknownDestination = new Fixture();
        unknownDestination.stand(0, 64, 0);
        var unknown = finish(new WalkingRoute(new WalkingRoute.Step(0, 64, 0), new WalkingRoute.Step(1, 64, 0),
            unknownDestination::get, 8, 256), 16);
        check(!unknown.destination() && unknown.steps().isEmpty(), "Unknown destination is not reported as arrival");
        unknownDestination.put(1, 64, 0, OPEN);
        unknownDestination.put(1, 65, 0, OPEN);
        unknown = finish(new WalkingRoute(new WalkingRoute.Step(0, 64, 0), new WalkingRoute.Step(1, 64, 0),
            unknownDestination::get, 8, 256), 16);
        check(!unknown.destination(), "An unknown floor does not imply a blocked target");

        Fixture stairs = new Fixture();
        stairs.stand(0, 64, 0);
        stairs.stand(1, 65, 0);
        var bottom = new WalkingRoute.Step(0, 64, 0);
        var top = new WalkingRoute.Step(1, 65, 0);
        check(!WalkingRoute.canStep(stairs::get, bottom, top), "Unknown headroom prevents a jump");
        stairs.put(0, 66, 0, OPEN);
        check(WalkingRoute.canStep(stairs::get, bottom, top) && WalkingRoute.canStep(stairs::get, top, bottom),
            "Allows one block height changes with verified headroom");
        stairs.put(0, 66, 0, BLOCKED);
        check(!WalkingRoute.canStep(stairs::get, top, bottom), "Rejects dropping into an obstructed opening");

        Fixture stretch = new Fixture();
        for (int x = 0; x <= 10; x++) stretch.stand(x, 64, 0);
        var distant = new WalkingRoute.Step(40, 64, 0);
        var first = finish(new WalkingRoute(bottom, distant, stretch::get, 8, 128), 32);
        check(!first.destination() && first.steps().getLast().x() == 8, "A distant target receives a verified local leg");
        var frontier = finish(new WalkingRoute(first.steps().getLast(), distant, stretch::get, 8, 128), 32);
        check(!frontier.destination() && frontier.steps().getLast().x() == 10, "Leg stops before unknown terrain");
        var blocked = finish(new WalkingRoute(frontier.steps().getLast(), distant, stretch::get, 8, 128), 32);
        check(blocked.steps().isEmpty(), "No progress reports a stop rather than cycling");
        var capped = finish(new WalkingRoute(bottom, distant, stretch::get, 64, 1), 32);
        check(capped.budgetReached() && capped.steps().isEmpty(), "Search respects a finite work cap");
        check(WalkingRoute.continuesStraight(bottom, bottom.offset(1, 0, 0), bottom.offset(2, 0, 0)),
            "A straight level route does not need to brake at each block");
        check(!WalkingRoute.continuesStraight(bottom, bottom.offset(1, 0, 0), bottom.offset(1, 0, 1))
            && !WalkingRoute.continuesStraight(bottom, bottom.offset(1, 0, 0), bottom.offset(2, 1, 0)),
            "Turns and steps end a straight run");
        randomizedReference();
    }

    private static void randomizedReference() {
        Random random = new Random(761);
        int[][] directions = {{1,0},{-1,0},{0,1},{0,-1}};
        for (int seed = 0; seed < 100; seed++) {
            boolean[][] open = new boolean[7][7];
            Fixture fixture = new Fixture();
            for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) {
                open[x][z] = random.nextInt(4) != 0 || (x == 0 && z == 0) || (x == 6 && z == 6);
                if (open[x][z]) fixture.stand(x, 64, z);
                else fixture.put(x, 64, z, BLOCKED);
            }
            int[][] distance = new int[7][7];
            for (var column : distance) java.util.Arrays.fill(column, -1);
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            queue.add(new int[]{0, 0});
            distance[0][0] = 0;
            while (!queue.isEmpty()) {
                int[] node = queue.removeFirst();
                for (int[] d : directions) {
                    int x = node[0] + d[0], z = node[1] + d[1];
                    if (x < 0 || z < 0 || x >= 7 || z >= 7 || !open[x][z] || distance[x][z] >= 0) continue;
                    distance[x][z] = distance[node[0]][node[1]] + 1;
                    queue.addLast(new int[]{x,z});
                }
            }
            var route = finish(new WalkingRoute(new WalkingRoute.Step(0,64,0),
                new WalkingRoute.Step(6,64,6), fixture::get, 8, 1024), 7);
            int expected = distance[6][6];
            check(route.destination() == (expected >= 0), "Reference reachability on seed " + seed);
            if (expected >= 0) {
                check(route.steps().size() == expected + 1, "Reference shortest length on seed " + seed);
                assertWalkable(route, fixture);
            }
        }
    }

    private static WalkingRoute.Result finish(WalkingRoute search, int allowance) {
        for (int i = 0; i < 512; i++) {
            var result = search.advance(allowance);
            if (result != null) return result;
        }
        throw new AssertionError("Search did not finish");
    }

    private static void assertWalkable(WalkingRoute.Result result, Fixture fixture) {
        for (int i = 1; i < result.steps().size(); i++) {
            check(WalkingRoute.canStep(fixture::get, result.steps().get(i - 1), result.steps().get(i)), "Each planned edge can be walked");
        }
    }

    private static final class Fixture {
        private final Map<WalkingRoute.Step, WalkingRoute.Cell> cells = new HashMap<>();
        WalkingRoute.Cell get(WalkingRoute.Step step) { return cells.getOrDefault(step, UNKNOWN); }
        void put(int x, int y, int z, WalkingRoute.Cell c) { cells.put(new WalkingRoute.Step(x, y, z), c); }
        void stand(int x, int y, int z) {
            put(x, y - 1, z, SUPPORT);
            put(x, y, z, OPEN);
            put(x, y + 1, z, OPEN);
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
