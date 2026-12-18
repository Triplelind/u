/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import org.joml.Vector3d;

public final class FreecamBodyMarkerTest {
    public static void main(String[] args) {
        var label = new Vector3d();
        Freecam.positionBodyLabel(new Vector3d(300, 200, 0), new Vector3d(340, 500, 0), 800, 600, 2, label);
        check(label.x == 320 && label.y == 200, "a visible body has a label above its center");

        Freecam.positionBodyLabel(new Vector3d(300, -100, 0), new Vector3d(340, 100, 0), 800, 600, 2, label);
        check(label.x == 320 && label.y == 36, "a body clipped by the top still gets a visible label anchor");

        Freecam.positionBodyLabel(new Vector3d(-200, 100, 0), new Vector3d(10, 500, 0), 800, 600, 1, label);
        check(label.x == 0 && label.y == 100, "a partially visible body clamps its label to the screen");

        Freecam.positionBodyLabel(new Vector3d(0, -5, 0), new Vector3d(10, 5, 0), 10, 8, 2, label);
        check(label.x == 5 && label.y == 8, "tiny windows keep valid clamp bounds");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
