/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.Dimension;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public final class MapNavigator extends Module {
    private static final Color COLOR = new Color(120, 224, 236, 235);
    private final Setting<Dimension> targetDimension = settings.getDefaultGroup().add(new EnumSetting.Builder<Dimension>()
        .name("target-dimension").description("Choose the destination dimension before selecting a marker; maps do not confirm it.")
        .defaultValue(Dimension.Overworld).build());
    private final Setting<Integer> waypointY = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("waypoint-y-estimate").description("Estimated Y used only when saving a 3D waypoint; map markers have no Y.")
        .defaultValue(64).range(-2048, 2048).sliderRange(-64, 320).build());
    private final Vector3d label = new Vector3d();
    private final WorldMarkerLabelLayout layout = new WorldMarkerLabelLayout();
    private MapTargets.Marker selected;
    private Dimension selectedDimension;

    public MapNavigator() {
        super(Categories.Render, "map-navigator", "Shows a horizontal bearing to a selected marker from a held map.");
    }

    @Override
    public void onDeactivate() { clear(); }

    @EventHandler
    private void onLeave(GameLeftEvent event) { clear(); }

    private void clear() {
        selected = null;
        selectedDimension = null;
    }

    private MapTargets.Snapshot heldMarkers() {
        if (mc.player == null) return null;
        var stack = mc.player.getMainHandItem();
        return MapTargets.read(stack.get(DataComponents.MAP_ID), stack.get(DataComponents.MAP_DECORATIONS));
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        list.add(theme.label("Hold a map in your main hand and choose its target dimension above."));
        list.add(theme.label("Map markers supply X/Z; dimension and Y are not confirmed."));
        WTable table = list.add(theme.table()).widget();
        int[] page = {0};
        fill(theme, table, page);
        var buttons = list.add(theme.horizontalList()).widget();
        var previous = buttons.add(theme.button("Previous")).widget();
        previous.action = () -> { page[0] = Math.max(0, page[0] - 1); fill(theme, table, page); };
        var next = buttons.add(theme.button("Next")).widget();
        next.action = () -> { page[0]++; fill(theme, table, page); };
        var refresh = buttons.add(theme.button("Refresh map")).widget();
        refresh.action = () -> { page[0] = 0; fill(theme, table, page); };
        return list;
    }

    private void fill(GuiTheme theme, WTable table, int[] page) {
        table.clear();
        if (!isActive() || mc.player == null || mc.level == null) {
            table.add(theme.label("Enable Map Navigator in a world."));
            return;
        }
        ClientLevel menuLevel = mc.level;
        if (selected != null) {
            MapTargets.Marker target = selected;
            Dimension dimension = selectedDimension;
            int y = waypointY.get();
            table.add(theme.label("Tracking " + target.name() + " | " + dimension + " | Y unknown"));
            table.row();
            var save = table.add(theme.button("Save " + dimension + " waypoint at estimated Y " + y)).widget();
            save.action = () -> {
                if (!isActive() || mc.level != menuLevel || !target.equals(selected) || selectedDimension != dimension || y != waypointY.get()) {
                    warning("Selection or settings changed; refresh the list.");
                    return;
                }
                save(target, dimension, y);
            };
            var clear = table.add(theme.button("Clear selection")).widget();
            clear.action = () -> { clear(); fill(theme, table, page); };
            table.row();
        }
        MapTargets.Snapshot snapshot = heldMarkers();
        if (snapshot == null || snapshot.markers().isEmpty()) {
            table.add(theme.label("No usable item markers on the held map."));
            return;
        }
        int pages = (snapshot.markers().size() + 4) / 5;
        page[0] = Math.min(page[0], pages - 1);
        table.add(theme.label("Page " + (page[0] + 1) + " of " + pages + (snapshot.truncated() ? " | first 64 valid markers" : "")));
        table.row();
        Dimension dimension = targetDimension.get();
        int start = page[0] * 5;
        for (MapTargets.Marker marker : snapshot.markers().subList(start, Math.min(start + 5, snapshot.markers().size()))) {
            table.add(theme.label(marker.name() + " | X " + marker.x() + " Z " + marker.z()));
            var track = table.add(theme.button("Track in " + dimension)).widget();
            track.action = () -> {
                var current = heldMarkers();
                if (!isActive() || mc.level != menuLevel || dimension != targetDimension.get() || current == null
                    || !snapshot.mapId().equals(current.mapId()) || !current.markers().contains(marker)) {
                    warning("The map or settings changed; refresh the list.");
                    return;
                }
                selected = marker;
                selectedDimension = dimension;
                fill(theme, table, page);
            };
            table.row();
        }
    }

    private void save(MapTargets.Marker target, Dimension dimension, int y) {
        BlockPos pos = new BlockPos(target.blockX(), y, target.blockZ());
        String name = "Map: " + target.name() + " (Y estimate)";
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos) && waypoint.name.get().equals(name)) {
                info("That estimated waypoint is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name(name).pos(pos).dimension(dimension).icon("diamond").build();
        waypoint.opposite.set(false);
        waypoint.maxVisible.set(Integer.MAX_VALUE);
        Waypoints.get().add(waypoint);
        info("Saved in %s at X %d Z %d, estimated Y %d. Confirm the destination before walking.", dimension, pos.getX(), pos.getZ(), y);
    }

    @EventHandler
    private void onRender(Render2DEvent event) {
        if (selected == null || mc.level == null || mc.gui.hud.isHidden() || !inDimension(selectedDimension)) return;
        var camera = mc.gameRenderer.mainCamera();
        Vec3 pos = camera.position();
        double dx = selected.x() - pos.x, dz = selected.z() - pos.z;
        double distance = Math.hypot(dx, dz);
        double yaw = camera.yRot();
        if (!Double.isFinite(distance) || !Double.isFinite(yaw)) return;
        boolean arrived = distance < 0.5;
        double bearing = arrived ? 0 : MapTargets.bearing(dx, dz, yaw);
        var window = mc.getWindow();
        double scale = window.calculateScale(1, false);
        double width = window.getWidth() / scale, height = window.getHeight() / scale;
        double guiScale = window.getGuiScale() / scale;
        double reach = Math.min(50 * guiScale, Math.min(width / 2 - 12, height / 2 - 12));
        if (reach <= 0) return;
        double radians = Math.toRadians(bearing);
        double vx = Math.sin(radians), vy = -Math.cos(radians);
        double x = width / 2 + vx * reach, y = height / 2 + vy * reach;
        if (!arrived) {
            Renderer2D.COLOR.begin();
            HorizonMarker.arrow(x, y, vx, vy, COLOR);
            Renderer2D.COLOR.render();
        }
        label.set(x - vx * 18, y - vy * 18, 0);
        String direction = arrived ? "At X/Z" : MapTargets.direction(bearing);
        String text = selected.name() + " · " + Math.round(distance) + " m horizontal · " + direction + " · Y unknown";
        layout.clear();
        WorldMarkerHudSpace.reserve(layout, event.graphics);
        WorldMarkerLabel.drawScreen(event.graphics, label, text, COLOR, layout);
    }

    private boolean inDimension(Dimension dimension) {
        if (dimension == null) return false;
        return switch (dimension) {
            case Overworld -> mc.level.dimension() == Level.OVERWORLD;
            case Nether -> mc.level.dimension() == Level.NETHER;
            case End -> mc.level.dimension() == Level.END;
        };
    }

    @Override
    public String getInfoString() {
        return selected == null ? null : selectedDimension + " · " + selected.name();
    }
}
