/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bounded, observed positions for entities currently tracked by the client. */
final class ESPMotionHistory {
    static final int MAX_ENTITIES = 128;
    private static final int MAX_POINTS = 120;
    private static final double MIN_DISTANCE_SQUARED = 0.08 * 0.08;
    private static final double MAX_STEP_SQUARED = 8 * 8;
    private static final long MAX_CORRECTION_WAIT_NANOS = 1_000_000_000L;
    private static final double CORRECTION_END_DISTANCE_SQUARED = 0.5 * 0.5;

    record Point(double x, double y, double z, long time) {}

    private static final class Track {
        final ArrayDeque<Point> points = new ArrayDeque<>();
        long seenUpdate;
        double x, y, z;
        boolean observed;
        double targetX, targetY, targetZ;
        boolean targetObserved, correcting;
        long correctionStarted;
    }

    private final Map<UUID, Track> tracks = new HashMap<>();
    private long update;
    private long now;
    private long maxAge;

    void beginUpdate(long now, long maxAge) {
        this.now = now;
        this.maxAge = Math.max(0, maxAge);
        update++;
    }

    void observe(UUID id, double x, double y, double z) {
        observe(id, x, y, z, x, y, z, false);
    }

    void observe(UUID id, double x, double y, double z, double targetX, double targetY, double targetZ, boolean interpolating) {
        if (id == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
        Track track = tracks.get(id);
        if (track == null) {
            if (tracks.size() >= MAX_ENTITIES) return;
            track = new Track();
            tracks.put(id, track);
        }
        track.seenUpdate = update;
        while (!track.points.isEmpty() && now - track.points.peekFirst().time() > maxAge) track.points.removeFirst();

        boolean validTarget = Double.isFinite(targetX) && Double.isFinite(targetY) && Double.isFinite(targetZ);
        if (validTarget) {
            if (track.targetObserved && interpolating
                && distanceSquared(track.targetX, track.targetY, track.targetZ, targetX, targetY, targetZ) > MAX_STEP_SQUARED) {
                track.points.clear();
                track.observed = false;
                track.correcting = true;
                track.correctionStarted = now;
            }
            track.targetX = targetX;
            track.targetY = targetY;
            track.targetZ = targetZ;
            track.targetObserved = true;
        } else track.targetObserved = false;
        if (track.correcting) {
            if (validTarget && interpolating && now - track.correctionStarted < MAX_CORRECTION_WAIT_NANOS
                && distanceSquared(x, y, z, targetX, targetY, targetZ) > CORRECTION_END_DISTANCE_SQUARED) return;
            track.correcting = false;
        }

        if (track.observed && distanceSquared(track.x, track.y, track.z, x, y, z) > MAX_STEP_SQUARED) track.points.clear();
        track.x = x;
        track.y = y;
        track.z = z;
        track.observed = true;

        Point last = track.points.peekLast();
        if (last != null && distanceSquared(last.x(), last.y(), last.z(), x, y, z) < MIN_DISTANCE_SQUARED) return;
        track.points.addLast(new Point(x, y, z, now));
        while (track.points.size() > MAX_POINTS) track.points.removeFirst();
    }

    void endUpdate() {
        tracks.values().removeIf(track -> track.seenUpdate != update);
    }

    Iterable<Point> points(UUID id) {
        Track track = tracks.get(id);
        return track == null ? List.of() : track.points;
    }

    boolean contains(UUID id) { return tracks.containsKey(id); }
    void retain(Set<UUID> selected) { tracks.keySet().retainAll(selected); }
    void remove(UUID id) { tracks.remove(id); }
    void clear() { tracks.clear(); }

    static int alpha(int baseAlpha, long pointTime, long now, long maxAge) {
        if (maxAge <= 0) return 0;
        double age = Math.max(0L, now - pointTime) / (double) maxAge;
        return (int) Math.round(Math.max(0, Math.min(255, baseAlpha)) * Math.max(0, 1 - age));
    }

    private static double distanceSquared(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
        return dx * dx + dy * dy + dz * dz;
    }
}
