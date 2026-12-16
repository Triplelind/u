/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.renderer;

import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.Minecraft;

/** Tessellates a nine-patch grid; an analytic distance field rounds the corners without a texture. */
public final class SdfPanelBatch {
    private final MeshBuilder mesh = new MeshBuilder(MeteorRenderPipelines.UI_ROUNDED_PANEL);

    public void begin() {
        mesh.begin();
    }

    public void add(double x, double y, double width, double height, double corner, Color color) {
        if (width <= 0 || height <= 0 || corner <= 0 || color.a == 0) return;
        double radius = Math.min(corner, Math.min(width, height) / 2);
        mesh.ensureCapacity(16, 54);
        int first = -1;
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                int index = mesh.vec2(axis(x, width, radius, col), axis(y, height, radius, row))
                    .vec2(field(col), field(row)).color(color).next();
                if (row == 0 && col == 0) first = index;
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int i = first + row * 4 + col;
                mesh.quad(i, i + 4, i + 5, i + 1);
            }
        }
    }

    private static double axis(double start, double size, double radius, int index) {
        return switch (index) {
            case 0 -> start;
            case 1 -> start + radius;
            case 2 -> start + size - radius;
            default -> start + size;
        };
    }

    private static double field(int index) {
        return index == 0 ? -1 : index == 3 ? 1 : 0;
    }

    public void draw() {
        mesh.end();
        MeshRenderer.begin()
            .attachments(Minecraft.getInstance().gameRenderer.mainRenderTarget())
            .pipeline(MeteorRenderPipelines.UI_ROUNDED_PANEL)
            .mesh(mesh)
            .end();
    }
}
