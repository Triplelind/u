/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

/** Labels a historical observation; distance is from the current camera to that old position. */
final class ESPLastSeenText {
    private ESPLastSeenText() {}

    static String format(String name, long seenAt, long now, double distanceSquared) {
        long elapsed = now - seenAt;
        long seconds = Math.max(0, elapsed / 1_000_000_000L);
        String age = seconds < 60 ? seconds + "s" : (seconds / 60) + "m " + (seconds % 60) + "s";
        String label = "Last seen: " + name + " (" + age + ")";
        if (Double.isFinite(distanceSquared) && distanceSquared >= 0) {
            long distance = Math.round(Math.sqrt(distanceSquared));
            label += " · " + distance + (distance == 1 ? " block" : " blocks");
        }
        return label;
    }
}
