/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.game.OpenScreenEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.screens.EditSystemScreen;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WConfirmedMinus;
import meteordevelopment.meteorclient.pathing.PathManagers;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.WaypointWalker;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2d;
import org.joml.Vector3d;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static meteordevelopment.meteorclient.utils.player.ChatUtils.formatCoords;

public class WaypointsModule extends Module {
    private static final Color GRAY = new Color(200, 200, 200);
    private static final Color TEXT = new Color(255, 255, 255);

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgDeathPosition = settings.createGroup("Death Position");
    private final SettingGroup sgHorizon = settings.createGroup("Horizon");

    private final Setting<Boolean> horizon = sgHorizon.add(new BoolSetting.Builder()
        .name("horizon-arrows").description("Show directions to saved waypoints outside the view, grouped by bearing.")
        .defaultValue(false).build());
    private final Setting<Integer> horizonMinimum = sgHorizon.add(new IntSetting.Builder()
        .name("horizon-minimum-distance").description("Minimum distance for an offscreen arrow in blocks.")
        .defaultValue(64).range(0, 2048).sliderRange(0, 256).visible(horizon::get).build());
    private final Setting<Integer> horizonLimit = sgHorizon.add(new IntSetting.Builder()
        .name("horizon-arrow-limit").description("Maximum number of waypoint arrows on screen.")
        .defaultValue(6).range(1, HorizonSectors.SECTORS).visible(horizon::get).build());

    public final Setting<Integer> textRenderDistance = sgGeneral.add(new IntSetting.Builder()
        .name("text-render-distance")
        .description("Maximum distance from the center of the screen at which text will be rendered.")
        .defaultValue(100)
        .min(0)
        .sliderMax(200)
        .build()
    );

    private final Setting<Integer> waypointFadeDistance = sgGeneral.add(new IntSetting.Builder()
        .name("waypoint-fade-distance")
        .description("The distance to a waypoint at which it begins to start fading.")
        .defaultValue(20)
        .sliderRange(0, 100)
        .min(0)
        .build()
    );

    private final Setting<Integer> maxDeathPositions = sgDeathPosition.add(new IntSetting.Builder()
        .name("max-death-positions")
        .description("The amount of death positions to save, 0 to disable")
        .defaultValue(0)
        .min(0)
        .sliderMax(20)
        .onChanged(this::cleanDeathWPs)
        .build()
    );

    private final Setting<Boolean> dpChat = sgDeathPosition.add(new BoolSetting.Builder()
        .name("chat")
        .description("Send a chat message with your position once you die")
        .defaultValue(false)
        .build()
    );

    public WaypointsModule() {
        super(Categories.Render, "waypoints", "Allows you to create waypoints.");
    }

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("HH:mm:ss");
    private final HorizonSectors<Waypoint> sectors = new HorizonSectors<>();
    private final WorldMarkerLabelLayout horizonLayout = new WorldMarkerLabelLayout();
    private final Vector2d horizonAnchor = new Vector2d(), horizonDirection = new Vector2d();
    private final Vector3d horizonLabel = new Vector3d();

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        TextRenderer text = TextRenderer.get();
        Vector3d center = new Vector3d(mc.getWindow().getWidth() / 2.0, mc.getWindow().getHeight() / 2.0, 0);
        int textRenderDist = textRenderDistance.get();
        boolean showHorizon = horizon.get() && !mc.gui.hud.isHidden();
        var window = mc.getWindow();
        double screenScale = window.calculateScale(1, false);
        double width = window.getWidth() / screenScale, height = window.getHeight() / screenScale;
        double guiScale = window.getGuiScale() / screenScale;
        Vec3 camera = mc.gameRenderer.mainCamera().position();
        sectors.clear();

        List<Waypoint> toRemove = new ArrayList<>();
        for (Waypoint waypoint : Waypoints.get()) {
            // Continue if this waypoint should not be rendered
            if (!waypoint.visible.get() || !Waypoints.checkDimension(waypoint)) continue;

            // Calculate distance
            BlockPos blockPos = waypoint.getPos();
            Vector3d pos = new Vector3d(blockPos.getX() + 0.5, blockPos.getY(), blockPos.getZ() + 0.5);
            double dist = PlayerUtils.distanceToCamera(pos.x, pos.y, pos.z);

            // Only perform hide when near check if player is alive
            // Otherwise, death waypoints immediately get hidden
            boolean playerAlive = (mc.player != null && !mc.player.isDeadOrDying());
            boolean waypointIsNear = waypoint.actionWhenNearCheck((int) Math.floor(dist));
            if (playerAlive && waypointIsNear) {
                switch (waypoint.actionWhenNear.get()) {
                    case Hide -> waypoint.visible.set(false);
                    case Delete -> {
                        toRemove.add(waypoint);
                        continue;
                    }
                }
            }

            // Continue if this waypoint should not be rendered
            if (dist > waypoint.maxVisible.get()) continue;
            double worldX = pos.x, worldY = pos.y, worldZ = pos.z;
            boolean projected = NametagUtils.to2D(pos, waypoint.scale.get() - 0.2);
            if (showHorizon && dist >= Math.max(horizonMinimum.get(), waypointFadeDistance.get()) && waypoint.color.get().a > 0
                && NametagUtils.to2DPointEdge(projected, pos, worldX, worldY, worldZ, 16, horizonAnchor, horizonDirection)) {
                ESPOutlineGeometry.avoidHotbar(horizonAnchor, horizonDirection, width, height, guiScale);
                sectors.offer(waypoint, waypoint.uuid, dist, worldY - camera.y, horizonAnchor.x, horizonAnchor.y, horizonDirection.x, horizonDirection.y);
                continue;
            }
            if (!projected) continue;

            // Calculate alpha and distance to center of the screen
            double distToCenter = pos.distance(center);
            double a = 1;

            if (dist < waypointFadeDistance.get()) {
                a = (dist - (waypointFadeDistance.get() / 2d)) / (waypointFadeDistance.get() / 2d);
                if (a < 0.01) continue;
            }

            // Render
            NametagUtils.begin(pos, event.graphics);

            // Render icon
            waypoint.renderIcon(-16, -16, a, 32);

            // Render text if cursor is close enough
            if (distToCenter <= textRenderDist) {
                // Setup text rendering
                int preTextA = TEXT.a;
                TEXT.a *= a;
                text.begin(event.graphics);

                // Render name
                text.render(waypoint.name.get(), -text.getWidth(waypoint.name.get()) / 2, -16 - text.getHeight(), TEXT, true);

                // Render distance
                String distText = String.format("%d blocks", (int) Math.round(dist));
                text.render(distText, -text.getWidth(distText) / 2, 16, TEXT, true);

                // End text rendering
                text.end();
                TEXT.a = preTextA;
            }

            NametagUtils.end(event.graphics);
        }

        Waypoints.get().removeAll(toRemove);
        if (showHorizon) renderHorizon(event);
        sectors.clear();
    }

    private void renderHorizon(Render2DEvent event) {
        var markers = sectors.visible(horizonLimit.get(), 20);
        if (markers.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (var group : markers) {
            var m = group.marker();
            HorizonMarker.arrow(m.x(), m.y(), m.vx(), m.vy(), m.value().color.get());
        }
        Renderer2D.COLOR.render();

        horizonLayout.clear();
        WorldMarkerHudSpace.reserve(horizonLayout, event.graphics);
        for (var group : markers) {
            var m = group.marker();
            horizonLabel.set(m.x() - m.vx() * 20, m.y() - m.vy() * 20, 0);
            String label = HorizonMarker.describe(m.value().name.get(), m.distance(), m.dy(), group.count());
            WorldMarkerLabel.drawScreenCondensed(event.graphics, horizonLabel, label, m.value().color.get(), horizonLayout);
        }
    }

    @EventHandler
    private void onOpenScreen(OpenScreenEvent event) {
        if (!(event.screen instanceof DeathScreen)) return;

        if (!event.isCancelled()) addDeath(mc.player.position());
    }

    public void addDeath(Vec3 deathPos) {
        String time = dateFormat.format(new Date());
        if (dpChat.get()) {
            MutableComponent text = Component.literal("Died at ");
            text.append(formatCoords(deathPos));
            text.append(String.format(" on %s.", time));
            info(text);
        }

        // Create waypoint
        if (maxDeathPositions.get() > 0) {
            Waypoint waypoint = new Waypoint.Builder()
                .name("Death " + time)
                .icon("skull")
                .pos(BlockPos.containing(deathPos).above(2))
                .dimension(PlayerUtils.getDimension())
                .build();

            // Configure death waypoints to auto delete when the player is within 4 blocks
            waypoint.actionWhenNear.set(Waypoint.NearAction.Delete);
            waypoint.actionWhenNearDistance.set(4);

            Waypoints.get().add(waypoint);
        }

        cleanDeathWPs(maxDeathPositions.get());
    }

    private void cleanDeathWPs(int max) {
        int oldWpC = 0;

        List<Waypoint> toRemove = new ArrayList<>();
        for (Waypoint wp : Waypoints.get()) {
            if (wp.name.get().startsWith("Death ") && wp.icon.get().equals("skull")) {
                oldWpC++;

                if (oldWpC > max) toRemove.add(wp);
            }
        }

        Waypoints.get().removeAll(toRemove);
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        if (!Utils.canUpdate()) return theme.label("You need to be in a world.");

        WTable table = theme.table();
        initTable(theme, table);
        return table;
    }

    private void initTable(GuiTheme theme, WTable table) {
        table.clear();
        if (!Utils.canUpdate()) return;
        var menuLevel = mc.level;
        WaypointWalker walker = Modules.get().get(WaypointWalker.class);

        for (Waypoint waypoint : Waypoints.get()) {
            boolean validDim = Waypoints.checkDimension(waypoint);

            table.add(new WIcon(waypoint));

            WLabel name = table.add(theme.label(waypoint.name.get())).expandCellX().widget();
            if (!validDim) name.color = GRAY;

            WCheckbox visible = table.add(theme.checkbox(waypoint.visible.get())).widget();
            visible.action = () -> {
                waypoint.visible.set(visible.checked);
                Waypoints.get().save();
            };

            WButton edit = table.add(theme.button(GuiRenderer.EDIT)).widget();
            edit.action = () -> mc.gui.setScreen(new EditWaypointScreen(theme, waypoint, () -> initTable(theme, table)));

            var copy = table.add(theme.button("Copy XYZ")).widget();
            copy.action = () -> {
                if (mc.level != menuLevel) return;
                BlockPos pos = waypoint.pos.get();
                mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
                    + " (" + waypoint.dimension.get().toIdentifier() + ")");
                info("Copied waypoint coordinates.");
            };

            // Goto
            if (validDim) {
                WButton gotoB = table.add(theme.button("Goto")).widget();
                gotoB.action = () -> {
                    if (PathManagers.get().isPathing())
                        PathManagers.get().stop();

                    PathManagers.get().moveTo(waypoint.getPos());
                };
            }

            if (walker.available() && waypoint.dimension.get() == PlayerUtils.getDimension()) {
                WButton plan = table.add(theme.button("Plan")).widget();
                plan.action = () -> {
                    walker.choose(waypoint.getPos());
                    mc.gui.setScreen(null);
                };
            }

            boolean isOperator = mc.player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
            if (isOperator) {
                WButton teleportB = table.add(theme.button("TP")).widget();
                teleportB.action = () -> {
                    BlockPos pos = waypoint.pos.get();

                    String command = String.format(
                        "/execute in %s run tp %d %d %d",
                        waypoint.dimension.get().toIdentifier(),
                        pos.getX(),
                        pos.getY(),
                        pos.getZ()
                    );

                    ChatUtils.sendPlayerMsg(command, false);
                };
            }

            WConfirmedMinus remove = table.add(theme.confirmedMinus()).widget();
            remove.action = () -> {
                Waypoints.get().remove(waypoint);
                initTable(theme, table);
            };

            table.row();
        }

        table.add(theme.horizontalSeparator()).expandX();
        table.row();

        WButton create = table.add(theme.button("Create")).expandX().widget();
        create.action = () -> mc.gui.setScreen(new EditWaypointScreen(theme, null, () -> initTable(theme, table)));
        var saveHere = table.add(theme.button("Save Here")).widget();
        saveHere.action = () -> {
            if (mc.level != menuLevel || mc.player == null || !mc.player.isAlive()) return;
            var key = menuLevel.dimension();
            if (key != Level.OVERWORLD && key != Level.NETHER && key != Level.END) {
                info("Saved waypoints do not support this dimension.");
                return;
            }
            var dimension = PlayerUtils.getDimension();
            BlockPos pos = mc.player.blockPosition();
            var saved = Waypoints.get();
            for (Waypoint existing : saved) {
                if (existing.dimension.get() == dimension && existing.pos.get().equals(pos)) {
                    info("You already have a waypoint at these coordinates.");
                    return;
                }
            }
            var waypoint = new Waypoint.Builder().name("Here: " + pos.toShortString())
                .pos(pos).dimension(dimension).icon("diamond").build();
            waypoint.opposite.set(false);
            saved.add(waypoint);
            initTable(theme, table);
        };
    }

    private static class EditWaypointScreen extends EditSystemScreen<Waypoint> {
        public EditWaypointScreen(GuiTheme theme, Waypoint value, Runnable reload) {
            super(theme, value, reload);
        }

        @Override
        public Waypoint create() {
            return new Waypoint.Builder()
                .pos(Minecraft.getInstance().player.blockPosition().above(2))
                .dimension(PlayerUtils.getDimension())
                .build();
        }

        @Override
        public boolean save() {
            if (value.name.get().isBlank()) return false;

            Waypoints.get().add(value);
            return true;
        }

        @Override
        public Settings getSettings() {
            return value.settings;
        }
    }

    private static class WIcon extends WWidget {
        private final Waypoint waypoint;

        public WIcon(Waypoint waypoint) {
            this.waypoint = waypoint;
        }

        @Override
        protected void onCalculateSize() {
            double s = theme.scale(32);

            width = s;
            height = s;
        }

        @Override
        protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
            renderer.post(() -> waypoint.renderIcon(x, y, 1, width));
        }
    }
}
