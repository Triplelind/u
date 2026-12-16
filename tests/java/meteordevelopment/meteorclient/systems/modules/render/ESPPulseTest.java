/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

public final class ESPPulseTest {
    public static void main(String[] args) {
        check(close(ESPPulse.factor(0, 1), 1), "start");
        check(close(ESPPulse.factor(500_000_000L, 1), 0.6), "minimum");
        check(close(ESPPulse.factor(1_000_000_000L, 1), 1), "period");
        check(close(ESPPulse.factor(-500_000_000L, 1), 0.6), "negative timer");
        check(ESPPulse.alpha(0, 0.6) == 0, "transparent stays transparent");
        check(ESPPulse.alpha(1, 0.6) == 1, "faint marker remains visible");
        check(ESPPulse.alpha(200, 0.6) == 120, "existing alpha is scaled");
        for (double speed : new double[] {0.25, 0.6, 1, 3}) {
            for (int i = 0; i < 1000; i++) {
                double factor = ESPPulse.factor(i * 67_000_001L, speed);
                check(factor >= 0.599999 && factor <= 1.000001, "pulse bounds");
            }
        }
    }
    private static boolean close(double a, double b) { return Math.abs(a - b) < 1e-9; }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
