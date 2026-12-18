/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayDeque;
import java.util.Collection;

final class ServerSignalBuffer {
    private static final int MAX_SIGNALS = 128;
    private final ArrayDeque<Signal> signals = new ArrayDeque<>();
    private final int capacity;
    private final boolean latestPerPosition;

    ServerSignalBuffer() {
        this(MAX_SIGNALS);
    }

    ServerSignalBuffer(int capacity) {
        this(capacity, false);
    }

    static ServerSignalBuffer latestPerPosition(int capacity) {
        return new ServerSignalBuffer(capacity, true);
    }

    private ServerSignalBuffer(int capacity, boolean latestPerPosition) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
        this.latestPerPosition = latestPerPosition;
    }

    // The caller supplies monotonic timestamps; refreshing a marker moves it to the end.
    void add(String label, double x, double y, double z, long now) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;

        signals.removeIf(signal -> signal.x == x && signal.y == y && signal.z == z && (latestPerPosition || signal.label.equals(label)));
        if (signals.size() == capacity) signals.removeFirst();
        signals.addLast(new Signal(label, x, y, z, now));
    }

    void removeAt(double x, double y, double z) {
        signals.removeIf(signal -> signal.x == x && signal.y == y && signal.z == z);
    }

    void expire(long now, long lifetime) {
        while (!signals.isEmpty() && now - signals.getFirst().created >= lifetime) signals.removeFirst();
    }

    void clear() {
        signals.clear();
    }

    Collection<Signal> signals() {
        return signals;
    }

    record Signal(String label, double x, double y, double z, long created) {}
}
