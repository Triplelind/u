/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.entity.player.Player;

/** Draws a simplified upright skeleton using the tracked player's body rotation and walking animation. */
public class SkeletonESP extends Module {
    private final SettingGroup general = settings.getDefaultGroup();
    private final Setting<Boolean> invisible = general.add(new BoolSetting.Builder().name("invisible")
        .description("Include tracked invisible players.").defaultValue(true).build());
    private final Setting<SettingColor> color = general.add(new ColorSetting.Builder().name("color")
        .description("Skeleton line color.").defaultValue(new SettingColor(255, 255, 255, 220)).build());

    public SkeletonESP() { super(Categories.Render, "skeleton-esp", "Draws an approximate walking skeleton for tracked players."); }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null) return;
        for (Player player : mc.level.players()) {
            if (player == mc.player || player.isRemoved() || (!invisible.get() && player.isInvisible()) || player.isVisuallySwimming()) continue;
            double x = player.xo + (player.getX() - player.xo) * event.tickDelta;
            double y = player.yo + (player.getY() - player.yo) * event.tickDelta;
            double z = player.zo + (player.getZ() - player.zo) * event.tickDelta;
            double height = player.getBoundingBox().getYsize();
            double yaw = Math.toRadians(player.getPreciseBodyRotation(event.tickDelta));
            double sideX = Math.cos(yaw), sideZ = Math.sin(yaw);
            double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
            double hipY = y + height * 0.5, shoulderY = y + height * 0.78, headY = y + height * 0.96;
            double swing = Math.sin(player.walkAnimation.position(event.tickDelta) * 0.6662) * Math.min(0.35, player.walkAnimation.speed(event.tickDelta) * 0.35);
            event.renderer.line(x, hipY, z, x, shoulderY, z, color.get());
            event.renderer.line(x, shoulderY, z, x, headY, z, color.get());
            event.renderer.line(x - sideX * 0.22, shoulderY, z - sideZ * 0.22, x + sideX * 0.22, shoulderY, z + sideZ * 0.22, color.get());
            event.renderer.line(x - sideX * 0.12, hipY, z - sideZ * 0.12, x + sideX * 0.12, hipY, z + sideZ * 0.12, color.get());
            for (int side : new int[] {-1, 1}) {
                double armX = x + sideX * side * 0.22, armZ = z + sideZ * side * 0.22;
                double legX = x + sideX * side * 0.12, legZ = z + sideZ * side * 0.12;
                event.renderer.line(armX, shoulderY, armZ, armX + forwardX * swing * side, y + height * 0.48, armZ + forwardZ * swing * side, color.get());
                event.renderer.line(legX, hipY, legZ, legX - forwardX * swing * side, y, legZ - forwardZ * swing * side, color.get());
            }
        }
    }
}
