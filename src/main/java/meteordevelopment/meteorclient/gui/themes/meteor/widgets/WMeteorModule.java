/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.themes.meteor.widgets;

import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorWidget;
import meteordevelopment.meteorclient.gui.utils.AlignmentX;
import meteordevelopment.meteorclient.gui.widgets.pressable.WPressable;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.util.math.MathHelper;

import static org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT;
import static org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public class WMeteorModule extends WPressable implements MeteorWidget {
    private final Module module;
    private final String title;

    private double titleWidth;
    private double fittedForWidth = -1;
    private double fittedOriginalWidth = -1;
    private double fittedWidth;
    private String fittedTitle;

    private double animationProgress1;

    private double animationProgress2;
    private final Color rowColor = new Color();

    public WMeteorModule(Module module, String title) {
        this.module = module;
        this.title = title;
        this.tooltip = module.description;

        animationProgress2 = module.isActive() ? 1 : 0;
    }

    @Override
    public double pad() {
        return theme.scale(1.5);
    }

    @Override
    protected void onCalculateSize() {
        double pad = pad();

        if (titleWidth == 0) titleWidth = theme.textWidth(title);

        width = pad + titleWidth + pad;
        height = pad + theme.textHeight() + pad;
    }

    @Override
    protected void onPressed(int button) {
        if (button == GLFW_MOUSE_BUTTON_LEFT) module.toggle();
        else if (button == GLFW_MOUSE_BUTTON_RIGHT) mc.setScreen(theme.moduleScreen(module));
    }

    @Override
    protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
        MeteorGuiTheme theme = theme();
        double pad = pad();

        animationProgress1 += delta * 4 * (mouseOver ? 1 : -1);
        animationProgress1 = MathHelper.clamp(animationProgress1, 0, 1);

        animationProgress2 += delta * 6 * (module.isActive() ? 1 : -1);
        animationProgress2 = MathHelper.clamp(animationProgress2, 0, 1);

        Color base = theme.moduleBackground.get();
        Color accent = theme.accentColor.get();
        double active = animationProgress2 * 0.78;
        int hover = (int) (animationProgress1 * 14);
        rowColor.set(
            Math.min(255, (int) MathHelper.lerp(active, base.r, accent.r) + hover),
            Math.min(255, (int) MathHelper.lerp(active, base.g, accent.g) + hover),
            Math.min(255, (int) MathHelper.lerp(active, base.b, accent.b) + hover),
            (int) MathHelper.lerp(active, base.a, accent.a));
        renderer.quad(x, y, width, Math.max(0, height - theme.scale(1)), rowColor);
        if (animationProgress2 > 0) {
            Color gold = theme.favoriteColor.get();
            rowColor.set(gold.r, gold.g, gold.b, (int) (gold.a * animationProgress2));
            double inset = theme.scale(3);
            renderer.quad(x + theme.scale(1), y + inset, theme.scale(2), Math.max(0, height - 2 * inset), rowColor);
        }

        double x = this.x + pad;
        double w = Math.max(0, width - pad * 2);
        if (w != fittedForWidth || titleWidth != fittedOriginalWidth) {
            fittedForWidth = w;
            fittedOriginalWidth = titleWidth;
            fittedTitle = title;
            fittedWidth = titleWidth;
            if (fittedWidth > w) {
                String suffix = "...";
                double suffixWidth = theme.textWidth(suffix);
                if (suffixWidth > w) {
                    fittedTitle = "";
                    fittedWidth = 0;
                } else {
                    int low = 0;
                    int high = title.codePointCount(0, title.length());
                    while (low < high) {
                        int middle = (low + high + 1) / 2;
                        String prefix = title.substring(0, title.offsetByCodePoints(0, middle));
                        if (theme.textWidth(prefix) + suffixWidth <= w) low = middle;
                        else high = middle - 1;
                    }
                    fittedTitle = title.substring(0, title.offsetByCodePoints(0, low)) + suffix;
                    fittedWidth = theme.textWidth(fittedTitle);
                }
            }
            tooltip = fittedTitle.equals(title) ? module.description : title + ": " + module.description;
        }

        if (theme.moduleAlignment.get() == AlignmentX.Center) {
            x += w / 2 - fittedWidth / 2;
        } else if (theme.moduleAlignment.get() == AlignmentX.Right) {
            x += w - fittedWidth;
        }

        renderer.text(fittedTitle, x, y + pad, theme.textColor.get(), false);
    }
}
