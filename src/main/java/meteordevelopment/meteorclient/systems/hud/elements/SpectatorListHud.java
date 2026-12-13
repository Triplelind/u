/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.hud.elements;

import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class SpectatorListHud extends HudElement {
    public static final HudElementInfo<SpectatorListHud> INFO = new HudElementInfo<>(Hud.GROUP, "spectator-list", "Shows server-reported spectators and tracked entities.", SpectatorListHud::new);
    private final Setting<Boolean> showEntities = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("show-tracked-entities")
        .description("List all tracked entities around you, including invisible entities.")
        .defaultValue(true)
        .build()
    );
    private final List<Row> lines = new ArrayList<>();
    private final List<Entity> entities = new ArrayList<>();
    private final List<Double> columnWidths = new ArrayList<>();
    private int rowsPerColumn = 1;
    private double renderScale, lineHeight, columnSpacing;

    public SpectatorListHud() {
        super(INFO);
    }

    @Override
    public void tick(HudRenderer renderer) {
        refresh();

        double maxWidth = Math.max(1, Utils.getWindowWidth() - 16 - switch (box.xAnchor) {
            case Left -> Math.max(0, box.x);
            case Right -> Math.max(0, -box.x);
            case Center -> 2 * Math.abs(box.x);
        });
        double maxHeight = Math.max(1, Utils.getWindowHeight() - 16 - switch (box.yAnchor) {
            case Top -> Math.max(0, box.y);
            case Bottom -> Math.max(0, -box.y);
            case Center -> 2 * Math.abs(box.y);
        });
        renderScale = Hud.get().getTextScale();
        double width;
        for (int pass = 0; ; pass++) {
            lineHeight = renderer.textHeight(true, renderScale) + 2;
            columnSpacing = Math.max(2, 12 * renderScale / Hud.get().getTextScale());
            rowsPerColumn = Math.max(1, (int) (maxHeight / lineHeight));
            int columnCount = (lines.size() + rowsPerColumn - 1) / rowsPerColumn;
            columnWidths.clear();
            for (int i = 0; i < columnCount; i++) columnWidths.add(0.0);
            for (int i = 0; i < lines.size(); i++) {
                int column = i / rowsPerColumn;
                columnWidths.set(column, Math.max(columnWidths.get(column), renderer.textWidth(lines.get(i).text(), true, renderScale)));
            }
            width = columnWidths.stream().mapToDouble(Double::doubleValue).sum() + Math.max(0, columnCount - 1) * columnSpacing;
            if (width <= maxWidth || pass == 5 || renderScale <= 0.1) break;
            renderScale = Math.max(0.1, renderScale * Math.max(0.25, Math.min(0.95, Math.sqrt(maxWidth / width) * 0.95)));
        }
        setSize(width, Math.min(rowsPerColumn, lines.size()) * lineHeight);
    }

    private void refresh() {
        lines.clear();
        lines.add(new Row("Spectators (server list):", true, false));
        List<String> spectators = new ArrayList<>();
        if (mc.getConnection() != null && mc.player != null) {
            for (PlayerInfo entry : mc.getConnection().getOnlinePlayers()) {
                if (entry.getGameMode() != GameType.SPECTATOR || entry.getProfile().id().equals(mc.player.getUUID())) continue;
                boolean tracked = mc.level != null && mc.level.getPlayerByUUID(entry.getProfile().id()) != null;
                spectators.add(entry.getProfile().name() + (tracked ? " (tracked)" : " (location unknown)"));
            }
        }
        spectators.sort(String.CASE_INSENSITIVE_ORDER);
        if (spectators.isEmpty()) lines.add(new Row("None reported", false, false));
        else for (String spectator : spectators) lines.add(new Row(spectator, false, false));

        entities.clear();
        if (!showEntities.get()) return;
        if (mc.level != null && mc.player != null) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity != mc.player && !entity.isRemoved()) entities.add(entity);
            }
            entities.sort(Comparator.comparingDouble((Entity entity) -> entity.distanceToSqr(mc.player)).thenComparingInt(Entity::getId));
        }

        lines.add(new Row("Tracked entities (" + entities.size() + "):", true, false));
        if (entities.isEmpty()) lines.add(new Row(mc.level == null || mc.player == null ? "No world loaded" : "None tracked", false, false));
        for (Entity entity : entities) {
            String type = entity.getType().getDescription().getString();
            String name = entity.getName().getString();
            String label = name.equals(type) ? type : name + " (" + type + ")";
            var pos = entity.blockPosition();
            String text = label + " #" + entity.getId() + " - " + Math.round(entity.distanceTo(mc.player)) + "m @ "
                + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + (entity.isInvisible() ? " (invisible)" : "");
            lines.add(new Row(text, false, entity.isInvisible()));
        }
    }

    private record Row(String text, boolean heading, boolean invisible) {}

    @Override
    public void render(HudRenderer renderer) {
        double columnX = x;
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0 && i % rowsPerColumn == 0) columnX += columnWidths.get(i / rowsPerColumn - 1) + columnSpacing;
            Row line = lines.get(i);
            Color color = line.heading() ? Color.GRAY : line.invisible() ? Color.MAGENTA : Color.WHITE;
            renderer.text(line.text(), columnX, y + (i % rowsPerColumn) * lineHeight, color, true, renderScale);
        }
    }
}
