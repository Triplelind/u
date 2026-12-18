/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

/** Compact age and distance descriptions for historical location lists. */
final class HistoricalLocationText {
    static String age(long nanos) {
        long seconds = Math.max(0, nanos) / 1_000_000_000L;
        return seconds < 60 ? seconds + "s" : (seconds / 60) + "m " + (seconds % 60) + "s";
    }

    static String distance(double squared) {
        long blocks = Math.round(Math.sqrt(squared));
        return blocks + (blocks == 1 ? " block" : " blocks");
    }

    private HistoricalLocationText() {}
}
