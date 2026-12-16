/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.ServerSignalEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import org.joml.Vector3d;

public final class StorageActivity extends Module {
    private final SettingGroup general = settings.getDefaultGroup();

    private final Setting<Integer> seconds = general.add(new IntSetting.Builder()
        .name("marker-seconds")
        .description("How long to show a reported storage sound.")
        .defaultValue(20).range(1, 60).sliderRange(1, 60).build());
    private final Setting<Boolean> labels = general.add(new BoolSetting.Builder()
        .name("labels")
        .description("Name the reported sound when there is room for a label.")
        .defaultValue(true).build());
    private final Setting<Boolean> avoidHud = general.add(new BoolSetting.Builder()
        .name("labels-avoid-hud")
        .description("Keeps labels out of visible chat and notifications.")
        .defaultValue(true).visible(labels::get).build());
    private final Setting<SettingColor> color = general.add(new ColorSetting.Builder()
        .name("marker-color")
        .description("Color of storage sound markers.")
        .defaultValue(new SettingColor(255, 189, 92, 230)).build());

    private final StorageSoundClues clues = new StorageSoundClues();
    private final WorldMarkerLabelLayout labelLayout = new WorldMarkerLabelLayout();
    private final Vector3d labelPosition = new Vector3d();
    private ClientLevel level;

    public StorageActivity() {
        super(Categories.World, "storage-activity", "Marks recent server sounds for storage. A sound is a clue and does not confirm a block or inventory.");
    }

    @Override
    public void onDeactivate() { clear(); }

    @EventHandler
    private void onLeave(GameLeftEvent event) { clear(); }

    private void clear() {
        clues.clear();
        labelLayout.clear();
        level = null;
    }

    private void checkLevel() {
        if (level != mc.level) {
            clear();
            level = mc.level;
        }
    }

    @EventHandler
    private void onSound(ServerSignalEvent event) {
        if (event.type() != ServerSignalEvent.Type.Sound || event.sound() == null) return;
        checkLevel();
        if (level != null) clues.observe(event.sound().location(), event.x(), event.y(), event.z(), System.nanoTime());
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        checkLevel();
        expire();
    }

    private void expire() {
        clues.expire(System.nanoTime(), seconds.get() * 1_000_000_000L);
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (level == null || level != mc.level) return;
        expire();
        SettingColor c = color.get();
        for (var clue : clues.newestFirst()) {
            double x = clue.x(), y = clue.y(), z = clue.z(), r = 0.25;
            event.renderer.line(x - r, y, z, x, y + r, z, c);
            event.renderer.line(x, y + r, z, x + r, y, z, c);
            event.renderer.line(x + r, y, z, x, y - r, z, c);
            event.renderer.line(x, y - r, z, x - r, y, z, c);
            event.renderer.line(x, y - r, z, x, y, z - r, c);
            event.renderer.line(x, y, z - r, x, y + r, z, c);
            event.renderer.line(x, y + r, z, x, y, z + r, c);
            event.renderer.line(x, y, z + r, x, y - r, z, c);
        }
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (!labels.get() || level == null || level != mc.level) return;
        expire();
        labelLayout.clear();
        if (avoidHud.get()) WorldMarkerHudSpace.reserve(labelLayout, event.graphics);
        for (var clue : clues.newestFirst()) {
            labelPosition.set(clue.x(), clue.y() + 0.35, clue.z());
            WorldMarkerLabel.drawCondensed(event.graphics, labelPosition, clue.label(), color.get(), labelLayout);
        }
    }

    @Override
    public String getInfoString() {
        return Integer.toString(clues.newestFirst().size());
    }
}
