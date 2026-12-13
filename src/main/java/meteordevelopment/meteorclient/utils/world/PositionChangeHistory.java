/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.world;

import java.util.ArrayDeque;

/** Tracks applied position displacements using a monotonic clock. */
final class PositionChangeHistory {
    static final long WINDOW_NANOS = 60_000_000_000L;
    private final ArrayDeque<Long> timestamps = new ArrayDeque<>();
    private boolean hasChange;
    private long lastTime;
    private double dx, dy, dz, distance;

    void record(double dx, double dy, double dz, long now) {
        double distance = Math.hypot(Math.hypot(dx, dy), dz);
        if (!Double.isFinite(distance) || distance == 0) return;

        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.distance = distance;
        this.lastTime = now;
        hasChange = true;
        expire(now);
        timestamps.addLast(now);
    }

    Snapshot snapshot(long now) {
        expire(now);
        if (!hasChange) return null;
        return new Snapshot(dx, dy, dz, distance, Math.max(0, now - lastTime) / 1_000_000_000.0, timestamps.size());
    }

    void clear() {
        timestamps.clear();
        hasChange = false;
    }

    private void expire(long now) {
        while (!timestamps.isEmpty() && now - timestamps.peekFirst() >= WINDOW_NANOS) timestamps.removeFirst();
    }

    record Snapshot(double dx, double dy, double dz, double distance, double ageSeconds, int recentCount) {}
}
