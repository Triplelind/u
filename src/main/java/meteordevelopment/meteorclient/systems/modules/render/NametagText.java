/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

/** Shortens visible names without cutting a Unicode surrogate pair. */
final class NametagText {
    private NametagText() {}

    static String shorten(String value, int maximum) {
        if (maximum <= 0 || value.codePointCount(0, value.length()) <= maximum) return value;
        int prefix = maximum >= 4 ? maximum - 3 : maximum;
        return value.substring(0, value.offsetByCodePoints(0, prefix)) + (maximum >= 4 ? "..." : "");
    }
}
