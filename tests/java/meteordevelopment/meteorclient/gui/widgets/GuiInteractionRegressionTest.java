/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.utils.Cell;
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer;
import meteordevelopment.meteorclient.gui.widgets.containers.WView;
import meteordevelopment.meteorclient.gui.widgets.containers.WWindow;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static meteordevelopment.meteorclient.utils.Utils.getWindowHeight;
import static meteordevelopment.meteorclient.utils.Utils.getWindowWidth;

/** Runs inside an initialized client; the caller supplies the active theme. */
public final class GuiInteractionRegressionTest {
    public static void run(GuiTheme theme) throws Exception {
        offscreenChildDoesNotHideFollowingChild();
        scrollConsumesOnlyMovement(theme);
        panelsRemainReachable(theme);
    }

    private static void offscreenChildDoesNotHideFollowingChild() {
        WContainer container = new WContainer() {};
        Probe hidden = new Probe();
        hidden.y = getWindowHeight() + 10;
        Probe visible = new Probe();
        visible.y = 10;
        container.cells.add(new Cell<>(hidden));
        container.cells.add(new Cell<>(visible));
        container.render(null, -10, -10, 0);
        check(hidden.renders == 0 && visible.renders == 1, "offscreen child hid a later visible child");
    }

    private static void scrollConsumesOnlyMovement(GuiTheme theme) throws Exception {
        WView view = new WView() {};
        view.theme = theme;
        view.height = 50;
        view.mouseOver = true;
        var actualHeight = WView.class.getDeclaredField("actualHeight");
        actualHeight.setAccessible(true);
        actualHeight.setDouble(view, 150);
        check(view.onMouseScrolled(-100), "scrolling to the bottom must consume the event");
        check(!view.onMouseScrolled(-100), "scrolling past the bottom must propagate");
        check(view.onMouseScrolled(100), "scrolling to the top must consume the event");
        check(!view.onMouseScrolled(100), "scrolling past the top must propagate");
        view.mouseOver = false;
        check(!view.onMouseScrolled(-1), "scrolling outside the view must propagate");
    }

    private static void panelsRemainReachable(GuiTheme theme) throws Exception {
        WWindow window = theme.window("Regression panel");
        window.theme = theme;
        window.id = "gui-regression-panel";
        var config = theme.getWindowConfig(window.id);
        config.x = -200;
        config.y = -200;
        window.init();
        window.calculateSize();
        window.calculateWidgetPositions();
        check(window.x == 0 && window.y == 0, "saved offscreen position was not clamped");

        WWidget header = window.cells.getFirst().widget();
        double startX = header.x + 1, startY = header.y + 1;
        window.mouseMoved(startX, startY, startX, startY);
        window.mouseClicked(new MouseButtonEvent(startX, startY, new MouseButtonInfo(MOUSE_BUTTON_LEFT, 0)), false);
        window.mouseMoved(getWindowWidth() * 3, getWindowHeight() * 3, startX, startY);
        window.mouseReleased(new MouseButtonEvent(getWindowWidth() * 3, getWindowHeight() * 3, new MouseButtonInfo(MOUSE_BUTTON_LEFT, 0)));
        check(window.x >= 0 && window.x + window.width <= getWindowWidth(), "dragged panel escaped horizontally");
        check(window.y >= 0 && window.y + header.height <= getWindowHeight(), "dragged header escaped vertically");

        var movedX = WWindow.class.getDeclaredField("movedX");
        var movedY = WWindow.class.getDeclaredField("movedY");
        movedX.setAccessible(true);
        movedY.setAccessible(true);
        movedX.setDouble(window, getWindowWidth() * 3);
        movedY.setDouble(window, getWindowHeight() * 3);
        window.calculateWidgetPositions();
        check(window.x + window.width <= getWindowWidth(), "relayout restored an unreachable horizontal position");
        check(window.y + header.height <= getWindowHeight(), "relayout restored an unreachable header");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Probe extends WWidget {
        int renders;

        Probe() { height = 5; }

        @Override
        public boolean render(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
            renders++;
            return false;
        }
    }
}
