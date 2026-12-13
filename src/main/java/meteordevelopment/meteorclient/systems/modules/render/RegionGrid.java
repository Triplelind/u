/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;

/** Anvil region coordinates, derived locally from the player's block position. */
public class RegionGrid extends Module {
    private static final int REGION_BLOCKS = 512;
    private final SettingGroup general = settings.getDefaultGroup();
    private final Setting<Integer> top = general.add(new IntSetting.Builder().name("top")
        .description("Distance from the top of the screen.").defaultValue(8).min(0).sliderMax(400).build());

    public RegionGrid() { super(Categories.Render, "region-grid", "Shows your position within a 512-block Anvil region grid."); }

    static int region(int block) { return Math.floorDiv(block, REGION_BLOCKS); }
    static int offset(int block) { return Math.floorMod(block, REGION_BLOCKS); }

    @EventHandler
    private void onRender(Render2DEvent event) {
        if (mc.player == null || event.screenWidth < 120 || event.screenHeight < 120) return;
        int x = event.screenWidth - 112, y = Math.min(top.get(), event.screenHeight - 112);
        int bx = mc.player.getBlockX(), bz = mc.player.getBlockZ();
        event.graphics.fill(x, y, x + 104, y + 104, 0xD0181B21);
        event.graphics.text(mc.font, "Region " + region(bx) + ", " + region(bz), x + 4, y + 4, 0xFFF0F2F5);
        int left = x + 4, upper = y + 17, cell = 28;
        for (int i = 0; i <= 3; i++) {
            event.graphics.fill(left + i * cell, upper, left + i * cell + 1, upper + 85, 0xFF91A3AF);
            event.graphics.fill(left, upper + i * cell, left + 85, upper + i * cell + 1, 0xFF91A3AF);
        }
        int px = left + cell + 1 + offset(bx) * (cell - 2) / REGION_BLOCKS;
        int pz = upper + cell + 1 + offset(bz) * (cell - 2) / REGION_BLOCKS;
        event.graphics.fill(px - 1, pz - 1, px + 2, pz + 2, 0xFFFFD15C);
    }
}
