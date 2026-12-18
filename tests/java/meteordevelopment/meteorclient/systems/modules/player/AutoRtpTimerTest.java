/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

public final class AutoRtpTimerTest {
    public static void main(String[] args) {
        AutoRtpTimer timer = new AutoRtpTimer();
        timer.reset(false);
        for (int i = 0; i < 19; i++) check(!timer.tick(true, 20), "trip before interval");
        check(timer.remainingSeconds(20) == 1, "round remaining time up");
        for (int i = 0; i < 100; i++) check(!timer.tick(false, 20), "pause triggered a trip");
        check(timer.tick(true, 20), "paused countdown did not resume");
        check(timer.remainingSeconds(20) == 1, "interval did not restart");

        timer.reset(true);
        check(!timer.tick(false, 40), "immediate trip ignored pause");
        check(timer.tick(true, 40), "immediate trip did not start");
        check(!timer.tick(true, 40), "immediate trip repeated");
        check(timer.remainingSeconds(40) == 2, "normal countdown after first trip");

        timer.interrupted();
        for (int i = 0; i < 19; i++) check(!timer.tick(true, 40), "retry fired early");
        check(!timer.tick(false, 40), "retry ignored pause");
        check(timer.tick(true, 40), "interrupted trip was not retried");
        check(!timer.tick(true, 40), "retry repeated without an interruption");

        timer.reset(false);
        for (int i = 0; i < 9; i++) check(!timer.tick(true, 40), "trip before updated interval");
        check(timer.tick(true, 10), "shortened interval was not applied");
        timer.interrupted();
        timer.reset(false);
        check(!timer.tick(true, 40), "retry survived reset");
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
