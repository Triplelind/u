/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

/** Shared frame pulse; opacity stays between 60% and 100% of its original value. */
final class ESPPulse {
    private ESPPulse() {}

    static double factor(long nowNanos, double cyclesPerSecond) {
        long period = (long) (1_000_000_000.0 / cyclesPerSecond);
        double phase = (double) Math.floorMod(nowNanos, period) / period;
        return 0.8 + 0.2 * Math.cos(phase * Math.PI * 2);
    }

    static int alpha(int original, double factor) {
        return (int) Math.round(original * factor);
    }
}
