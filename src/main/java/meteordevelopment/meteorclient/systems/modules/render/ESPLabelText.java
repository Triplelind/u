/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

/** A compact label based only on values available to the client. */
final class ESPLabelText {
    private ESPLabelText() {}

    static String format(String name, double distanceSquared, Float health) {
        long distance = Math.round(Math.sqrt(Math.max(0, distanceSquared)));
        String label = name + " · " + distance + (distance == 1 ? " block" : " blocks");
        if (health != null && Float.isFinite(health)) label += " · " + Math.round(Math.max(0, health)) + " HP";
        return label;
    }
}
