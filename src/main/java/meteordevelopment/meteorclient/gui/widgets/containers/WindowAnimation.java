/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.gui.widgets.containers;

final class WindowAnimation {
    private static final double DURATION_SECONDS = 0.24;

    private WindowAnimation() {}

    static double advance(double progress, boolean expanded, double delta) {
        if (!Double.isFinite(delta) || delta <= 0) return progress;
        return Math.clamp(progress + (expanded ? 1 : -1) * delta / DURATION_SECONDS, 0, 1);
    }

    static double eased(double progress) {
        double t = Math.clamp(progress, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
