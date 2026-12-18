/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.UUID;

public final class ESPProximityWatchTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    public static void main(String[] args) {
        quietBaselineAndTransitions();
        noFalseDepartureOnMissingEntity();
        reloadedIdentityIsRebaselined();
        duplicateAfterDepartureIsIgnored();
        reportExistingAndBoundHistory();
        verticalAndInvalidData();
        duplicatesAndCapacity();
        formatting();
    }

    private static ESP.WatchObservation observation(UUID id, double distance, double height) {
        return observation(id, (int) id.getLeastSignificantBits(), distance, height);
    }

    private static ESP.WatchObservation observation(UUID id, int entityId, double distance, double height) {
        return new ESP.WatchObservation(id, entityId, "Player", "player",
            10, 64, -5, distance * distance, height);
    }

    private static void begin(ESP.WatchTracker tracker, long tick, boolean initial, boolean departures, int limit) {
        tracker.begin(10, 3, 5, initial, departures, limit, tick);
    }

    private static void quietBaselineAndTransitions() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, false, true, 10);
        tracker.observe(observation(A, 9, 0));
        tracker.end();
        check(tracker.count() == 1 && tracker.historySize() == 0, "initial nearby entity is quietly baselined");
        begin(tracker, 2, false, true, 10);
        tracker.observe(observation(A, 12, 0));
        tracker.observe(observation(B, 10, 0));
        tracker.end();
        check(tracker.count() == 2 && tracker.arrivals() == 1, "new arrival is recorded at the boundary");
        check(tracker.latest().transition() == ESP.WatchTransition.Arrived, "arrival transition is labeled");
        begin(tracker, 3, false, true, 10);
        tracker.observe(observation(A, 13, 0));
        tracker.observe(observation(B, 13.01, 0));
        tracker.end();
        check(tracker.count() == 1, "outer edge retains A and releases B");
        check(tracker.latest().transition() == ESP.WatchTransition.Departed, "outside movement is a departure");
        begin(tracker, 4, false, true, 10);
        tracker.observe(observation(A, 10, 0));
        tracker.observe(observation(B, 9, 0));
        tracker.end();
        check(tracker.arrivals() == 1 && tracker.latest().observation().uuid().equals(B), "reentry creates an arrival");
    }

    private static void noFalseDepartureOnMissingEntity() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, true, true, 10);
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        begin(tracker, 2, true, true, 10);
        tracker.end();
        check(tracker.count() == 0, "unobserved entities leave the active set");
        check(tracker.historySize() == 1, "unload does not invent a departure");
        tracker.clear();
        begin(tracker, 3, false, true, 10);
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        check(tracker.historySize() == 0, "reset returns to a quiet baseline");
    }

    private static void reloadedIdentityIsRebaselined() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, false, true, 10);
        tracker.observe(observation(A, 7, 2, 0));
        tracker.end();
        begin(tracker, 2, false, true, 10);
        tracker.observe(observation(A, 8, 20, 0));
        tracker.end();
        check(tracker.count() == 0 && tracker.historySize() == 0,
            "a reloaded entity outside the boundary does not create a departure");

        begin(tracker, 3, false, true, 10);
        tracker.observe(observation(A, 8, 2, 0));
        tracker.end();
        check(tracker.count() == 1 && tracker.arrivals() == 1,
            "a later entry is still observed");
        tracker.clearHistory();
        begin(tracker, 4, false, true, 10);
        tracker.observe(observation(A, 9, 3, 0));
        tracker.end();
        check(tracker.count() == 1 && tracker.arrivals() == 0 && tracker.historySize() == 0,
            "a replacement inside the boundary is tracked without an invented arrival");
        begin(tracker, 5, false, true, 10);
        tracker.observe(observation(A, 9, 20, 0));
        tracker.end();
        check(tracker.count() == 0 && tracker.latest().transition() == ESP.WatchTransition.Departed,
            "the replacement can produce a real departure in a later sample");

        tracker.clear();
        begin(tracker, 6, false, true, 10);
        tracker.observe(observation(A, 7, 2, 0));
        tracker.end();
        begin(tracker, 7, false, true, 10);
        tracker.observe(observation(A, 8, 12, 0));
        tracker.end();
        check(tracker.count() == 0 && tracker.historySize() == 0,
            "a replacement in the exit buffer must satisfy the entry boundary again");
    }

    private static void duplicateAfterDepartureIsIgnored() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, false, true, 10);
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        begin(tracker, 2, false, true, 10);
        tracker.observe(observation(A, 20, 0));
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        check(tracker.count() == 0 && tracker.arrivals() == 0 && tracker.historySize() == 1
            && tracker.latest().transition() == ESP.WatchTransition.Departed,
            "a duplicate after departure cannot create a second transition in the same sample");
        begin(tracker, 3, false, true, 10);
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        check(tracker.count() == 1 && tracker.arrivals() == 1,
            "the next sample can observe a new arrival");
    }

    private static void reportExistingAndBoundHistory() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, true, true, 2);
        tracker.observe(observation(A, 2, 0));
        tracker.observe(observation(B, 2, 0));
        tracker.end();
        check(tracker.arrivals() == 2 && tracker.historySize() == 2, "optional initial arrivals");
        begin(tracker, 2, true, true, 2);
        tracker.observe(observation(A, 20, 0));
        tracker.observe(observation(B, 20, 0));
        tracker.end();
        check(tracker.historySize() == 2 && tracker.recent().get(0).transition() == ESP.WatchTransition.Departed,
            "event history is bounded and newest first");
        begin(tracker, 3, true, true, 2);
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        tracker.clearHistory();
        check(tracker.historySize() == 0 && tracker.count() == 1, "clear history has no side effects on watch state");
    }

    private static void verticalAndInvalidData() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, true, true, 10);
        tracker.observe(observation(A, 2, 5));
        tracker.observe(observation(B, 2, 5.1));
        tracker.end();
        check(tracker.count() == 1, "entry respects the vertical limit");
        begin(tracker, 2, true, true, 10);
        tracker.observe(observation(A, 2, 8));
        tracker.end();
        check(tracker.count() == 1, "vertical exit uses the configured buffer");
        begin(tracker, 3, true, true, 10);
        tracker.observe(observation(A, 2, 8.1));
        tracker.observe(new ESP.WatchObservation(B, 2, "bad", "player", 0, 0, 0, Double.NaN, 0));
        tracker.end();
        check(tracker.count() == 0 && tracker.latest().transition() == ESP.WatchTransition.Departed,
            "outside height leaves and invalid data is ignored");
    }

    private static void duplicatesAndCapacity() {
        ESP.WatchTracker tracker = new ESP.WatchTracker();
        begin(tracker, 1, true, false, 128);
        for (int i = 0; i < 300; i++) tracker.observe(observation(new UUID(0, i + 1), 2, 0));
        tracker.observe(observation(A, 2, 0));
        tracker.end();
        check(tracker.count() == ESP.WatchTracker.MAX_TRACKED, "tracking memory has a hard upper bound");
        check(tracker.historySize() == 128, "history memory has a hard upper bound");
        check(tracker.overflow() == 44, "overflow is visible and duplicate UUIDs do not create entries");
        begin(tracker, 2, true, false, 128);
        tracker.observe(observation(A, 20, 0));
        tracker.end();
        check(tracker.count() == 0 && tracker.historySize() == 128, "departures can be suppressed");
    }

    private static void formatting() {
        check(ESP.watchSafeText("A\nB").equals("A B"), "controls are removed from entity names");
        check(ESP.watchSafeText(" ").equals("Unknown"), "blank names receive a fallback");
        check(ESP.watchSafeText("a".repeat(200)).length() == 96, "long names are bounded");
        check(ESP.watchAge(20, 0).equals("1s ago"), "elapsed ticks use seconds");
        check(ESP.watchAge(0, 100).equals("0s ago"), "clock reversal does not show a negative age");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
