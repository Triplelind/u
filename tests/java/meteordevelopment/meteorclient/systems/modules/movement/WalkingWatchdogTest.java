/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.movement;

public final class WalkingWatchdogTest {
    public static void main(String[] args) {
        var watch = new WalkingWatchdog();
        for (int i = 0; i < WalkingWatchdog.OBSTACLE_LIMIT - 1; i++) check(!watch.blocked(), "Brief obstruction waits");
        watch.clearObstacle();
        check(!watch.blocked(), "Moving entity clears the pause budget");
        for (int i = 1; i < WalkingWatchdog.OBSTACLE_LIMIT - 1; i++) check(!watch.blocked(), "Still waiting");
        check(watch.blocked(), "Persistent obstruction eventually stops");
        check(watch.retry() && watch.retry() && watch.retry() && !watch.retry(), "Repeated failures are bounded");
        watch.progress();
        check(watch.retry(), "Completed steps reset the retry budget");

        watch.progress();
        for (int i = 0; i < 120; i++) {
            if (i % 2 == 0) check(!watch.blocked(), "An intermittent obstacle clears");
            else watch.clearObstacle();
            check(!watch.stepTimedOut(), "The step still has time");
        }
        check(watch.stepTimedOut(), "An intermittent obstacle cannot reset the step timeout indefinitely");
        check(watch.retry() && !watch.stepTimedOut(), "A retry starts a new step timer");

        for (int i = 0; i < 39; i++) check(!watch.landingTimedOut(), "Wait briefly for a landing");
        watch.clearLanding();
        for (int i = 0; i < 39; i++) check(!watch.landingTimedOut(), "Ground contact resets the landing timer");
        check(watch.landingTimedOut(), "The walker does not wait indefinitely for solid ground");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
