/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;

import java.util.ArrayList;
import java.util.List;

/** Reuses projected markers between frames and draws fills behind outlines and arrows. */
final class ESPOverlay {
    private final List<Marker> markers = new ArrayList<>();
    private final Color fill = new Color();
    private final Color shadow = new Color();
    private final Color keyline = new Color();
    private final double[] segments = new double[32];
    private int size;

    void reset() { size = 0; }

    void clear() {
        reset();
        markers.clear();
    }

    int size() { return size; }

    void addBox(double left, double top, double right, double bottom, Color color) {
        add(left, top, right, bottom, color, false);
    }

    void addArrow(double x, double y, double dx, double dy, Color color) {
        add(x, y, dx, dy, color, true);
    }

    private void add(double x1, double y1, double x2, double y2, Color color, boolean arrow) {
        if (size == markers.size()) markers.add(new Marker());
        Marker marker = markers.get(size++);
        marker.x1 = x1;
        marker.y1 = y1;
        marker.x2 = x2;
        marker.y2 = y2;
        marker.color.set(color);
        marker.arrow = arrow;
    }

    void render(Renderer2D renderer, ShapeMode shape, double opacity, boolean corners, boolean contrast) {
        if (size == 0) return;
        renderer.begin();

        if (shape.sides() && opacity > 0) {
            for (int i = 0; i < size; i++) {
                Marker marker = markers.get(i);
                if (marker.arrow) continue;
                fill.set(marker.color).a((int) (marker.color.a * opacity));
                if (fill.a > 0) renderer.quad(marker.x1, marker.y1, marker.x2 - marker.x1, marker.y2 - marker.y1, fill);
            }
        }

        for (int i = 0; i < size; i++) {
            Marker marker = markers.get(i);
            if (marker.color.a == 0 || (!marker.arrow && !shape.lines())) continue;

            int lines = marker.arrow ? 0 : ESPOutlineGeometry.build(marker.x1, marker.y1, marker.x2, marker.y2, corners, segments);
            if (contrast) {
                shadow.set(0, 0, 0, marker.color.a * 3 / 5);
                drawLayer(renderer, marker, lines, 3, shadow);
                if (ESPOutlineGeometry.isDark(marker.color.r, marker.color.g, marker.color.b)) {
                    keyline.set(255, 255, 255, marker.color.a * 4 / 5);
                    drawLayer(renderer, marker, lines, 2, keyline);
                }
            }
            drawLayer(renderer, marker, lines, 1, marker.color);
        }

        renderer.render();
    }

    private void drawLayer(Renderer2D renderer, Marker marker, int lines, int thickness, Color color) {
        if (color.a == 0) return;
        if (marker.arrow) {
            double x = marker.x1, y = marker.y1, dx = marker.x2, dy = marker.y2;
            double tip = 6 + thickness, base = 5 + (thickness - 1) * 0.75;
            renderer.triangle(x + dx * tip, y + dy * tip,
                x + (dy - dx) * base, y - (dy + dx) * base,
                x - (dx + dy) * base, y + (dx - dy) * base, color);
            return;
        }

        for (int i = 0; i < lines * 4; i += 4) {
            double x1 = segments[i], y1 = segments[i + 1];
            double x2 = segments[i + 2], y2 = segments[i + 3];
            if (y1 == y2) renderer.quad(x1, y1 - thickness / 2.0, Math.max(0.5, x2 - x1), thickness, color);
            else renderer.quad(x1 - thickness / 2.0, y1, thickness, Math.max(0.5, y2 - y1), color);
        }
    }

    private static final class Marker {
        private final Color color = new Color();
        private double x1, y1, x2, y2;
        private boolean arrow;
    }
}
