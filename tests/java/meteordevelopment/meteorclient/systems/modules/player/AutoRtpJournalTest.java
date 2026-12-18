/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import net.minecraft.core.BlockPos;

import java.util.List;

public final class AutoRtpJournalTest {
    public static void main(String[] args) {
        rejectsInvalidEntries();
        retainsRecentTripsInOrder();
        snapshotsAndPositionsAreImmutable();
        calculatesLongDistanceWithoutOverflow();
        independentSessionsCanBeCleared();
    }

    private static void rejectsInvalidEntries() {
        expectIllegal(() -> new AutoRtpJournal(0));
        expectIllegal(() -> new AutoRtpJournal.Trip(0, BlockPos.ZERO, BlockPos.ZERO));
        expectIllegal(() -> new AutoRtpJournal.Trip(1, null, BlockPos.ZERO));
        expectIllegal(() -> new AutoRtpJournal.Trip(1, BlockPos.ZERO, null));
        AutoRtpJournal journal = new AutoRtpJournal(2);
        expectIllegal(() -> journal.add(null));
        journal.add(trip(2));
        expectIllegal(() -> journal.add(trip(2)));
        expectIllegal(() -> journal.add(trip(1)));
        check(journal.newestFirst().equals(List.of(trip(2))), "invalid add altered journal");
    }

    private static void retainsRecentTripsInOrder() {
        AutoRtpJournal journal = new AutoRtpJournal(3);
        for (int i = 1; i <= 4; i++) journal.add(trip(i));
        check(journal.newestFirst().equals(List.of(trip(4), trip(3), trip(2))), "bounded reverse order");
        check(!journal.contains(trip(1)), "oldest trip was not evicted");
        check(journal.contains(trip(4)), "latest trip missing");
    }

    private static void snapshotsAndPositionsAreImmutable() {
        BlockPos.MutableBlockPos from = new BlockPos.MutableBlockPos(1, 2, 3);
        BlockPos.MutableBlockPos to = new BlockPos.MutableBlockPos(4, 5, 6);
        AutoRtpJournal.Trip trip = new AutoRtpJournal.Trip(1, from, to);
        AutoRtpJournal journal = new AutoRtpJournal(3);
        journal.add(trip);
        List<AutoRtpJournal.Trip> snapshot = journal.newestFirst();
        from.set(20, 30, 40);
        to.set(40, 50, 60);
        check(trip.origin().equals(new BlockPos(1, 2, 3)), "mutable origin escaped");
        check(trip.destination().equals(new BlockPos(4, 5, 6)), "mutable destination escaped");
        try {
            snapshot.clear();
            throw new AssertionError("snapshot is mutable");
        } catch (UnsupportedOperationException expected) {
            // A menu snapshot cannot change the active session's history.
        }
        journal.add(trip(2));
        check(snapshot.size() == 1, "snapshot changed after append");
    }

    private static void calculatesLongDistanceWithoutOverflow() {
        var longTrip = new AutoRtpJournal.Trip(1, new BlockPos(-30_000_000, -64, -30_000_000),
            new BlockPos(30_000_000, 320, 30_000_000));
        double expected = Math.hypot(60_000_000, 60_000_000);
        check(Math.abs(longTrip.horizontalDistance() - expected) < 0.01, "long distance overflow");
        var vertical = new AutoRtpJournal.Trip(2, BlockPos.ZERO, new BlockPos(0, 100, 0));
        check(vertical.horizontalDistance() == 0, "vertical distance included");
    }

    private static void independentSessionsCanBeCleared() {
        AutoRtpJournal first = new AutoRtpJournal(1);
        AutoRtpJournal second = new AutoRtpJournal(1);
        first.add(trip(1));
        second.add(trip(2));
        first.clear();
        check(first.newestFirst().isEmpty(), "clear did not remove entries");
        check(second.contains(trip(2)), "clear changed another session");
        first.add(trip(1));
        check(first.contains(trip(1)), "number could not restart after clear");
    }

    private static AutoRtpJournal.Trip trip(int number) {
        return new AutoRtpJournal.Trip(number, BlockPos.ZERO, new BlockPos(number, 64, -number));
    }

    private static void expectIllegal(Runnable action) {
        try {
            action.run();
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
