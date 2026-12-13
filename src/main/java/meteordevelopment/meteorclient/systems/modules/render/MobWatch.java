/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Highlights specific tracked mobs and optionally reports new matches. */
public class MobWatch extends Module {
    private final SettingGroup general = settings.getDefaultGroup();
    private final SettingGroup appearance = settings.createGroup("Appearance");
    private final Setting<Boolean> villagers = toggle("villagers", "Mark villagers and zombie villagers.");
    private final Setting<Boolean> traders = toggle("wandering-traders", "Mark wandering traders.");
    private final Setting<Boolean> llamas = toggle("llamas", "Mark llamas and trader llamas.");
    private final Setting<Boolean> pillagers = toggle("pillagers", "Mark pillagers.");
    private final Setting<Boolean> drowned = toggle("trident-drowned", "Mark drowned holding a trident in either hand.");
    private final Setting<Boolean> alerts = general.add(new BoolSetting.Builder().name("alerts")
        .description("Notify when a new tracked entity matches; already tracked matches form the baseline.").defaultValue(false).build());
    private final Setting<Boolean> tracers = appearance.add(new BoolSetting.Builder().name("tracers")
        .description("Draw lines towards matching entities.").defaultValue(true).build());
    private final Setting<SettingColor> color = appearance.add(new ColorSetting.Builder().name("color")
        .description("Marker and tracer color.").defaultValue(new SettingColor(255, 190, 80, 230)).build());
    private final Set<UUID> known = new HashSet<>();
    private ClientLevel level;
    private boolean initialized;

    public MobWatch() { super(Categories.Render, "mob-watch", "Highlights useful tracked mobs, including drowned holding tridents."); }

    private Setting<Boolean> toggle(String name, String description) {
        return general.add(new BoolSetting.Builder().name(name).description(description).defaultValue(true)
            .onChanged(_ -> initialized = false).build());
    }

    @Override
    public void onActivate() { clear(); level = mc.level; }
    @Override
    public void onDeactivate() { clear(); }
    @EventHandler
    private void onLeave(GameLeftEvent event) { clear(); }
    private void clear() { known.clear(); initialized = false; level = null; }

    static boolean matchesType(EntityType<?> type, boolean trident, boolean villagers, boolean traders, boolean llamas, boolean pillagers, boolean drowned) {
        return (villagers && (type == EntityTypes.VILLAGER || type == EntityTypes.ZOMBIE_VILLAGER))
            || (traders && type == EntityTypes.WANDERING_TRADER)
            || (llamas && (type == EntityTypes.LLAMA || type == EntityTypes.TRADER_LLAMA))
            || (pillagers && type == EntityTypes.PILLAGER)
            || (drowned && type == EntityTypes.DROWNED && trident);
    }

    private boolean matches(Entity entity) {
        if (entity.isRemoved()) return false;
        boolean trident = entity.getType() == EntityTypes.DROWNED && entity instanceof LivingEntity living
            && (living.getMainHandItem().is(Items.TRIDENT) || living.getOffhandItem().is(Items.TRIDENT));
        return matchesType(entity.getType(), trident, villagers.get(), traders.get(), llamas.get(), pillagers.get(), drowned.get());
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.level != level) { clear(); level = mc.level; }
        if (level == null) return;
        Set<UUID> now = new HashSet<>();
        for (Entity entity : level.entitiesForRendering()) if (matches(entity)) {
            now.add(entity.getUUID());
            if (initialized && !known.contains(entity.getUUID())) {
                String message = "Tracked " + entity.getName().getString() + " at " + entity.blockPosition().getX() + ", " + entity.blockPosition().getY() + ", " + entity.blockPosition().getZ() + ".";
                if (alerts.get()) info("%s", message);
            }
        }
        known.clear(); known.addAll(now); initialized = true;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null || mc.level != level) return;
        for (Entity entity : level.entitiesForRendering()) if (matches(entity)) {
            double x = entity.xo + (entity.getX() - entity.xo) * event.tickDelta;
            double y = entity.yo + (entity.getY() - entity.yo) * event.tickDelta;
            double z = entity.zo + (entity.getZ() - entity.zo) * event.tickDelta;
            AABB box = entity.getBoundingBox().move(x - entity.getX(), y - entity.getY(), z - entity.getZ());
            event.renderer.box(box, color.get(), color.get(), ShapeMode.Lines, 0);
            if (tracers.get()) event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, x, y + box.getYsize() / 2, z, color.get());
        }
    }
}
