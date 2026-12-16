/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import org.joml.Vector2d;

public final class ESPOutlineGeometryTest {
    public static void main(String[] args) {
        check(ESPOutlineGeometry.isDark(20, 30, 120), "dark blue needs contrast");
        check(!ESPOutlineGeometry.isDark(255, 200, 80), "bright gold needs no light keyline");
        check(ESPOutlineGeometry.isDark(149, 149, 149), "dark threshold");
        check(!ESPOutlineGeometry.isDark(150, 150, 150), "light threshold");
        Vector2d arrow = new Vector2d(400, 588);
        ESPOutlineGeometry.avoidHotbar(arrow, new Vector2d(0, 1), 800, 600, 2);
        check(arrow.x == 400 && arrow.y == 495, "bottom arrow must clear hotbar");
        arrow.set(100, 588);
        ESPOutlineGeometry.avoidHotbar(arrow, new Vector2d(0, 1), 800, 600, 2);
        check(arrow.x == 100 && arrow.y == 588, "arrow outside hotbar is unchanged");
        double length = Math.hypot(50, 288);
        arrow.set(450, 588);
        ESPOutlineGeometry.avoidHotbar(arrow, new Vector2d(50 / length, 288 / length), 800, 600, 2);
        check(Math.abs((arrow.x - 400) / (arrow.y - 300) - 50.0 / 288) < 1e-12, "bearing must remain unchanged");
        arrow.set(400, 12);
        ESPOutlineGeometry.avoidHotbar(arrow, new Vector2d(0, -1), 800, 600, 2);
        check(arrow.y == 12, "upward arrow is unchanged");
        double[] lines = new double[32];
        check(ESPOutlineGeometry.build(10, 20, 50, 100, false, lines) == 4, "full box has four sides");
        segment(lines, 0, 10, 20, 50, 20);
        segment(lines, 1, 10, 100, 50, 100);
        segment(lines, 2, 10, 20, 10, 100);
        segment(lines, 3, 50, 20, 50, 100);
        check(ESPOutlineGeometry.build(10, 20, 50, 100, true, lines) == 8, "corner box has eight segments");
        segment(lines, 0, 10, 20, 20, 20);
        segment(lines, 1, 40, 20, 50, 20);
        segment(lines, 4, 10, 20, 10, 32);
        segment(lines, 5, 10, 88, 10, 100);
        check(ESPOutlineGeometry.build(-20, -10, -18, -6, true, lines) == 8, "small offscreen bounds");
        segment(lines, 0, -20, -10, -19.5, -10);
        segment(lines, 4, -20, -10, -20, -9);
        check(ESPOutlineGeometry.build(0, 0, 0, 0, true, lines) == 8, "degenerate bounds remain represented");
        check(ESPOutlineGeometry.build(1, 0, 0, 1, true, lines) == 0, "inverted bounds are rejected");
    }

    private static void segment(double[] values, int index, double a, double b, double c, double d) {
        int i = index * 4;
        check(values[i] == a && values[i + 1] == b && values[i + 2] == c && values[i + 3] == d, "unexpected segment " + index);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
