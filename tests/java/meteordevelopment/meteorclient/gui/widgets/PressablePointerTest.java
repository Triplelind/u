/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.gui.utils.Cell;
import meteordevelopment.meteorclient.gui.widgets.containers.WView;
import meteordevelopment.meteorclient.gui.widgets.pressable.WPressable;
import meteordevelopment.meteorclient.gui.widgets.pressable.WConfirmedButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WConfirmedMinus;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

public final class PressablePointerTest {
    private static final int LEFT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
    private static final int RIGHT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;

    public static void main(String[] args) {
        WView view = new WView() {};
        view.width = 100;
        view.height = 50;
        Probe first = add(view, 0, 20);
        Probe second = add(view, 20, 20);
        Probe clipped = add(view, 40, 20);

        move(view, 10, 10, 0, 0);
        view.mouseClicked(event(10, 10, LEFT), false);
        move(view, 150, 80, 10, 10);
        check(!first.mouseOver, "leaving the view must clear row hover in one move");
        view.mouseReleased(event(150, 80, LEFT));
        move(view, 10, 30, 150, 80);
        view.mouseClicked(event(10, 30, LEFT), false);
        view.mouseReleased(event(10, 30, LEFT));
        check(first.activations == 0 && second.activations == 1, "release outside must cancel the first press (first=" + first.activations + ", second=" + second.activations + ")");
        check(first.actions == 0 && second.actions == 1, "only the selected action should run");

        move(view, 10, 10, 10, 30);
        view.mouseClicked(event(10, 10, LEFT), false);
        view.mouseReleased(event(10, 10, RIGHT));
        check(first.activations == 0, "a different mouse button must not release a captured press");
        view.mouseReleased(event(10, 10, LEFT));
        check(first.activations == 1 && first.lastButton == LEFT && first.actions == 1, "matching release activates once");

        move(view, 10, 45, 10, 10);
        view.mouseClicked(event(10, 45, RIGHT), false);
        move(view, 10, 55, 10, 45);
        view.mouseReleased(event(10, 55, RIGHT));
        check(clipped.activations == 0, "release in a clipped part of the row must cancel");
        move(view, 10, 45, 10, 55);
        view.mouseClicked(event(10, 45, RIGHT), false);
        view.mouseReleased(event(10, 45, RIGHT));
        check(clipped.activations == 1 && clipped.lastButton == RIGHT, "right click remains available");

        testConfirmation(new ConfirmButton());
        testConfirmation(new WConfirmedMinus());
    }

    private static void testConfirmation(WPressable control) {
        WView view = new WView() {};
        view.width = 100;
        view.height = 50;
        control.parent = view;
        control.width = 80;
        control.height = 20;
        int[] actions = {0};
        control.action = () -> actions[0]++;
        view.cells.add(new Cell<>(control));

        move(view, 10, 10, 0, 0);
        view.mouseClicked(event(10, 10, LEFT), false);
        move(view, 150, 80, 10, 10);
        view.mouseReleased(event(150, 80, LEFT));
        move(view, 10, 10, 150, 80);
        view.mouseClicked(event(10, 10, LEFT), false);
        view.mouseReleased(event(10, 10, LEFT));
        check(actions[0] == 0, "a cancelled press must not count as confirmation");
        view.mouseClicked(event(10, 10, LEFT), false);
        view.mouseReleased(event(10, 10, LEFT));
        check(actions[0] == 1, "two valid clicks confirm exactly once");
        view.mouseClicked(event(10, 10, LEFT), false);
        view.mouseReleased(event(10, 10, LEFT));
        check(actions[0] == 1, "confirmation resets after activation");
    }

    private static final class ConfirmButton extends WConfirmedButton {
        ConfirmButton() { super("Action", "Confirm", null); }
    }

    private static Probe add(WView view, double y, double height) {
        Probe probe = new Probe();
        probe.parent = view;
        probe.y = y;
        probe.width = 80;
        probe.height = height;
        probe.action = () -> probe.actions++;
        view.cells.add(new Cell<>(probe));
        return probe;
    }

    private static MouseButtonEvent event(double x, double y, int button) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0));
    }

    private static void move(WView view, double x, double y, double oldX, double oldY) {
        view.mouseMoved(x, y, oldX, oldY);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Probe extends WPressable {
        int activations;
        int actions;
        int lastButton = -1;

        @Override
        protected void onPressed(int button) {
            activations++;
            lastButton = button;
        }
    }
}
