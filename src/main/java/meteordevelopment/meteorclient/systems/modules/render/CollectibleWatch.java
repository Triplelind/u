/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.List;

public class CollectibleWatch extends Module {
    private final SettingGroup general = settings.getDefaultGroup();
    private final Setting<List<Item>> items = general.add(new ItemListSetting.Builder().name("items")
        .description("Items to show in frames. Empty shows every nonempty frame.").build());
    private final Setting<Boolean> tracers = general.add(new BoolSetting.Builder().name("tracers")
        .description("Draw tracers to matching frames.").defaultValue(false).build());
    private final Setting<SettingColor> color = general.add(new ColorSetting.Builder().name("color")
        .description("Frame marker color.").defaultValue(new SettingColor(255, 215, 80, 230)).build());

    public CollectibleWatch() { super(Categories.Render, "collectible-watch", "Highlights tracked item frames containing selected items."); }

    static boolean matches(ItemStack stack, List<Item> items) {
        return !stack.isEmpty() && matchesItem(false, stack.getItem(), items);
    }

    static boolean matchesItem(boolean empty, Item item, List<Item> items) {
        return !empty && (items.isEmpty() || items.contains(item));
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null) return;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemFrame frame) || entity.isRemoved() || !matches(frame.getItem(), items.get())) continue;
            AABB box = entity.getBoundingBox().inflate(0.04);
            event.renderer.box(box, color.get(), color.get(), ShapeMode.Lines, 0);
            if (tracers.get()) event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z,
                entity.getX(), entity.getY(), entity.getZ(), color.get());
        }
    }
}
