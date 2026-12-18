/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ClearedAreas extends Module {
    private final SettingGroup scan = settings.getDefaultGroup();
    private final SettingGroup display = settings.createGroup("Display");
    private final Setting<Integer> radius = scan.add(new IntSetting.Builder()
        .name("chunk-radius").description("How many chunks in each direction to scan around you.")
        .defaultValue(1).range(1, 4).sliderRange(1, 4).build());
    private final Setting<Integer> height = scan.add(new IntSetting.Builder().name("scan-height")
        .description("Number of levels above the bottom of this dimension to search for floors and shaft starts.")
        .defaultValue(80).range(1, 384).sliderRange(16, 192).onChanged(_ -> reset()).build());
    private final Setting<Integer> stoneY = scan.add(new IntSetting.Builder().name("stone-floor-y")
        .description("Exact Y level to check for exposed stone or deepslate floors.")
        .defaultValue(5).range(-2048, 2048).sliderRange(-64, 64).onChanged(_ -> reset()).build());
    private final Setting<Integer> budget = scan.add(new IntSetting.Builder().name("blocks-per-tick")
        .description("Maximum block positions inspected per tick.")
        .defaultValue(8192).range(256, 32768).sliderRange(256, 16384).build());
    private final Setting<Boolean> standalone = display.add(new BoolSetting.Builder().name("single-chunk-floors")
        .description("Also show full floors that do not belong to a group.").defaultValue(true).build());
    private final Setting<Boolean> smallerStoneFloors = display.add(new BoolSetting.Builder().name("smaller-stone-floors")
        .description("Mark exposed stone or deepslate rectangles of at least 8×8 at the configured stone floor Y.")
        .defaultValue(true).build());
    private final Setting<Boolean> shafts = display.add(new BoolSetting.Builder().name("vertical-shafts")
        .description("Show the longest narrow, walled shaft found in each chunk.").defaultValue(true).build());
    private final Setting<Boolean> labels = display.add(new BoolSetting.Builder().name("labels")
        .description("Show the measured evidence. Natural or generated terrain can also match.").defaultValue(true).build());
    private final Setting<SettingColor> floorColor = display.add(new ColorSetting.Builder().name("floor-color")
        .description("Color of floor and group markers.").defaultValue(new SettingColor(255, 180, 75, 230)).build());
    private final Setting<SettingColor> shaftColor = display.add(new ColorSetting.Builder().name("shaft-color")
        .description("Color of narrow shaft markers.").defaultValue(new SettingColor(107, 207, 255, 230)).build());

    private final Map<ChunkPos, LevelChunk> observed = new HashMap<>();
    private final Map<ChunkPos, ClearedAreaDetector.Result> results = new HashMap<>();
    private final ChunkScanQueue<ChunkPos, Work> scans = new ChunkScanQueue<>(2048);
    private final List<Clue> clues = new ArrayList<>();
    private final WorldMarkerLabelLayout layout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch batch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d labelPos = new Vector3d();
    private ClientLevel level;
    private boolean rebuild;
    private boolean shownStandalone, shownShafts, shownStonePatches;

    public ClearedAreas() {
        super(Categories.World, "cleared-areas", "Marks flat exposed floors and narrow shafts in terrain received by the client.");
    }

    @Override public void onActivate() { reset(); }
    @Override public void onDeactivate() { reset(); }
    @EventHandler private void onLeave(GameLeftEvent event) { reset(); }

    private void reset() {
        level = null;
        scans.clear();
        observed.clear();
        results.clear();
        clues.clear();
        rebuild = true;
    }

    @EventHandler
    private void onChunk(ChunkDataEvent event) {
        if (!mc.isSameThread() || level == null || level != mc.level || mc.player == null) return;
        invalidateNeighbors(event.chunk().getPos(), mc.player.chunkPosition());
    }

    @EventHandler
    private void onBlock(BlockUpdateEvent event) {
        if (level == null || level != mc.level || mc.player == null || event.oldState == null
            || classify(event.oldState) == classify(event.newState)) return;

        int y = event.pos.getY(), target = stoneY.get();
        if (y >= level.getMinY() + height.get() + ClearedAreaDetector.SHAFT_LENGTH - 1 && (y < target || y > target + 2)) return;
        ChunkPos pos = new ChunkPos(event.pos.getX() >> 4, event.pos.getZ() >> 4);
        ChunkPos player = mc.player.chunkPosition();
        int x = event.pos.getX() & 15, z = event.pos.getZ() & 15;
        // The target floor probes up to seven blocks into east/south neighbors.
        int minX = minNeighborOffset(x, y, target), maxX = x == 15 ? 1 : 0;
        int minZ = minNeighborOffset(z, y, target), maxZ = z == 15 ? 1 : 0;
        for (int dz = minZ; dz <= maxZ; dz++) for (int dx = minX; dx <= maxX; dx++) {
            invalidate(new ChunkPos(pos.x() + dx, pos.z() + dz), player);
        }
    }

    static int minNeighborOffset(int local, int y, int target) {
        int reach = y >= target && y <= target + 2 ? 6 : 1;
        return local <= reach ? -1 : 0;
    }

    private void invalidateNeighbors(ChunkPos pos, ChunkPos player) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            invalidate(new ChunkPos(pos.x() + dx, pos.z() + dz), player);
        }
    }

    private void invalidate(ChunkPos pos, ChunkPos player) {
        if (results.remove(pos) != null) rebuild = true;
        if (inRange(pos, player, radius.get()) && observed.containsKey(pos)) scans.invalidate(pos);
        else scans.remove(pos);
    }

    private static boolean inRange(ChunkPos pos, ChunkPos center, int radius) {
        return Math.abs(pos.x() - center.x()) <= radius && Math.abs(pos.z() - center.z()) <= radius;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (level != mc.level) { reset(); level = mc.level; }
        if (level == null || mc.player == null) return;

        ChunkPos player = mc.player.chunkPosition();
        int range = radius.get();
        observed.keySet().removeIf(pos -> !inRange(pos, player, range + 1));
        scans.retain(pos -> inRange(pos, player, range));
        if (results.keySet().removeIf(pos -> !inRange(pos, player, range))) rebuild = true;
        for (int dz = -range - 1; dz <= range + 1; dz++) for (int dx = -range - 1; dx <= range + 1; dx++) {
            ChunkPos pos = new ChunkPos(player.x() + dx, player.z() + dz);
            LevelChunk chunk = level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false);
            LevelChunk previous = chunk == null ? observed.remove(pos) : observed.put(pos, chunk);
            if (previous != chunk) invalidateNeighbors(pos, player);
        }

        scans.retain(pos -> observed.containsKey(pos));
        for (int dz = -range; dz <= range; dz++) for (int dx = -range; dx <= range; dx++) {
            ChunkPos pos = new ChunkPos(player.x() + dx, player.z() + dz);
            if (!results.containsKey(pos) && observed.containsKey(pos) && !scans.contains(pos)) scans.schedule(pos);
        }
        scans.run(budget.get(), Work::new, (pos, work) -> {
            results.put(pos, work.scan.result());
            rebuild = true;
        });

        if (rebuild || shownStandalone != standalone.get() || shownShafts != shafts.get()
            || shownStonePatches != smallerStoneFloors.get()) updateClues();
    }

    private final class Work implements ChunkScanQueue.Work {
        final ChunkPos pos;
        final ClearedAreaDetector.Scan scan;
        final LevelChunk[] chunks = new LevelChunk[9];
        final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        Work(ChunkPos pos) {
            this.pos = pos;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                chunks[(dz + 1) * 3 + dx + 1] = observed.get(new ChunkPos(pos.x() + dx, pos.z() + dz));
            }
            scan = new ClearedAreaDetector.Scan(this::read, level.getMinY(), level.getMaxY(), height.get(), stoneY.get(),
                level.dimension() == Level.OVERWORLD || level.dimension() == Level.NETHER);
        }

        @Override public int step(int budget) { return scan.step(budget); }
        @Override public boolean done() { return scan.done(); }

        private int read(int x, int y, int z) {
            LevelChunk chunk = chunks[((z >> 4) + 1) * 3 + (x >> 4) + 1];
            if (chunk == null) return 0;
            cursor.set(pos.getMinBlockX() + x, y, pos.getMinBlockZ() + z);
            return classify(chunk.getBlockState(cursor));
        }
    }

    static int classify(BlockState state) {
        if (state.isAir()) return ClearedAreaDetector.AIR;
        if (state.is(Blocks.BEDROCK)) return ClearedAreaDetector.WALL | ClearedAreaDetector.BEDROCK;
        var block = state.getBlock();
        if (block == Blocks.STONE || block == Blocks.DEEPSLATE) return ClearedAreaDetector.WALL | ClearedAreaDetector.STONE;
        int type = block == Blocks.SMOOTH_STONE || block == Blocks.STONE_BRICKS || block == Blocks.POLISHED_ANDESITE
            || block == Blocks.POLISHED_DIORITE || block == Blocks.POLISHED_GRANITE || block == Blocks.POLISHED_DEEPSLATE
            || block == Blocks.DEEPSLATE_BRICKS || block == Blocks.DEEPSLATE_TILES || block == Blocks.OBSIDIAN
            || block == Blocks.COBBLESTONE || block == Blocks.COBBLED_DEEPSLATE ? ClearedAreaDetector.BUILT : 0;
        return state.isSolidRender() && state.getFluidState().isEmpty() ? type | ClearedAreaDetector.WALL : 0;
    }

    private record FloorKey(ChunkPos pos, ClearedAreaDetector.LayerKey layer) {}
    private record Clue(BlockPos waypoint, String label, int priority, int x, int y, int z, int width, int length, int depth) {}

    private void updateClues() {
        rebuild = false;
        shownStandalone = standalone.get();
        shownShafts = shafts.get();
        shownStonePatches = smallerStoneFloors.get();
        clues.clear();
        Set<FloorKey> grouped = new HashSet<>();
        for (var group : ClearedAreaDetector.groups(results)) {
            var pos = group.anchor();
            var layer = group.layer();
            String label = surface(layer.surface()) + " | " + group.members() + "/4 chunks | Y " + layer.y();
            clues.add(new Clue(group.waypoint(), label, group.members(), pos.getMinBlockX(), layer.y() + 1, pos.getMinBlockZ(), 32, 32, 0));
            for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++) {
                grouped.add(new FloorKey(new ChunkPos(pos.x() + dx, pos.z() + dz), layer));
            }
        }

        results.forEach((pos, result) -> {
            if (shownStandalone) for (var floor : result.floors()) {
                if (grouped.contains(new FloorKey(pos, new ClearedAreaDetector.LayerKey(floor.y(), floor.surface())))) continue;
                String label = surface(floor.surface()) + " | " + floor.cells() + "/256 | Y " + floor.y();
                clues.add(new Clue(ClearedAreaDetector.position(pos, floor), label, 2,
                    pos.getMinBlockX(), floor.y() + 1, pos.getMinBlockZ(), 16, 16, 0));
            }
            var patch = result.stonePatch();
            if (shownStonePatches && patch != null) {
                int x = pos.getMinBlockX() + patch.x(), z = pos.getMinBlockZ() + patch.z();
                var waypoint = new BlockPos(x + patch.width() / 2, patch.y() + 1, z + patch.depth() / 2);
                String label = "Flat stone patch | " + patch.width() + "×" + patch.depth() + " | Y " + patch.y();
                clues.add(new Clue(waypoint, label, 1, x, patch.y() + 1, z, patch.width(), patch.depth(), 0));
            }
            if (result.gap() != null) {
                var gap = result.gap();
                int x = pos.getMinBlockX() + gap.x(), z = pos.getMinBlockZ() + gap.z();
                clues.add(new Clue(new BlockPos(x - 1, gap.y() + 1, z + gap.depth() / 2),
                    "Bedrock gap | " + gap.width() + "×" + gap.depth() + " | Y " + gap.y(), 2,
                    x, gap.y(), z, gap.width(), gap.depth(), 0));
            }
            if (shownShafts && result.shaft() != null) {
                var s = result.shaft();
                int x = pos.getMinBlockX() + s.x(), z = pos.getMinBlockZ() + s.z();
                clues.add(new Clue(new BlockPos(x, s.y() + s.length() - 1, z),
                    "Possible " + s.width() + "×" + s.width() + " shaft | " + s.length() + " blocks", 1,
                    x, s.y(), z, s.width(), s.width(), s.length()));
            }
        });
        clues.sort(Comparator.comparingInt(Clue::priority).reversed()
            .thenComparingDouble(c -> c.waypoint().distSqr(mc.player.blockPosition()))
            .thenComparingInt(Clue::x).thenComparingInt(Clue::z).thenComparingInt(Clue::y));
    }

    private static String surface(ClearedAreaDetector.Surface surface) {
        return switch (surface) {
            case Bedrock -> "Exposed bedrock floor";
            case Built -> "Possible built floor";
            case Stone -> "Flat stone clue";
        };
    }

    /** Current measured floors for correlation. Missing/unloaded terrain is not evidence. */
    List<BlockPos> currentFloorClues(ClientLevel expected) {
        if (!ready() || expected != level) return List.of();
        List<BlockPos> floors = new ArrayList<>();
        for (var entry : results.entrySet()) {
            ChunkPos pos = entry.getKey();
            LevelChunk scanned = observed.get(pos);
            if (scanned == null || level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false) != scanned) continue;
            for (var floor : entry.getValue().floors()) floors.add(ClearedAreaDetector.position(pos, floor));
            var patch = entry.getValue().stonePatch();
            if (patch != null) {
                int x = pos.getMinBlockX() + patch.x(), z = pos.getMinBlockZ() + patch.z();
                int maxX = x + patch.width() - 1, maxZ = z + patch.depth() - 1;
                boolean complete = true;
                for (int cz = z >> 4; cz <= (maxZ >> 4); cz++) for (int cx = x >> 4; cx <= (maxX >> 4); cx++) {
                    ChunkPos covered = new ChunkPos(cx, cz);
                    LevelChunk neighbor = observed.get(covered);
                    if (neighbor == null || level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) != neighbor) complete = false;
                }
                if (complete) floors.add(new BlockPos(x + patch.width() / 2, patch.y() + 1, z + patch.depth() / 2));
            }
        }
        return List.copyOf(floors);
    }

    private boolean ready() { return isActive() && mc.player != null && level != null && level == mc.level; }
    @Override public String getInfoString() { return ready() ? clues.size() + " clues" : null; }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WButton save = theme.button("Save Best Clue as Waypoint");
        save.action = this::saveWaypoint;
        return save;
    }

    private void saveWaypoint() {
        if (!ready() || clues.isEmpty()) { warning("No cleared-area clue to save."); return; }
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        Clue clue = clues.getFirst();
        var dimension = PlayerUtils.getDimension();
        var waypoints = Waypoints.get();
        String name = clue.depth() == 0 ? "Possible clearing" : "Possible shaft";
        for (Waypoint waypoint : waypoints) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(clue.waypoint()) && waypoint.name.get().equals(name)) {
                info("This clue is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name(name).pos(clue.waypoint()).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        waypoints.add(waypoint);
        info("Saved %s at %s.", name, clue.waypoint().toShortString());
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!ready()) return;
        for (Clue clue : clues) {
            int x = clue.x(), y = clue.y(), z = clue.z(), w = clue.width(), l = clue.length();
            if (clue.depth() == 0) {
                frame(event.renderer, x, y + 0.03, z, w, l, floorColor.get());
            } else {
                double top = y + clue.depth();
                Color color = shaftColor.get();
                frame(event.renderer, x, top, z, w, l, color);
                frame(event.renderer, x, y, z, w, l, color);
                for (int dx = 0; dx <= w; dx += w) for (int dz = 0; dz <= l; dz += l) {
                    event.renderer.line(x + dx, y, z + dz, x + dx, top, z + dz, color);
                }
            }
        }
    }

    private static void frame(Renderer3D r, double x, double y, double z, int width, int length, Color c) {
        r.line(x, y, z, x + width, y, z, c);
        r.line(x + width, y, z, x + width, y, z + length, c);
        r.line(x + width, y, z + length, x, y, z + length, c);
        r.line(x, y, z + length, x, y, z, c);
    }

    @EventHandler
    private void onLabels(Render2DEvent event) {
        if (!ready() || !labels.get() || clues.isEmpty()) return;
        layout.clear();
        WorldMarkerHudSpace.reserve(layout, event.graphics);
        batch.begin(event.graphics);
        for (Clue c : clues) {
            labelPos.set(c.x() + c.width() / 2.0, c.y() + c.depth() + 0.5, c.z() + c.length() / 2.0);
            batch.add(labelPos, c.label(), c.depth() == 0 ? floorColor.get() : shaftColor.get(), layout, false);
        }
        batch.end(event.graphics);
    }
}
