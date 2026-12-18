/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.movement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Incremental A* for grounded cardinal movement without breaking or placing blocks. */
final class WalkingRoute {
    enum Cell { OPEN, SUPPORT, BLOCKED, UNKNOWN }
    record Step(int x, int y, int z) {
        Step offset(int dx, int dy, int dz) { return new Step(x + dx, y + dy, z + dz); }
    }
    record Result(List<Step> steps, boolean destination, boolean budgetReached) {}
    @FunctionalInterface
    interface Terrain { Cell cell(Step at); }

    private record Entry(Step step, Entry previous, int cost, int remaining, int sequence) {}
    private static final int[][] DIRECTIONS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    private static final int[] HEIGHTS = {0, 1, -1};
    private final PriorityQueue<Entry> open = new PriorityQueue<>(Comparator
        .comparingInt((Entry e) -> e.cost + e.remaining * 10)
        .thenComparingInt(Entry::remaining).thenComparingInt(Entry::sequence));
    private final Map<Step, Integer> costs = new HashMap<>();
    private final Map<Step, Boolean> stands = new HashMap<>();
    private final Step start, goal;
    private final Terrain terrain;
    private final int range, limit, tolerance;
    private int work, sequence;
    private Entry best;
    private Result result;

    WalkingRoute(Step start, Step goal, Terrain source, int range, int limit) {
        this.start = start;
        this.goal = goal;
        // A search sees each cell once. The movement controller separately rechecks live terrain.
        Map<Step, Cell> observations = new HashMap<>();
        terrain = p -> observations.computeIfAbsent(p, source::cell);
        this.range = range;
        this.limit = limit;
        // Only use a neighboring position when received terrain proves the goal cannot
        // be occupied. Unknown or unloaded blocks cannot establish arrival.
        tolerance = inRange(goal) && knownUnstandable(goal) ? 1 : 0;
        best = new Entry(start, null, 0, remaining(start), sequence++);
        if (canStand(start)) {
            open.add(best);
            costs.put(start, 0);
        }
    }

    // One position may occur in the queue more than once. Charge stale entries to both budgets.
    Result advance(int allowance) {
        if (result != null) return result;
        while (allowance-- > 0 && work < limit && !open.isEmpty()) {
            work++;
            Entry entry = open.remove();
            if (entry.cost != costs.get(entry.step)) continue;
            if (entry.remaining == 0) return finish(entry, true, false);
            if (entry.remaining < best.remaining || (entry.remaining == best.remaining && entry.cost < best.cost)) best = entry;
            for (int[] direction : DIRECTIONS) for (int dy : HEIGHTS) {
                Step to = entry.step.offset(direction[0], dy, direction[1]);
                int cost = entry.cost + (dy == 0 ? 10 : 14);
                if (!inRange(to) || cost >= costs.getOrDefault(to, Integer.MAX_VALUE) || !canPlan(entry.step, to)) continue;
                costs.put(to, cost);
                open.add(new Entry(to, entry, cost, remaining(to), sequence++));
            }
        }
        if (!open.isEmpty() && work < limit) return null;
        // A distant destination may need several legs. Each accepted leg makes real progress.
        boolean capped = !open.isEmpty();
        if (!inRange(goal) && remaining(start) - best.remaining >= 2) return finish(best, false, capped);
        return finish(null, false, capped);
    }

    static boolean standable(Terrain terrain, Step at) {
        return terrain.cell(at) == Cell.OPEN && terrain.cell(at.offset(0, 1, 0)) == Cell.OPEN
            && terrain.cell(at.offset(0, -1, 0)) == Cell.SUPPORT;
    }

    private boolean canStand(Step at) {
        return stands.computeIfAbsent(at, step -> standable(terrain, step));
    }

    private boolean knownUnstandable(Step at) {
        Cell feet = terrain.cell(at);
        Cell head = terrain.cell(at.offset(0, 1, 0));
        Cell floor = terrain.cell(at.offset(0, -1, 0));
        return feet == Cell.SUPPORT || feet == Cell.BLOCKED || head == Cell.SUPPORT || head == Cell.BLOCKED
            || floor == Cell.OPEN || floor == Cell.BLOCKED;
    }

    private boolean canPlan(Step from, Step to) {
        if (!canStand(to)) return false;
        int dy = to.y - from.y;
        // The current node was admitted only after its own standability check.
        if (dy > 0) return terrain.cell(from.offset(0, 2, 0)) == Cell.OPEN;
        if (dy < 0) return terrain.cell(to.offset(0, 2, 0)) == Cell.OPEN;
        return true;
    }

    static boolean canStep(Terrain terrain, Step from, Step to) {
        int dy = to.y - from.y;
        if (Math.abs(dy) > 1 || Math.abs(to.x - from.x) + Math.abs(to.z - from.z) != 1
            || !standable(terrain, from) || !standable(terrain, to)) return false;
        // The lower column also needs space for the body while crossing the raised edge.
        if (dy > 0) return terrain.cell(from.offset(0, 2, 0)) == Cell.OPEN;
        if (dy < 0) return terrain.cell(to.offset(0, 2, 0)) == Cell.OPEN;
        return true;
    }

    static boolean continuesStraight(Step from, Step to, Step after) {
        return from.y == to.y && to.y == after.y && to.x - from.x == after.x - to.x && to.z - from.z == after.z - to.z;
    }

    private int remaining(Step step) {
        // The neighbor fallback still requires the waypoint's floor height.
        // Each move changes horizontal and vertical distance by at most one apiece.
        return Math.max(Math.abs(step.x - goal.x) + Math.abs(step.z - goal.z) - tolerance, Math.abs(step.y - goal.y));
    }

    private boolean inRange(Step p) {
        return Math.abs(p.x - start.x) <= range && Math.abs(p.z - start.z) <= range && Math.abs(p.y - start.y) <= range;
    }

    private Result finish(Entry end, boolean destination, boolean capped) {
        List<Step> steps = new ArrayList<>();
        for (Entry e = end; e != null; e = e.previous) steps.add(e.step);
        Collections.reverse(steps);
        return result = new Result(List.copyOf(steps), destination, capped);
    }
}
