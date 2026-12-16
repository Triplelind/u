/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockIterator;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Local terrain indicators are clues; natural terrain can match the same shapes. */
public class TerrainClues extends Module {
    private final SettingGroup general = settings.getDefaultGroup();
    private final Setting<Integer> horizontal = general.add(new IntSetting.Builder().name("horizontal-radius")
        .description("Horizontal search radius in blocks.").defaultValue(12).min(1).sliderMax(64).build());
    private final Setting<Integer> vertical = general.add(new IntSetting.Builder().name("vertical-radius")
        .description("Vertical search radius in blocks.").defaultValue(8).min(1).sliderMax(64).build());
    private final Setting<Boolean> holes = toggle("one-block-holes", "Mark air spaces with a solid floor and four solid sides.", true);
    private final Setting<Boolean> covered = toggle("covered-holes", "Mark enclosed one-block air spaces.", true);
    private final Setting<HoleStyle> holeStyle = general.add(new EnumSetting.Builder<HoleStyle>().name("hole-marker-style")
        .description("Use compact markers or full block outlines for holes.").defaultValue(HoleStyle.Compact)
        .visible(() -> holes.get() || covered.get()).build());
    private final Setting<Boolean> stairs = toggle("possible-stairs", "Mark possible one-block steps. Natural terrain may match.", false);
    private final Setting<Boolean> light = toggle("light-sources", "Mark emitting blocks with colors based on emission.", false);
    private final Setting<Boolean> kelp = toggle("dense-kelp-chunks", "Outline chunks with many kelp blocks in the scanned area; this does not prove activity.", false);
    private final Setting<Integer> kelpThreshold = general.add(new IntSetting.Builder().name("kelp-threshold")
        .description("Minimum kelp blocks seen within the scan radius.").defaultValue(32).min(1).sliderMax(256).visible(kelp::get).build());
    private final Setting<SettingColor> color = general.add(new ColorSetting.Builder().name("clue-color")
        .description("Color of open holes.").defaultValue(new SettingColor(255, 180, 70, 220)).build());
    private final Setting<SettingColor> coveredColor = general.add(new ColorSetting.Builder().name("covered-color")
        .description("Color of covered holes.").defaultValue(new SettingColor(195, 115, 255, 220)).build());
    private final Setting<SettingColor> stairColor = general.add(new ColorSetting.Builder().name("stair-color")
        .description("Color of possible steps.").defaultValue(new SettingColor(80, 195, 255, 220)).build());
    private final Setting<Boolean> legend = general.add(new BoolSetting.Builder().name("legend")
        .description("Show the marker color key on screen.").defaultValue(true).build());
    private final Setting<SettingColor> kelpColor = general.add(new ColorSetting.Builder().name("kelp-color")
        .description("Color of dense kelp chunk outlines.").defaultValue(new SettingColor(80, 230, 180, 220)).visible(kelp::get).build());
    private final SettingColor lowLight = new SettingColor(75, 180, 255, 220);
    private final SettingColor highLight = new SettingColor(255, 95, 40, 220);
    private final List<Marker> markers = new ArrayList<>();
    private final Map<ChunkPos, Integer> kelpCounts = new HashMap<>();
    private enum Kind { OPEN, COVERED, STAIR, LIGHT }
    public enum HoleStyle { Compact, FullBox }
    private record Marker(BlockPos pos, Kind kind, int emission) {}

    public TerrainClues() { super(Categories.Render, "terrain-clues", "Highlights possible holes, steps, lights and dense kelp in nearby loaded terrain."); }

    private Setting<Boolean> toggle(String name, String description, boolean defaultValue) {
        return general.add(new BoolSetting.Builder().name(name).description(description).defaultValue(defaultValue).build());
    }

    @Override
    public void onDeactivate() { markers.clear(); kelpCounts.clear(); }

    private BlockState state(BlockPos pos) {
        if (pos.getY() < mc.level.getMinY() || pos.getY() > mc.level.getMaxY()) return null;
        LevelChunk chunk = mc.level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    static boolean enclosed(boolean air, boolean floor, boolean north, boolean south, boolean east, boolean west, boolean roof, boolean allowOpen, boolean allowCovered) {
        return air && floor && north && south && east && west && (roof ? allowCovered : allowOpen);
    }

    private boolean solid(BlockPos pos) {
        BlockState state = state(pos);
        return state != null && state.isSolid();
    }

    private boolean air(BlockPos pos) {
        BlockState state = state(pos);
        return state != null && state.isAir();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        markers.clear(); kelpCounts.clear();
        if (mc.level == null || mc.player == null) return;
        if (holes.get() || covered.get() || stairs.get()) BlockIterator.iCareAboutAirBlocks();
        BlockIterator.register(horizontal.get(), vertical.get(), (pos, state) -> {
            if (kelp.get() && (state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)))
                kelpCounts.merge(new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4), 1, Integer::sum);
            if (light.get() && state.getLightEmission() > 0) markers.add(new Marker(pos.immutable(), Kind.LIGHT, state.getLightEmission()));
            if (!state.isAir() || (!holes.get() && !covered.get() && !stairs.get())) return;
            BlockPos p = pos.immutable();
            if (holes.get() || covered.get()) {
                BlockState top = state(p.above());
                if (top != null && enclosed(true, solid(p.below()), solid(p.north()), solid(p.south()), solid(p.east()), solid(p.west()), top.isSolid(), holes.get(), covered.get())) {
                    if (top.isSolid() || top.isAir()) markers.add(new Marker(p, top.isSolid() ? Kind.COVERED : Kind.OPEN, 0));
                }
            }
            if (stairs.get() && air(p.above()) && solid(p.below())) for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos step = p.relative(direction);
                if (solid(step) && air(step.above()) && air(step.above(2))) { markers.add(new Marker(p, Kind.STAIR, 0)); break; }
            }
        });
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        for (Marker marker : markers) {
            SettingColor c = switch (marker.kind) { case OPEN -> color.get(); case COVERED -> coveredColor.get(); case STAIR -> stairColor.get(); case LIGHT -> marker.emission >= 10 ? highLight : lowLight; };
            if ((marker.kind == Kind.OPEN || marker.kind == Kind.COVERED) && holeStyle.get() == HoleStyle.Compact) {
                double x = marker.pos.getX(), y = marker.pos.getY(), z = marker.pos.getZ();
                event.renderer.box(x + 0.3, y + 0.04, z + 0.3, x + 0.7, y + 0.20, z + 0.7, c, c, ShapeMode.Lines, 0);
                if (marker.kind == Kind.COVERED) {
                    event.renderer.line(x + 0.3, y + 0.20, z + 0.3, x + 0.7, y + 0.20, z + 0.7, c);
                    event.renderer.line(x + 0.7, y + 0.20, z + 0.3, x + 0.3, y + 0.20, z + 0.7, c);
                }
            } else event.renderer.box(marker.pos, c, c, ShapeMode.Lines, 0);
        }
        if (kelp.get()) for (Map.Entry<ChunkPos, Integer> entry : kelpCounts.entrySet()) {
            if (entry.getValue() < kelpThreshold.get()) continue;
            double x = entry.getKey().getMinBlockX(), z = entry.getKey().getMinBlockZ(), y = mc.player.getY();
            SettingColor c = kelpColor.get();
            event.renderer.line(x, y, z, x + 16, y, z, c); event.renderer.line(x + 16, y, z, x + 16, y, z + 16, c);
            event.renderer.line(x + 16, y, z + 16, x, y, z + 16, c); event.renderer.line(x, y, z + 16, x, y, z, c);
        }
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (!legend.get() || mc.level == null || event.screenWidth < 160 || event.screenHeight < 80) return;
        List<String> lines = new ArrayList<>();
        List<SettingColor> colors = new ArrayList<>();
        if (holes.get()) { lines.add("Open"); colors.add(color.get()); }
        if (covered.get()) { lines.add("Covered"); colors.add(coveredColor.get()); }
        if (stairs.get()) { lines.add("Steps"); colors.add(stairColor.get()); }
        if (light.get()) { lines.add("Dim light"); colors.add(lowLight); lines.add("Bright light"); colors.add(highLight); }
        if (kelp.get()) { lines.add("Dense kelp"); colors.add(kelpColor.get()); }
        if (lines.isEmpty()) return;
        int width = 0;
        for (String line : lines) width = Math.max(width, mc.font.width(line));
        int rowHeight = mc.font.lineHeight + 1;
        int height = lines.size() * rowHeight + 5;
        int left = Math.max(4, event.screenWidth - width - 20);
        int top = Math.max(4, event.screenHeight - height - 52);
        event.graphics.fill(left, top, left + width + 16, top + height, 0xA0181B21);
        for (int i = 0; i < lines.size(); i++) {
            int y = top + 3 + i * rowHeight;
            event.graphics.fill(left + 4, y + 2, left + 8, y + 6, colors.get(i).getPacked());
            event.graphics.text(mc.font, lines.get(i), left + 12, y, 0xFFF0F2F5);
        }
    }
}
