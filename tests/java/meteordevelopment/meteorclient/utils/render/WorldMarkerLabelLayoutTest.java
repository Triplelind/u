/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

public final class WorldMarkerLabelLayoutTest {
    public static void main(String[] args) {
        WorldMarkerLabelLayout layout = new WorldMarkerLabelLayout();
        var a = layout.place(600, 650, 140, 20, 1200, 675, 30, 80);
        var b = layout.place(610, 650, 140, 20, 1200, 675, 30, 80);
        var c = layout.place(620, 650, 140, 20, 1200, 675, 30, 80);
        check(a.bottom() <= 595 && b.bottom() <= 595 && c.bottom() <= 595, "labels cover reserved HUD space");
        check(!a.overlaps(b) && !a.overlaps(c) && !b.overlaps(c), "nearby labels overlap");
        var edge = layout.place(1, 1, 90, 20, 1200, 675, 30, 80);
        check(edge.left() >= 0 && edge.top() >= 30, "edge label left the safe area");
        layout.clear();
        var restored = layout.place(600, 650, 140, 20, 1200, 675, 30, 80);
        check(restored.equals(a), "previous frames affected placement");
        layout.clear();
        for (int i = 0; i < 30; i++) check(layout.place(20, 20, 200, 40, 200, 80, 0, 0) != null, "saturated layout dropped a label");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
