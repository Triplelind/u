/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.joml.Vector4f;

/** Projects a world-space box after clipping its edges against the camera's near plane. */
final class ScreenBoxProjection {
    private static final int[][] EDGES = {
        {0, 1}, {0, 2}, {0, 4}, {1, 3}, {1, 5}, {2, 3},
        {2, 6}, {3, 7}, {4, 5}, {4, 6}, {5, 7}, {6, 7}
    };

    private final Matrix4f viewProjection = new Matrix4f();
    private final Vector4f[] corners = new Vector4f[8];
    private final Vector4f intersection = new Vector4f();
    private double cameraX, cameraY, cameraZ;
    private double width, height;

    ScreenBoxProjection() {
        for (int i = 0; i < corners.length; i++) corners[i] = new Vector4f();
    }

    void setFrame(Matrix4fc projection, Matrix4fc model, double cameraX, double cameraY, double cameraZ, int width, int height, double windowScale) {
        projection.mul(model, viewProjection);
        this.cameraX = cameraX;
        this.cameraY = cameraY;
        this.cameraZ = cameraZ;
        this.width = width / windowScale;
        this.height = height / windowScale;
    }

    boolean project(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, Vector3d min, Vector3d max) {
        min.set(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0);
        max.set(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, 0);

        for (int i = 0; i < corners.length; i++) {
            corners[i].set(
                (float) (((i & 1) == 0 ? minX : maxX) - cameraX),
                (float) (((i & 2) == 0 ? minY : maxY) - cameraY),
                (float) (((i & 4) == 0 ? minZ : maxZ) - cameraZ), 1
            ).mul(viewProjection);
            Vector4f corner = corners[i];
            if (!corner.isFinite()) return false;
            if (nearDistance(corner) >= 0) include(corner, min, max);
        }

        for (int[] edge : EDGES) {
            Vector4f a = corners[edge[0]], b = corners[edge[1]];
            float da = nearDistance(a), db = nearDistance(b);
            if ((da >= 0) == (db >= 0)) continue;
            intersection.set(a).lerp(b, da / (da - db));
            include(intersection, min, max);
        }

        return Double.isFinite(min.x) && Double.isFinite(min.y) && Double.isFinite(max.x) && Double.isFinite(max.y);
    }

    boolean edgeMarker(boolean projected, Vector3d min, Vector3d max, double x, double y, double z,
                       double inset, Vector2d anchor, Vector2d direction) {
        double centerX = width / 2, centerY = height / 2;
        if (centerX <= inset || centerY <= inset) return false;

        double dx, dy;
        if (projected) {
            if (max.x >= 0 && min.x <= width && max.y >= 0 && min.y <= height) return false;
            dx = (min.x + max.x) / 2 - centerX;
            dy = (min.y + max.y) / 2 - centerY;
        } else {
            intersection.set((float) (x - cameraX), (float) (y - cameraY), (float) (z - cameraZ), 1).mul(viewProjection);
            if (!intersection.isFinite() || intersection.w > 0) return false;

            // Use clip coordinates directly: dividing by negative w would flip the bearing.
            dx = intersection.x * centerX;
            dy = -intersection.y * centerY;
            if (intersection.w < 0 && Math.hypot(dx, dy) <= -intersection.w * 0.001) dy = 1;
        }

        double length = Math.hypot(dx, dy);
        if (!(length > 0) || !Double.isFinite(length)) return false;
        dx /= length;
        dy /= length;

        double reach = 1 / Math.max(Math.abs(dx) / (centerX - inset), Math.abs(dy) / (centerY - inset));
        anchor.set(centerX + dx * reach, centerY + dy * reach);
        direction.set(dx, dy);
        return true;
    }

    /** Project a known position onto the HUD without applying the world's depth limits. */
    boolean projectHudPoint(double x, double y, double z, Vector3d screen) {
        intersection.set((float) (x - cameraX), (float) (y - cameraY), (float) (z - cameraZ), 1).mul(viewProjection);
        if (!intersection.isFinite() || intersection.w <= 0) return false;
        double screenX = (0.5 + 0.5 * intersection.x / intersection.w) * width;
        double screenY = (0.5 - 0.5 * intersection.y / intersection.w) * height;
        if (!Double.isFinite(screenX) || !Double.isFinite(screenY)) return false;
        screen.set(screenX, screenY, 0);
        return true;
    }

    private static float nearDistance(Vector4f point) {
        return point.z + point.w;
    }

    private void include(Vector4f point, Vector3d min, Vector3d max) {
        if (!(point.w > 0)) return;
        double x = (point.x / point.w * 0.5 + 0.5) * width;
        double y = (0.5 - point.y / point.w * 0.5) * height;
        if (!Double.isFinite(x) || !Double.isFinite(y)) return;
        min.x = Math.min(min.x, x);
        min.y = Math.min(min.y, y);
        max.x = Math.max(max.x, x);
        max.y = Math.max(max.y, y);
    }
}
