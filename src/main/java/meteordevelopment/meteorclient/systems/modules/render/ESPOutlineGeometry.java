/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import org.joml.Vector2d;

/** Screen-space line segments for a full box or four unobtrusive corners. */
final class ESPOutlineGeometry {
    private ESPOutlineGeometry() {}

    static boolean isDark(int red, int green, int blue) {
        return red * 2126 + green * 7152 + blue * 722 < 150 * 10000;
    }

    /** Moves an arrow inward along its bearing when it would cover the hotbar. */
    static void avoidHotbar(Vector2d anchor, Vector2d direction, double width, double height, double guiScale) {
        if (!(guiScale > 0) || direction.y <= 0) return;
        double centerX = width / 2, centerY = height / 2;
        double safeY = Math.max(centerY + 1, height - 48 * guiScale - 9);
        double halfWidth = 100 * guiScale + 9;
        if (anchor.y < safeY || Math.abs(anchor.x - centerX) > halfWidth) return;
        double reach = (safeY - centerY) / direction.y;
        if (!(reach >= 0) || reach >= Math.hypot(anchor.x - centerX, anchor.y - centerY)) return;
        anchor.set(centerX + direction.x * reach, safeY);
    }

    static int build(double left, double top, double right, double bottom, boolean corners, double[] segments) {
        if (right < left || bottom < top) return 0;
        if (!corners) {
            segment(segments, 0, left, top, right, top);
            segment(segments, 1, left, bottom, right, bottom);
            segment(segments, 2, left, top, left, bottom);
            segment(segments, 3, right, top, right, bottom);
            return 4;
        }
        double x = Math.min(12, (right - left) / 4);
        double y = Math.min(12, (bottom - top) / 4);
        segment(segments, 0, left, top, left + x, top);
        segment(segments, 1, right - x, top, right, top);
        segment(segments, 2, left, bottom, left + x, bottom);
        segment(segments, 3, right - x, bottom, right, bottom);
        segment(segments, 4, left, top, left, top + y);
        segment(segments, 5, left, bottom - y, left, bottom);
        segment(segments, 6, right, top, right, top + y);
        segment(segments, 7, right, bottom - y, right, bottom);
        return 8;
    }

    private static void segment(double[] out, int index, double x1, double y1, double x2, double y2) {
        int offset = index * 4;
        out[offset] = x1; out[offset + 1] = y1; out[offset + 2] = x2; out[offset + 3] = y2;
    }
}
