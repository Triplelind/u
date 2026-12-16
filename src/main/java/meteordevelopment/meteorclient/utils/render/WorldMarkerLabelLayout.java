/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Places projected labels without changing or suppressing their world markers. */
public final class WorldMarkerLabelLayout {
    private static final double GAP = 3;
    private static final double CELL_SIZE = 32;
    private static final int MAX_REUSABLE_BUCKETS = 1024;
    private final Long2ObjectOpenHashMap<IntArrayList> cells = new Long2ObjectOpenHashMap<>();
    private final List<IntArrayList> buckets = new ArrayList<>();
    private final List<Rect> rectangles = new ArrayList<>();
    private final IntArrayList lastQuery = new IntArrayList();
    private int bucketsUsed;
    private int query;

    public record Rect(double left, double top, double width, double height) {
        public double right() { return left + width; }
        public double bottom() { return top + height; }
        boolean overlaps(Rect other) {
            return left < other.right() + GAP && right() + GAP > other.left
                && top < other.bottom() + GAP && bottom() + GAP > other.top;
        }
    }

    public void clear() {
        cells.clear();
        rectangles.clear();
        lastQuery.clear();
        bucketsUsed = 0;
        query = 0;
    }

    /** Reserves an existing HUD rectangle for layouts that avoid overlaps. */
    public void reserve(double left, double top, double width, double height) {
        if (width > 0 && height > 0) add(new Rect(left, top, width, height));
    }

    /** Places a label close to its anchor, or leaves it out when that area is crowded. */
    public Rect tryPlaceNear(double anchorX, double anchorY, double width, double height, double screenWidth, double screenHeight, double topInset, double bottomInset) {
        if (width > screenWidth || height > screenHeight) return null;
        double minTop = Math.min(Math.max(0, topInset), Math.max(0, screenHeight - height));
        double maxTop = Math.max(minTop, screenHeight - Math.max(0, bottomInset) - height);
        double left = clamp(anchorX - width / 2, 0, Math.max(0, screenWidth - width));
        double desiredTop = clamp(anchorY - height, minTop, maxTop);
        for (int row = 0; row < 3; row++) {
            double top = desiredTop - row * (height + GAP);
            if (top < minTop) break;
            if (nextTop(left, top, width, height, true) == top) {
                return add(new Rect(left, top, width, height));
            }
        }
        return null;
    }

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
                double nextTop = nextTop(left, top, width, height, false);
                if (nextTop == top) return add(new Rect(left, top, width, height));
                top = nextTop;
            }
        }
        // A saturated screen cannot fit every label. Keep the label and its marker visible.
        return add(new Rect(desiredLeft, desiredTop, width, height));
    }

    private double nextTop(double left, double top, double width, double height, boolean stopAtFirst) {
        if (rectangles.isEmpty()) return top;
        if (++query == 0) {
            Arrays.fill(lastQuery.elements(), 0, lastQuery.size(), 0);
            query = 1;
        }

        double right = left + width, bottom = top + height;
        int maxX = cell(right + GAP), minY = cell(top - GAP), maxY = cell(bottom + GAP);
        double next = top;
        for (int x = cell(left - GAP); x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                IntArrayList bucket = cells.get(key(x, y));
                if (bucket == null) continue;
                for (int i = 0; i < bucket.size(); i++) {
                    int id = bucket.getInt(i);
                    // Wide labels span multiple cells. Check each rectangle once per candidate.
                    if (lastQuery.getInt(id) == query) continue;
                    lastQuery.set(id, query);
                    Rect existing = rectangles.get(id);
                    if (left < existing.right() + GAP && right + GAP > existing.left
                        && top < existing.bottom() + GAP && bottom + GAP > existing.top) {
                        double shifted = existing.top - height - GAP;
                        if (stopAtFirst && shifted < top) return shifted;
                        next = Math.min(next, shifted);
                    }
                }
            }
        }
        return next;
    }

    private Rect add(Rect rect) {
        int id = rectangles.size();
        rectangles.add(rect);
        lastQuery.add(0);
        int maxX = cell(rect.right()), minY = cell(rect.top), maxY = cell(rect.bottom());
        for (int x = cell(rect.left); x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                long key = key(x, y);
                IntArrayList bucket = cells.get(key);
                if (bucket == null) {
                    bucket = takeBucket();
                    cells.put(key, bucket);
                }
                bucket.add(id);
            }
        }
        return rect;
    }

    private IntArrayList takeBucket() {
        if (bucketsUsed == MAX_REUSABLE_BUCKETS) return new IntArrayList(4);
        if (bucketsUsed == buckets.size()) buckets.add(new IntArrayList(4));
        IntArrayList bucket = buckets.get(bucketsUsed++);
        bucket.clear();
        return bucket;
    }

    private static int cell(double coordinate) { return (int) Math.floor(coordinate / CELL_SIZE); }
    private static long key(int x, int y) { return ((long) x << 32) | (y & 0xffffffffL); }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }
}
