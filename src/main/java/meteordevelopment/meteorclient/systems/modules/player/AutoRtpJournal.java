/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** A bounded history for one activation and one world. Positions come from the integrated server. */
final class AutoRtpJournal {
    record Trip(int number, BlockPos origin, BlockPos destination) {
        Trip {
            if (number < 1 || origin == null || destination == null) throw new IllegalArgumentException("Invalid trip");
            origin = origin.immutable();
            destination = destination.immutable();
        }

        double horizontalDistance() {
            double dx = (double) destination.getX() - origin.getX();
            double dz = (double) destination.getZ() - origin.getZ();
            return Math.hypot(dx, dz);
        }
    }

    private final int capacity;
    private final ArrayDeque<Trip> trips = new ArrayDeque<>();

    AutoRtpJournal(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    void add(Trip trip) {
        if (trip == null) throw new IllegalArgumentException("trip is required");
        if (!trips.isEmpty() && trip.number() <= trips.getLast().number()) {
            throw new IllegalArgumentException("trip numbers must increase");
        }
        if (trips.size() == capacity) trips.removeFirst();
        trips.addLast(trip);
    }

    List<Trip> newestFirst() {
        List<Trip> result = new ArrayList<>(trips.size());
        trips.descendingIterator().forEachRemaining(result::add);
        return List.copyOf(result);
    }

    boolean contains(Trip trip) {
        return trips.contains(trip);
    }

    void clear() {
        trips.clear();
    }
}
