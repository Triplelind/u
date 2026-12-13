/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Vector3d;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Draws a legible label just above a projected world point. */
public final class WorldMarkerLabel {
    private static final Color BACKGROUND = new Color();
    private static final Color CONNECTOR = new Color();

    private WorldMarkerLabel() {}

    public static void draw(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout) {
        if (color.a == 0 || !NametagUtils.to2D(point, 1, false) || !Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
        double scale = NametagUtils.scale;
        if (!(scale > 0) || !Double.isFinite(scale)) return;

        drawProjected(graphics, point, label, color, layout, scale);
    }

    /** Draws the same label at an already projected screen point. */
    public static void drawScreen(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout) {
        if (color.a == 0 || !Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
        NametagUtils.scale = 1;
        drawProjected(graphics, point, label, color, layout, 1);
    }

    private static void drawProjected(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout, double scale) {

        NametagUtils.begin(point, graphics);
        TextRenderer text = TextRenderer.get();
        text.beginBig(graphics);
        String rendered = fit(label, text, Math.max(1, mc.getWindow().getWidth() / (2 * scale) - 6));
        double width = text.getWidth(rendered, true);
        double height = text.getHeight(true);
        double left = point.x - (width / 2 + 3) * scale;
        double right = point.x + (width / 2 + 3) * scale;
        double top = point.y - (height + 4) * scale;
        double bottom = point.y - scale;
        if (right >= 0 && left <= mc.getWindow().getWidth() && bottom >= 0 && top <= mc.getWindow().getHeight()) {
            double screenWidth = mc.getWindow().getWidth(), screenHeight = mc.getWindow().getHeight();
            double topInset = 18 * mc.getWindow().getGuiScale(), bottomInset = 40 * mc.getWindow().getGuiScale();
            var rect = layout.place(point.x, bottom, (width + 6) * scale, (height + 3) * scale,
                screenWidth, screenHeight, topInset, bottomInset);
            double drawX = (rect.left() - point.x) / scale;
            double drawY = (rect.top() - point.y) / scale;
            Renderer2D.COLOR.begin();
            double center = (rect.left() + rect.right()) / 2;
            if (Math.abs(center - point.x) > 2 * scale || Math.abs(rect.bottom() - bottom) > 2 * scale) {
                CONNECTOR.set(color.r, color.g, color.b, color.a * 2 / 3);
                double anchorY = Math.min(point.y, screenHeight - bottomInset);
                Renderer2D.COLOR.line(0, (anchorY - point.y) / scale, (center - point.x) / scale, (rect.bottom() - point.y) / scale, CONNECTOR);
            }
            BACKGROUND.set(0, 0, 0, color.a * 180 / 255);
            Renderer2D.COLOR.quad(drawX, drawY, width + 6, height + 3, BACKGROUND);
            Renderer2D.COLOR.quad(drawX, drawY, 1, height + 3, color);
            Renderer2D.COLOR.render();
            text.render(rendered, drawX + 3, drawY + 1, color, true);
        }
        text.end();
        NametagUtils.end(graphics);
    }

    private static String fit(String label, TextRenderer text, double width) {
        if (text.getWidth(label, true) <= width) return label;
        String suffix = "...";
        if (text.getWidth(suffix, true) > width) return "";
        int low = 0, high = label.codePointCount(0, label.length());
        while (low < high) {
            int middle = (low + high + 1) / 2;
            String candidate = label.substring(0, label.offsetByCodePoints(0, middle)) + suffix;
            if (text.getWidth(candidate, true) <= width) low = middle;
            else high = middle - 1;
        }
        return label.substring(0, label.offsetByCodePoints(0, low)) + suffix;
    }
}
