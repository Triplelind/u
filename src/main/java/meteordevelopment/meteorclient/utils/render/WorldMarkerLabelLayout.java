/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Places projected labels without changing or suppressing their world markers. */
public final class WorldMarkerLabelLayout {
    private static final double GAP = 3;
    private static final double CELL_SIZE = 32;
    private final Map<Long, List<Rect>> cells = new HashMap<>();

    public record Rect(double left, double top, double width, double height) {
        public double right() { return left + width; }
        public double bottom() { return top + height; }
        boolean overlaps(Rect other) {
            return left < other.right() + GAP && right() + GAP > other.left
                && top < other.bottom() + GAP && bottom() + GAP > other.top;
        }
    }

    public void clear() { cells.clear(); }

    public Rect place(double anchorX, double anchorY, double width, double height, double screenWidth, double screenHeight, double topInset, double bottomInset) {
        double minTop = Math.min(Math.max(0, topInset), Math.max(0, screenHeight - height));
        double maxTop = Math.max(minTop, screenHeight - Math.max(0, bottomInset) - height);
        double maxLeft = Math.max(0, screenWidth - width);
        double desiredLeft = clamp(anchorX - width / 2, 0, maxLeft);
        double desiredTop = clamp(anchorY - height, minTop, maxTop);
        double stride = Math.max(1, width + GAP);
        int columns = Math.min(32, (int) Math.ceil(screenWidth / stride) + 1);
        for (int i = 0; i <= columns * 2; i++) {
            int shift = (i + 1) / 2 * (i % 2 == 0 ? 1 : -1);
            double left = clamp(desiredLeft + shift * stride, 0, maxLeft);
            if (i > 0 && (left == desiredLeft || (shift > 0 && left == 0) || (shift < 0 && left == maxLeft))) continue;
            double top = desiredTop;
            while (top >= minTop) {
                Rect candidate = new Rect(left, top, width, height);
                double nextTop = nextTop(candidate);
                if (nextTop == top) {
                    add(candidate);
                    return candidate;
                }
                top = nextTop;
            }
        }
        // A saturated screen cannot fit every label. Keep the label and its marker visible.
        Rect fallback = new Rect(desiredLeft, desiredTop, width, height);
        add(fallback);
        return fallback;
    }

    private double nextTop(Rect candidate) {
        double next = candidate.top;
        for (int x = cell(candidate.left - GAP); x <= cell(candidate.right() + GAP); x++) {
            for (int y = cell(candidate.top - GAP); y <= cell(candidate.bottom() + GAP); y++) {
                List<Rect> bucket = cells.get(key(x, y));
                if (bucket == null) continue;
                for (Rect existing : bucket) if (candidate.overlaps(existing)) {
                    next = Math.min(next, existing.top - candidate.height - GAP);
                }
            }
        }
        return next;
    }

    private void add(Rect rect) {
        for (int x = cell(rect.left - GAP); x <= cell(rect.right() + GAP); x++) {
            for (int y = cell(rect.top - GAP); y <= cell(rect.bottom() + GAP); y++) {
                cells.computeIfAbsent(key(x, y), _ -> new ArrayList<>()).add(rect);
            }
        }
    }

    private static int cell(double coordinate) { return (int) Math.floor(coordinate / CELL_SIZE); }
    private static long key(int x, int y) { return ((long) x << 32) | (y & 0xffffffffL); }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }
}
