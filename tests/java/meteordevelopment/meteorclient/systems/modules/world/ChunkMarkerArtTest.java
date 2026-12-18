/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import java.util.ArrayList;
import java.util.List;

public final class ChunkMarkerArtTest {
    public static void main(String[] args) {
        List<Segment> lines = new ArrayList<>();
        ChunkMarkerArt.border((x1, z1, x2, z2, accent) -> lines.add(new Segment(x1, z1, x2, z2, accent)));
        check(lines.size() == 12 && lines.stream().filter(Segment::accent).count() == 8, "four full edges and eight corner accents");
        for (Segment line : lines) {
            check(inBounds(line.x1()) && inBounds(line.z1()) && inBounds(line.x2()) && inBounds(line.z2()), "frame stays inside exact chunk bounds");
            check(line.x1() == line.x2() || line.z1() == line.z2(), "frame follows a chunk edge");
            double length = Math.abs(line.x2() - line.x1()) + Math.abs(line.z2() - line.z1());
            check(length == (line.accent() ? 3 : 16), "consistent edge and corner lengths");
        }
        for (int segments : new int[] {3, 4, 7, 8, 24, 128}) {
            int shown = 0;
            for (int i = 0; i < segments; i++) if (ChunkMarkerArt.arcSegment(i, segments)) shown++;
            check(shown > 0 && (segments < 8 ? shown == segments : shown < segments), "rings remain visible and larger rings have gaps");
        }
        try { ChunkMarkerArt.arcSegment(3, 3); throw new AssertionError("out of range segment accepted"); }
        catch (IllegalArgumentException expected) { }
    }

    private static boolean inBounds(double value) { return value >= 0 && value <= 16; }
    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    private record Segment(double x1, double z1, double x2, double z2, boolean accent) {}
}
