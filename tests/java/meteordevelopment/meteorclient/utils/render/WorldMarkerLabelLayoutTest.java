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
        layout.clear();
        var compact = layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0);
        var next = layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0);
        var third = layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0);
        var overflow = layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0);
        check(compact != null && next != null && third != null && overflow == null, "crowded compact labels should not overlap or wander");
        check(!compact.overlaps(next) && !next.overlaps(third) && !compact.overlaps(third), "compact labels overlap");
        layout.clear();
        check(layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0).equals(compact), "compact layout did not reset");
        layout.clear();
        layout.reserve(0, 0, 200, 80);
        check(layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0) == null, "compact label covers reserved HUD area");
        layout.clear();
        check(layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0) != null, "clearing must remove reserved areas");
        layout.clear();
        // A nearby HUD reservation can reject a long equipment label while leaving
        // enough space at the same anchor for its name-and-distance fallback.
        layout.reserve(0, 0, 80, 100);
        check(layout.tryPlaceNear(100, 70, 120, 20, 200, 100, 0, 0) == null, "long label should collide");
        check(layout.tryPlaceNear(100, 70, 30, 20, 200, 100, 0, 0) != null, "compact fallback should fit");
        layout.clear();
        var leftArrow = layout.tryPlaceNear(12, 300, 120, 20, 800, 600, 30, 80);
        var rightArrow = layout.tryPlaceNear(788, 300, 120, 20, 800, 600, 30, 80);
        var bottomArrow = layout.tryPlaceNear(400, 590, 120, 20, 800, 600, 30, 80);
        check(leftArrow != null && leftArrow.left() == 0, "left edge label stays on screen");
        check(rightArrow != null && rightArrow.right() == 800, "right edge label stays on screen");
        check(bottomArrow != null && bottomArrow.bottom() <= 520, "bottom edge label avoids the HUD");

        // The reservation ends on the other side of the grid boundary from the candidate.
        for (int frame = 0; frame < 20; frame++) {
            layout.clear();
            layout.reserve(0, 32, 31, 80);
            var almost = layout.tryPlaceNear(45, 70, 26, 18, 400, 200, 0, 0);
            check(almost != null && almost.top() < 32 - 18, "respect the gap across bucket boundaries");
            layout.clear();
            var noReservation = layout.tryPlaceNear(45, 70, 26, 18, 400, 200, 0, 0);
            check(noReservation != null && noReservation.top() == 52, "reused bucket leaks an earlier frame");
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
