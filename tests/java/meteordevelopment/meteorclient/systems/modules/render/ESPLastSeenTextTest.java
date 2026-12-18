/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

public final class ESPLastSeenTextTest {
    private static final long SECOND = 1_000_000_000L;

    public static void main(String[] args) {
        check("Last seen: Alex (0s)", ESPLastSeenText.format("Alex", 10 * SECOND, 10 * SECOND, Double.NaN));
        check("Last seen: Alex (1s) · 1 block", ESPLastSeenText.format("Alex", 10 * SECOND, 11 * SECOND, 1));
        check("Last seen: Alex (2m 5s) · 5 blocks", ESPLastSeenText.format("Alex", 0, 125 * SECOND, 25));
        check("Last seen: Alex (0s)", ESPLastSeenText.format("Alex", 20 * SECOND, 10 * SECOND, -1));
        check("Last seen: 玩家 (0s)", ESPLastSeenText.format("玩家", 0, 0, Double.POSITIVE_INFINITY));
        check("Last seen: Alex (0s) · 0 blocks", ESPLastSeenText.format("Alex", 0, 0, 0));
    }

    private static void check(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
