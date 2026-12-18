/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.movement;

/** Bounds pauses and repeated repairs while allowing each completed step a fresh retry budget. */
final class WalkingWatchdog {
    static final int OBSTACLE_LIMIT = 40;
    private static final int STEP_LIMIT = 120;
    private static final int LANDING_LIMIT = 40;
    private int blockedTicks;
    private int stepTicks;
    private int landingTicks;
    private int retries;

    boolean blocked() { return ++blockedTicks >= OBSTACLE_LIMIT; }
    boolean stepTimedOut() { return ++stepTicks > STEP_LIMIT; }
    boolean landingTimedOut() { return ++landingTicks >= LANDING_LIMIT; }
    void clearLanding() { landingTicks = 0; }
    void clearObstacle() { blockedTicks = 0; }

    void resetStep() { blockedTicks = 0; stepTicks = 0; }
    void progress() { resetStep(); clearLanding(); retries = 0; }
    boolean retry() { resetStep(); clearLanding(); return ++retries <= 3; }
}
