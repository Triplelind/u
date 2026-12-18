/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

/** Counts only eligible game ticks; a rejected server-side attempt is retried after a short delay. */
final class AutoRtpTimer {
    private static final int RETRY_TICKS = 20;
    private int elapsed;
    private int retry;
    private boolean firstTrip;

    void reset(boolean startImmediately) {
        elapsed = 0;
        retry = 0;
        firstTrip = startImmediately;
    }

    boolean tick(boolean eligible, int intervalTicks) {
        if (!eligible) return false;
        if (firstTrip) {
            firstTrip = false;
            return true;
        }
        if (retry > 0) return --retry == 0;
        if (++elapsed < intervalTicks) return false;
        elapsed = 0;
        return true;
    }

    void interrupted() {
        // The client and integrated server may observe movement or health on different ticks.
        // Avoid queueing a command every tick while waiting for those observations to agree.
        elapsed = 0;
        retry = RETRY_TICKS;
    }

    int remainingSeconds(int intervalTicks) {
        int remaining = firstTrip ? 0 : retry > 0 ? retry : Math.max(0, intervalTicks - elapsed);
        return (remaining + 19) / 20;
    }
}
