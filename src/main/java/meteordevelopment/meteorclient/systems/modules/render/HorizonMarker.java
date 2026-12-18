/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.utils.render.color.Color;

final class HorizonMarker {
    private HorizonMarker() {}

    static void arrow(double x, double y, double vx, double vy, Color color) {
        Renderer2D.COLOR.line(x + vx * 7, y + vy * 7, x - vx * 5 + vy * 5, y - vy * 5 - vx * 5, color);
        Renderer2D.COLOR.line(x + vx * 7, y + vy * 7, x - vx * 5 - vy * 5, y - vy * 5 + vx * 5, color);
    }

    static String describe(String name, double distance, double height, int count) {
        long vertical = Math.round(height);
        String altitude = vertical == 0 ? "" : " · " + (vertical > 0 ? "+" : "") + vertical + " Y";
        String extra = count > 1 ? "  +" + (count - 1) : "";
        return name + extra + " · " + Math.round(distance) + " m" + altitude;
    }
}
