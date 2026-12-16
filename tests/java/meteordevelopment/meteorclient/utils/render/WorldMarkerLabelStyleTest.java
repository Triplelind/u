/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.render;

import meteordevelopment.meteorclient.utils.render.color.Color;

public final class WorldMarkerLabelStyleTest {
    public static void main(String[] args) {
        Color dark = new Color(20, 30, 120, 127);
        Color text = WorldMarkerLabel.textColor(dark);
        check(text.r == 245 && text.g == 245 && text.b == 245 && text.a == 127, "dark text should be light and retain alpha");
        check(dark.r == 20 && dark.g == 30 && dark.b == 120 && dark.a == 127, "marker color must not change");
        Color bright = new Color(255, 220, 80, 215);
        check(WorldMarkerLabel.textColor(bright) == bright, "bright text should retain its category color");
        Color white = WorldMarkerLabel.textColor(new Color(0, 0, 0, 0));
        check(white.r == 245 && white.a == 0, "transparent marker must stay transparent");
        check(WorldMarkerLabel.textColor(new Color(149, 149, 149, 255)).r == 245, "dark threshold");
        check(WorldMarkerLabel.textColor(new Color(150, 150, 150, 255)).r == 150, "light threshold");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
