/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.world;

public class PositionChangeHistoryTest {
    public static void main(String[] args) {
        PositionChangeHistory history = new PositionChangeHistory();
        check(history.snapshot(0) == null, "No change initially");
        history.record(0, 0, 0, 1);
        history.record(Double.NaN, 0, 0, 2);
        check(history.snapshot(3) == null, "Rotation-only and invalid changes do not count");

        history.record(3, -4, 12, 1_000_000_000L);
        var first = history.snapshot(1_500_000_000L);
        check(first.distance() == 13 && first.dx() == 3 && first.dy() == -4 && first.dz() == 12, "Displacement and magnitude");
        check(first.ageSeconds() == 0.5 && first.recentCount() == 1, "Age and count");
        history.record(-1, 0, 0, 2_000_000_000L);
        check(history.snapshot(60_999_999_999L).recentCount() == 2, "Window includes changes younger than 60 seconds");
        var expired = history.snapshot(61_000_000_000L);
        check(expired.recentCount() == 1 && expired.distance() == 1, "Exact window boundary expires only the oldest change");
        check(history.snapshot(62_000_000_000L).recentCount() == 0, "Latest displacement remains visible after the count expires");
        history.clear();
        check(history.snapshot(62_000_000_001L) == null, "Session reset clears history");
        history.record(0, 0.0001, 0, 63_000_000_000L);
        check(history.snapshot(63_000_000_000L).recentCount() == 1, "Small changes are not limited");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
