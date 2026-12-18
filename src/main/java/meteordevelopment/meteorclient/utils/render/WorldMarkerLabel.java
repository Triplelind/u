/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.SdfPanelBatch;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Draws a legible label just above a projected world point. */
public final class WorldMarkerLabel {
    private static final Color BACKGROUND = new Color();
    private static final Color CONNECTOR = new Color();
    private static final Color TEXT = new Color();
    private static final Color HIGHLIGHT = new Color();

    private WorldMarkerLabel() {}

    /** Batches backgrounds for non-overlapping entity labels in one screen-space pass. */
    public static final class CondensedBatch {
        private final List<Label> labels = new ArrayList<>();
        private final Vector3d position = new Vector3d();
        private TextRenderer text;
        private SdfPanelBatch panels;

        private record Label(String value, Color color, double x, double y, double scale,
                             WorldMarkerLabelLayout.Rect rect, double bottom, double screenHeight, double bottomInset) {}

        public void begin(GuiGraphicsExtractor graphics) {
            labels.clear();
            text = TextRenderer.get();
            // Measurement uses the same large font as drawing, without opening a GPU mesh.
            text.begin(graphics, 1, true, true);
        }

        public void add(Vector3d point, String value, Color color, WorldMarkerLabelLayout layout, boolean screenSpace) {
            add(point, value, null, color, layout, screenSpace);
        }

        /** Tries shorter text at the same anchor if the full label cannot be placed. */
        public void add(Vector3d point, String value, String compact, Color color, WorldMarkerLabelLayout layout, boolean screenSpace) {
            if (color.a == 0) return;
            if (screenSpace) NametagUtils.scale = 1;
            else if (!NametagUtils.to2D(point, 1, false)) return;
            if (!Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
            double scale = NametagUtils.scale;
            if (!(scale > 0) || !Double.isFinite(scale)) return;

            if (!tryAdd(point, value, color, layout, scale) && compact != null && !compact.equals(value)) {
                tryAdd(point, compact, color, layout, scale);
            }
        }

        private boolean tryAdd(Vector3d point, String value, Color color, WorldMarkerLabelLayout layout, double scale) {
            String rendered = fit(value, text, Math.max(1, mc.getWindow().getWidth() / (2 * scale) - 6));
            double width = text.getWidth(rendered, true), height = text.getHeight(true);
            double left = point.x - (width / 2 + 3) * scale;
            double right = point.x + (width / 2 + 3) * scale;
            double top = point.y - (height + 4) * scale;
            double bottom = point.y - scale;
            double screenWidth = mc.getWindow().getWidth(), screenHeight = mc.getWindow().getHeight();
            if (right < 0 || left > screenWidth || bottom < 0 || top > screenHeight) return false;
            double topInset = 18 * mc.getWindow().getGuiScale(), bottomInset = 40 * mc.getWindow().getGuiScale();
            var rect = layout.tryPlaceNear(point.x, bottom, (width + 6) * scale, (height + 3) * scale,
                screenWidth, screenHeight, topInset, bottomInset);
            if (rect == null) return false;
            labels.add(new Label(rendered, new Color(color), point.x, point.y, scale, rect, bottom, screenHeight, bottomInset));
            return true;
        }

        public int size() {
            return labels.size();
        }

        public void end(GuiGraphicsExtractor graphics) {
            end(graphics, false);
        }

        public void end(GuiGraphicsExtractor graphics, boolean rounded) {
            text.end();
            if (labels.isEmpty()) return;
            if (rounded) {
                if (panels == null) panels = new SdfPanelBatch();
                panels.begin();
                for (Label label : labels) {
                    var rect = label.rect();
                    BACKGROUND.set(0, 0, 0, label.color().a * 210 / 255);
                    panels.add(rect.left(), rect.top(), rect.width(), rect.height(), 3 * label.scale(), BACKGROUND);
                }
                panels.draw();
            }

            Renderer2D.COLOR.begin();
            for (Label label : labels) {
                var rect = label.rect();
                Color color = label.color();
                double center = (rect.left() + rect.right()) / 2;
                if (Math.abs(center - label.x()) > 2 * label.scale() || Math.abs(rect.bottom() - label.bottom()) > 2 * label.scale()) {
                    CONNECTOR.set(color.r, color.g, color.b, color.a * 2 / 3);
                    Renderer2D.COLOR.line(label.x(), Math.min(label.y(), label.screenHeight() - label.bottomInset()), center, rect.bottom(), CONNECTOR);
                }
                if (rounded) {
                    double inset = Math.min(3 * label.scale(), rect.height() / 2);
                    Renderer2D.COLOR.quad(rect.left(), rect.top() + inset, label.scale(), rect.height() - 2 * inset, color);
                } else {
                    BACKGROUND.set(0, 0, 0, color.a * 210 / 255);
                    Renderer2D.COLOR.quad(rect.left(), rect.top(), rect.width(), rect.height(), BACKGROUND);
                    HIGHLIGHT.set(255, 255, 255, color.a * 30 / 255);
                    Renderer2D.COLOR.quad(rect.left(), rect.top(), rect.width(), 0.5 * label.scale(), HIGHLIGHT);
                    Renderer2D.COLOR.quad(rect.left(), rect.top(), label.scale(), rect.height(), color);
                }
            }
            Renderer2D.COLOR.render();

            for (Label label : labels) {
                position.set(label.x(), label.y(), 0);
                NametagUtils.scale = label.scale();
                NametagUtils.begin(position, graphics);
                text.beginBig(graphics);
                text.render(label.value(), (label.rect().left() - label.x()) / label.scale() + 3,
                    (label.rect().top() - label.y()) / label.scale() + 1, textColor(label.color()), true);
                text.end();
                NametagUtils.end(graphics);
            }
            labels.clear();
        }
    }

    public static void draw(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout) {
        if (color.a == 0 || !NametagUtils.to2D(point, 1, false) || !Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
        double scale = NametagUtils.scale;
        if (!(scale > 0) || !Double.isFinite(scale)) return;

        drawProjected(graphics, point, label, color, layout, scale, false);
    }

    /** Keeps the world marker when its label would crowd nearby labels. */
    public static void drawCondensed(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout) {
        if (color.a == 0 || !NametagUtils.to2D(point, 1, false) || !Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
        double scale = NametagUtils.scale;
        if (!(scale > 0) || !Double.isFinite(scale)) return;
        drawProjected(graphics, point, label, color, layout, scale, true);
    }

    /** Draws the same label at an already projected screen point. */
    public static void drawScreen(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout) {
        if (color.a == 0 || !Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
        NametagUtils.scale = 1;
        drawProjected(graphics, point, label, color, layout, 1, false);
    }

    /** Places a screen-space label close to its marker without overlapping other labels. */
    public static void drawScreenCondensed(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout) {
        if (color.a == 0 || !Double.isFinite(point.x) || !Double.isFinite(point.y)) return;
        NametagUtils.scale = 1;
        drawProjected(graphics, point, label, color, layout, 1, true);
    }

    private static void drawProjected(GuiGraphicsExtractor graphics, Vector3d point, String label, Color color, WorldMarkerLabelLayout layout, double scale, boolean condensed) {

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
            var rect = condensed
                ? layout.tryPlaceNear(point.x, bottom, (width + 6) * scale, (height + 3) * scale, screenWidth, screenHeight, topInset, bottomInset)
                : layout.place(point.x, bottom, (width + 6) * scale, (height + 3) * scale, screenWidth, screenHeight, topInset, bottomInset);
            if (rect != null) {
                double drawX = (rect.left() - point.x) / scale;
                double drawY = (rect.top() - point.y) / scale;
                Renderer2D.COLOR.begin();
                double center = (rect.left() + rect.right()) / 2;
                if (Math.abs(center - point.x) > 2 * scale || Math.abs(rect.bottom() - bottom) > 2 * scale) {
                    CONNECTOR.set(color.r, color.g, color.b, color.a * 2 / 3);
                    double anchorY = Math.min(point.y, screenHeight - bottomInset);
                    Renderer2D.COLOR.line(0, (anchorY - point.y) / scale, (center - point.x) / scale, (rect.bottom() - point.y) / scale, CONNECTOR);
                }
                BACKGROUND.set(0, 0, 0, color.a * 210 / 255);
                Renderer2D.COLOR.quad(drawX, drawY, width + 6, height + 3, BACKGROUND);
                HIGHLIGHT.set(255, 255, 255, color.a * 30 / 255);
                Renderer2D.COLOR.quad(drawX, drawY, width + 6, 0.5, HIGHLIGHT);
                Renderer2D.COLOR.quad(drawX, drawY, 1, height + 3, color);
                Renderer2D.COLOR.render();
                text.render(rendered, drawX + 3, drawY + 1, textColor(color), true);
            }
        }
        text.end();
        NametagUtils.end(graphics);
    }

    /** Keep the category accent, but make dark text readable on the label background. */
    static Color textColor(Color color) {
        int brightness = color.r * 2126 + color.g * 7152 + color.b * 722;
        return brightness < 150 * 10000 ? TEXT.set(245, 245, 245, color.a) : color;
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
