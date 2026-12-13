/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets.pressable;

import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WView;
import net.minecraft.client.input.MouseButtonEvent;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;

public abstract class WPressable extends WWidget {
    public Runnable action;

    protected boolean pressed;
    private int pressedButton = -1;

    @Override
    public boolean isFocused() {
        // A captured press must receive its release even after the pointer leaves a scroll view.
        return pressed || super.isFocused();
    }

    @Override
    public boolean onMouseClicked(MouseButtonEvent click, boolean doubled) {
        if (pressed) return true;
        if (mouseOver && containsVisiblePoint(click.x(), click.y())
            && (click.button() == MOUSE_BUTTON_LEFT || click.button() == MOUSE_BUTTON_RIGHT)) {
            pressed = true;
            pressedButton = click.button();
        }
        return pressed;
    }

    @Override
    public boolean onMouseReleased(MouseButtonEvent click) {
        if (!pressed || click.button() != pressedButton) return false;

        boolean activate = containsVisiblePoint(click.x(), click.y());
        pressed = false;
        pressedButton = -1;
        if (activate && shouldActivate(click.button())) {
            onPressed(click.button());
            if (action != null) action.run();
        }
        return false;
    }

    private boolean containsVisiblePoint(double x, double y) {
        if (!isOver(x, y)) return false;
        for (WWidget widget = parent; widget != null; widget = widget.parent) {
            if (widget instanceof WView && !widget.isOver(x, y)) return false;
        }
        return true;
    }

    protected boolean shouldActivate(int button) {
        return true;
    }

    protected void onPressed(int button) {
    }
}
