/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Keeps the nearest bearing per direction, then folds together arrows too close to draw. */
final class HorizonSectors<T> {
    static final int SECTORS = 12;
    private final List<Marker<T>> slots = new ArrayList<>(SECTORS);
    private final int[] counts = new int[SECTORS];
    private final List<Marker<T>> ordered = new ArrayList<>(SECTORS);
    private final List<Group<T>> visible = new ArrayList<>(SECTORS);

    record Marker<T>(T value, UUID id, double distance, double dy, double x, double y, double vx, double vy, int sector) {}
    record Group<T>(Marker<T> marker, int count) {}

    HorizonSectors() {
        for (int i = 0; i < SECTORS; i++) slots.add(null);
    }

    void clear() {
        for (int i = 0; i < SECTORS; i++) {
            slots.set(i, null);
            counts[i] = 0;
        }
        ordered.clear();
        visible.clear();
    }

    void offer(T value, UUID id, double distance, double dy, double x, double y, double vx, double vy) {
        if (!(distance > 0) || !Double.isFinite(distance) || !Double.isFinite(dy)
            || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(vx) || !Double.isFinite(vy)
            || (vx == 0 && vy == 0)) return;
        // Offset half a sector so west/east/north/south bearings stay together across an axis.
        int sector = Math.floorMod((int) Math.floor(Math.atan2(vy, vx) * SECTORS / (2 * Math.PI) + 0.5), SECTORS);
        counts[sector]++;
        Marker<T> previous = slots.get(sector);
        if (previous == null || distance < previous.distance || (distance == previous.distance && id.compareTo(previous.id) < 0)) {
            slots.set(sector, new Marker<>(value, id, distance, dy, x, y, vx, vy, sector));
        }
    }

    List<Group<T>> visible(int limit, double spacing) {
        visible.clear();
        ordered.clear();
        for (Marker<T> slot : slots) if (slot != null) ordered.add(slot);
        ordered.sort(Comparator.<Marker<T>>comparingDouble(Marker::distance).thenComparing(Marker::id));
        double spacingSquared = spacing * spacing;
        for (Marker<T> marker : ordered) {
            int count = counts[marker.sector];
            int mergeIndex = -1;
            double nearest = spacingSquared;
            for (int i = 0; i < visible.size(); i++) {
                Marker<T> existing = visible.get(i).marker;
                double dx = existing.x - marker.x, dy = existing.y - marker.y;
                double dist = dx * dx + dy * dy;
                if (dist < nearest) {
                    nearest = dist;
                    mergeIndex = i;
                }
            }
            if (mergeIndex >= 0) {
                Group<T> existing = visible.get(mergeIndex);
                visible.set(mergeIndex, new Group<>(existing.marker, existing.count + count));
            } else if (visible.size() < limit) {
                visible.add(new Group<>(marker, count));
            }
        }
        return visible;
    }
}
