/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.hud.elements;

import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.ServerPositionMonitor;

import java.util.Locale;

public class ServerPositionHud extends HudElement {
    public static final HudElementInfo<ServerPositionHud> INFO = new HudElementInfo<>(Hud.GROUP, "server-position", "Shows applied server position changes and their frequency.", ServerPositionHud::new);
    private String[] lines = { "Server position changes: none" };

    public ServerPositionHud() {
        super(INFO);
    }

    @Override
    public void tick(HudRenderer renderer) {
        ServerPositionMonitor.Snapshot value = ServerPositionMonitor.snapshot();
        if (value == null) lines = new String[] { "Server position changes: none" };
        else lines = new String[] {
            String.format(Locale.ROOT, "Server move: %.4g blocks (%.1fs ago)", value.distance(), value.ageSeconds()),
            String.format(Locale.ROOT, "Change XYZ: %+.4g %+.4g %+.4g", value.dx(), value.dy(), value.dz()),
            "Server moves (60s): " + value.recentCount()
        };

        double scale = Hud.get().getTextScale();
        double width = 0;
        for (String line : lines) width = Math.max(width, renderer.textWidth(line, true, scale));
        setSize(width, lines.length * (renderer.textHeight(true, scale) + 2));
    }

    @Override
    public void render(HudRenderer renderer) {
        double scale = Hud.get().getTextScale();
        double lineY = y;
        double lineHeight = renderer.textHeight(true, scale) + 2;
        for (String line : lines) {
            renderer.text(line, x, lineY, Color.WHITE, true, scale);
            lineY += lineHeight;
        }
    }
}
