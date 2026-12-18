/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import org.joml.Matrix4f;
import org.joml.Vector2d;
import org.joml.Vector3d;

public final class ScreenBoxProjectionTest {
    public static void main(String[] args) {
        ScreenBoxProjection box = new ScreenBoxProjection();
        Matrix4f perspective = new Matrix4f().perspective((float) Math.toRadians(90), 1, 0.05f, 100);
        Matrix4f view = new Matrix4f();
        Vector3d min = new Vector3d(), max = new Vector3d();
        box.setFrame(perspective, view, 0, 0, 0, 1000, 1000, 1);

        check(box.project(-1, -1, -5, 1, 1, -3, min, max), "A box in front of the camera projects");
        Vector2d anchor = new Vector2d(), direction = new Vector2d();
        check(!box.edgeMarker(true, min, max, 0, 0, -4, 12, anchor, direction), "Onscreen boxes do not get an arrow");
        near(min.x, 333.333, 0.01, "front left");
        near(max.x, 666.667, 0.01, "front right");
        near(min.y, 333.333, 0.01, "front top");
        near(max.y, 666.667, 0.01, "front bottom");
        check(!box.project(-1, -1, 1, 1, 1, 2, min, max), "A box behind the camera is rejected");
        check(!box.project(-0.01, -0.01, -0.04, 0.01, 0.01, -0.01, min, max), "A box entirely before the near plane is rejected");
        check(box.project(0.2, -0.2, -1, 0.4, 0.2, 1, min, max), "A box crossing the camera remains visible");
        check(Double.isFinite(max.x) && max.x > 4000, "Crossing edges are clipped at the near plane");
        check(box.project(-8, -1, -3, -7, 1, -2, min, max), "An offscreen box still projects");
        check(max.x < 0, "Offscreen bounds do not expand to zero");
        check(box.edgeMarker(true, min, max, -7, 0, -2, 12, anchor, direction), "Offscreen box gets an arrow");
        near(anchor.x, 12, 0.01, "left edge inset");
        near(direction.x, -1, 0.01, "left bearing");
        check(box.edgeMarker(false, min, max, 2, 0, 5, 12, anchor, direction), "Rear-right target gets an arrow");
        near(anchor.x, 988, 0.01, "rear-right edge inset");
        near(direction.x, 1, 0.01, "rear-right bearing is not mirrored");
        check(box.edgeMarker(false, min, max, -2, 0, 0, 12, anchor, direction), "A target perpendicular to the view has an edge marker");
        near(anchor.x, 12, 0.01, "perpendicular bearing ends at the left edge");
        check(!box.edgeMarker(false, min, max, 0, 0, 0, 12, anchor, direction), "The camera origin has no bearing");
        check(box.edgeMarker(false, min, max, 0, 0, 5, 12, anchor, direction), "Directly rear target gets an arrow");
        near(anchor.y, 988, 0.01, "directly rear uses bottom edge");
        check(!box.edgeMarker(false, min, max, 0, 0, -0.01, 12, anchor, direction), "Near-plane clipping does not imply a rear target");
        check(box.project(-1, -1, -501, 1, 1, -500, min, max), "No far-plane distance limit is imposed");

        box.setFrame(perspective, view, 30_000_000, 64, 30_000_000, 1000, 1000, 1);
        check(box.project(29_999_999, 63, 29_999_995, 30_000_001, 65, 29_999_997, min, max), "Large world coordinates are camera-relative before conversion");
        near(min.x, 333.333, 0.01, "large-coordinate left");
        near(max.y, 666.667, 0.01, "large-coordinate bottom");

        box.setFrame(perspective, new Matrix4f().rotateY((float) Math.PI / 2), 0, 0, 0, 1000, 1000, 2);
        check(box.project(3.9, -0.1, -0.1, 4.1, 0.1, 0.1, min, max), "The view matrix rotates the box into view");
        check(min.x < 250 && max.x > 250 && min.y < 250 && max.y > 250, "Screen scale and rotated center agree");
        check(box.edgeMarker(false, min, max, -4, 0, 2, 12, anchor, direction), "Rear arrow uses the rotated camera frame");
        near(anchor.x, 488, 0.01, "scaled edge inset");
        check(!box.project(Double.NaN, 0, -5, 1, 1, -3, min, max), "Non-finite input is rejected");

        Vector3d point = new Vector3d();
        box.setFrame(perspective, view, -30_000_000, 64, -30_000_000, 1000, 800, 2);
        check(box.projectHudPoint(-29_999_900, 164, -30_020_000, point), "HUD points project beyond the world far plane");
        near(point.x, 251.25, 0.01, "far marker x after camera subtraction and GUI scale");
        near(point.y, 199, 0.01, "far marker y");
        check(!box.projectHudPoint(-29_999_900, 64, -29_980_000, point), "Behind-camera HUD point is rejected");
        check(box.edgeMarker(false, point, point, -29_999_900, 64, -29_980_000, 12, anchor, direction),
            "A distant behind-camera HUD position still has a bearing");
        near(anchor.x, 488, 0.01, "distant rear-right target uses right edge");
        check(!box.projectHudPoint(Double.NaN, 0, -5, point), "Non-finite HUD coordinates are rejected");
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        check(Math.abs(actual - expected) < tolerance, message + ": " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
