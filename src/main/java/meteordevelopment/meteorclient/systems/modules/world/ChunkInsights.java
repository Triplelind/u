/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.ChunkUnloadingEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicLong;

/** Incrementally indexes evidence in loaded chunks; none of the clues prove who made a structure. */
public class ChunkInsights extends Module {
    private static final Map<Block, Boolean> STORAGE_TYPES = new IdentityHashMap<>();
    private static final Map<Block, Boolean> BUILDING_MATERIALS = new IdentityHashMap<>();
    private static final int MIN_BUILDING_MATERIALS = 8;
    private static final Kind[] ACTIVITY_LABEL_ORDER = { Kind.STORAGE, Kind.BUILD, Kind.CIRCUIT, Kind.FARM, Kind.BUILDING_MATERIAL,
        Kind.DEEP_TUNNEL, Kind.TUNNEL, Kind.COVERED, Kind.SHAFT, Kind.LIGHT, Kind.WATER };
    private final ChunkCircleGeometry circleGeometry = new ChunkCircleGeometry();
    private final SettingGroup general = settings.getDefaultGroup();
    private final SettingGroup display = settings.createGroup("Display");
    private final SettingGroup colors = settings.createGroup("Colors");

    private final Setting<View> view = general.add(new EnumSetting.Builder<View>()
        .name("view").description("Choose activity clues, underground points of interest, or storage.")
        .defaultValue(View.Activity).build());
    private final Setting<Integer> budget = general.add(new IntSetting.Builder()
        .name("blocks-per-tick").description("Maximum block positions scanned per client tick.")
        .defaultValue(8192).range(256, 65536).sliderRange(256, 32768).build());
    private final Setting<Integer> markerLimit = general.add(new IntSetting.Builder()
        .name("markers-per-kind-per-chunk").description("Maximum drawn examples of each kind per chunk; scores still count every match. Rescans loaded chunks when changed.")
        .defaultValue(64).range(1, 2048).sliderRange(1, 256).onChanged(_ -> rescanAll()).build());
    private final Setting<Integer> minimumScore = general.add(new IntSetting.Builder()
        .name("minimum-activity-score").description("Only mark chunks with at least this heuristic score. Natural structures can also score.")
        .defaultValue(3).range(0, 100).sliderRange(0, 30).visible(() -> view.get() == View.Activity).build());
    private final Setting<Boolean> persistClues = general.add(new BoolSetting.Builder()
        .name("save-clues-locally").description("Keep remembered clues on this device per world and dimension. Old clues may have changed.")
        .defaultValue(false).onChanged(enabled -> {
            if (!isActive()) return;
            if (enabled) startClueCache();
            else stopClueCache();
        }).build());
    private final Setting<Boolean> baseLeads = general.add(new BoolSetting.Builder()
        .name("base-leads").description("Combine nearby loaded evidence into ranked leads. Enable Cleared Areas to include measured floors; generated structures can still match.")
        .defaultValue(false).onChanged(_ -> resetBaseLeads()).build());
    private final Setting<Boolean> mobs = general.add(new BoolSetting.Builder()
        .name("tracked-mobs").description("Outline currently tracked mobs in activity view.")
        .defaultValue(true).visible(() -> view.get() == View.Activity).build());
    private final Setting<Boolean> deepTunnels = general.add(new BoolSetting.Builder()
        .name("deepslate-tunnels").description("Look for narrow passages in received deepslate. Natural caves can match.")
        .defaultValue(true).onChanged(_ -> rescanAll()).build());
    private final Setting<Detail> detail = display.add(new EnumSetting.Builder<Detail>()
        .name("display-detail").description("Summary explains findings in plain language. Expert adds scan counts, coordinates and evidence counts.")
        .defaultValue(Detail.Summary).build());
    private final Setting<Boolean> packetCounter = display.add(new BoolSetting.Builder()
        .name("packet-counter").description("Shows the scan summary. Expert detail also shows the received packet count.")
        .defaultValue(true).build());
    private final Setting<Boolean> labels = display.add(new BoolSetting.Builder()
        .name("clue-labels").description("Labels each detected pattern or point of interest once per chunk.")
        .defaultValue(true).build());
    private final Setting<Boolean> activityGrid = display.add(new BoolSetting.Builder()
        .name("activity-grid").description("Show nearby loaded chunk clue scores and scan status; scores are not proof of a base.")
        .defaultValue(false).visible(() -> view.get() == View.Activity).build());
    private final Setting<Integer> gridX = display.add(new IntSetting.Builder()
        .name("activity-grid-x").description("Grid distance from the left edge.")
        .defaultValue(4).range(0, 4096).sliderRange(0, 800).visible(activityGrid::get).build());
    private final Setting<Integer> gridY = display.add(new IntSetting.Builder()
        .name("activity-grid-y").description("Grid distance from the top edge.")
        .defaultValue(90).range(0, 4096).sliderRange(0, 800).visible(activityGrid::get).build());
    private final Setting<Boolean> leadOverlay = display.add(new BoolSetting.Builder()
        .name("base-lead-overlay").description("Show recent combined base clues in the world; requires Base Leads.")
        .defaultValue(true).visible(baseLeads::get).onChanged(_ -> invalidateBaseLeadOverlay()).build());
    private final Setting<Boolean> focusBaseLeads = display.add(new BoolSetting.Builder()
        .name("focus-base-leads").description("When a base lead is on screen, hide ordinary chunk and clue markers in activity view.")
        .defaultValue(true).visible(() -> baseLeads.get() && leadOverlay.get()).build());
    private final Setting<Boolean> declutterLabels = display.add(new BoolSetting.Builder()
        .name("declutter-labels").description("Keep labels near their markers and hide overlapping labels. Markers remain visible.")
        .defaultValue(true).visible(labels::get).build());
    private final Setting<Boolean> avoidHudLabels = display.add(new BoolSetting.Builder()
        .name("labels-avoid-hud").description("Keeps decluttered labels out of visible chat and notifications.")
        .defaultValue(true).visible(() -> labels.get() && declutterLabels.get()).build());
    private final Setting<Boolean> vaultPreview = display.add(new BoolSetting.Builder()
        .name("vault-preview").description("In expert labels, show the displayed vault item when received. This is a preview, not a guaranteed reward.")
        .defaultValue(true).visible(() -> detail.get() == Detail.Expert && labels.get()).build());
    private final Setting<Boolean> allTrialStates = display.add(new BoolSetting.Builder()
        .name("all-trial-states").description("Show one label per distinct trial state and variant in each chunk. This can be dense.")
        .defaultValue(false).visible(() -> detail.get() == Detail.Expert && labels.get()).build());
    private final Setting<MarkerStyle> markerStyle = display.add(new EnumSetting.Builder<MarkerStyle>()
        .name("marker-style").description("Atlas uses softened corners and broken rings; Classic uses continuous outlines.")
        .defaultValue(MarkerStyle.Atlas).build());
    private final Setting<Boolean> subtleContext = display.add(new BoolSetting.Builder()
        .name("subtle-context-markers").description("Use smaller shapes for water, lights, and crafted blocks. Disable for full boxes.")
        .defaultValue(true).build());
    private final Setting<Boolean> borders = display.add(new BoolSetting.Builder()
        .name("chunk-borders").description("Draws matching chunk borders at the chosen height.")
        .defaultValue(true).build());
    private final Setting<Boolean> circles = display.add(new BoolSetting.Builder()
        .name("circles").description("Draws a circle around matching chunk centers.")
        .defaultValue(true).build());
    private final Setting<Double> radius = display.add(new DoubleSetting.Builder()
        .name("circle-radius").description("Radius of the chunk marker circle in blocks.")
        .defaultValue(10).range(0.5, 128).sliderRange(1, 32).visible(circles::get).build());
    private final Setting<Integer> segments = display.add(new IntSetting.Builder()
        .name("circle-segments").description("Number of lines used for each circle.")
        .defaultValue(24).range(3, 128).sliderRange(3, 64).visible(circles::get).build());
    private final Setting<Boolean> customHeight = display.add(new BoolSetting.Builder()
        .name("custom-y").description("Place chunk borders and circles at a fixed Y instead of the player's Y.")
        .defaultValue(false).build());
    private final Setting<Integer> markerY = display.add(new IntSetting.Builder()
        .name("marker-y").description("Y level for chunk borders and circles.")
        .defaultValue(64).range(-2048, 2048).sliderRange(-64, 320).visible(customHeight::get).build());
    private final Setting<SettingColor> chunkColor = colors.add(new ColorSetting.Builder().name("chunk-color").description("Chunk border and circle color.").defaultValue(new SettingColor(70, 180, 255, 220)).build());
    private final Setting<SettingColor> activityColor = colors.add(new ColorSetting.Builder().name("activity-color").description("Crafted blocks and possible tunnel, path and shaft clues.").defaultValue(new SettingColor(255, 174, 55, 220)).build());
    private final Setting<SettingColor> lightColor = colors.add(new ColorSetting.Builder().name("light-color").description("Recognized light source color.").defaultValue(new SettingColor(255, 245, 100, 220)).build());
    private final Setting<SettingColor> waterColor = colors.add(new ColorSetting.Builder().name("water-color").description("Water source color.").defaultValue(new SettingColor(50, 150, 255, 180)).build());
    private final Setting<SettingColor> poiColor = colors.add(new ColorSetting.Builder().name("poi-color").description("Spawner, geode and ancient debris color.").defaultValue(new SettingColor(190, 110, 255, 230)).build());
    private final Setting<SettingColor> storageColor = colors.add(new ColorSetting.Builder().name("storage-color").description("Storage block color.").defaultValue(new SettingColor(80, 255, 145, 230)).build());
    private final Setting<SettingColor> mobColor = colors.add(new ColorSetting.Builder().name("mob-color").description("Tracked mob color.").defaultValue(new SettingColor(255, 100, 100, 220)).build());

    private final BaseCandidateHistory candidates = new BaseCandidateHistory(256);
    private final BoundaryClues.Index boundaryClues = new BoundaryClues.Index();
    private final Map<ChunkPos, Work> work = new HashMap<>();
    private final Map<ChunkPos, Result> results = new HashMap<>();
    private final Map<ChunkPos, BaseLeadClusters.Snapshot> leadCells = new HashMap<>();
    private final ArrayDeque<Work> queue = new ArrayDeque<>();
    private final AtomicLong packets = new AtomicLong();
    private final Vector3d labelPos = new Vector3d();
    private final WorldMarkerLabelLayout labelLayout = new WorldMarkerLabelLayout();
    private final BaseLeadOverlay leadOverlayState = new BaseLeadOverlay();
    private final BaseLeadComputation leadComputation = new BaseLeadComputation();
    private SurveyFilter surveyFilter;
    private final BaseLeadComputation surveyComputation = new BaseLeadComputation(
        (snapshots, floors) -> BaseLeadClusters.find(snapshots, floors, surveyFilter::matches));
    private final Vector3d leadProjection = new Vector3d();
    private final Color atlasBase = new Color();
    private final Color atlasBright = new Color();
    private final Color atlasFade = new Color();
    private ClientLevel level;
    private Work active;
    private boolean seed;
    private int cleanupTicks, cacheTicks;
    private BaseCandidateStore clueStore;
    private List<BaseCandidateHistory.Candidate> savedClues = List.of();
    private boolean clueCacheFailed;

    public ChunkInsights() {
        super(Categories.World, "chunk-insights", "Finds possible activity, underground features, and storage in received chunks.");
    }

    @Override
    public void onActivate() {
        clear();
        level = mc.level;
        seed = true;
        if (persistClues.get()) startClueCache();
    }

    @Override
    public void onDeactivate() { clear(); }

    @EventHandler
    private void onLeave(GameLeftEvent event) { clear(); }

    private void clear() {
        stopClueCache();
        work.clear(); results.clear(); leadCells.clear(); candidates.clear(); boundaryClues.clear(); queue.clear(); active = null; level = null;
        leadOverlayState.reset();
        leadComputation.clear();
        surveyComputation.clear();
        surveyFilter = null;
        packets.set(0); cleanupTicks = 0; seed = false;
    }

    private void startClueCache() {
        if (clueStore != null || clueCacheFailed || level == null || level != mc.level) return;
        String world;
        if (mc.isLocalServer()) {
            world = Utils.getWorldName();
            if (world.isBlank() || world.equals("FAILED_BECAUSE_LEFT_WORLD")) return;
            world = "single:" + world;
        } else {
            var server = mc.getCurrentServer();
            // Realm identity is not unique in the existing world-name helper.
            if (server == null) return;
            if (server.isRealm()) {
                clueCacheFailed = true;
                warning("Local clue caching is unavailable for Realms.");
                return;
            }
            if (server.ip == null || server.ip.isBlank()) return;
            world = "server:" + server.ip.toLowerCase(java.util.Locale.ROOT);
        }
        BaseCandidateStore store = new BaseCandidateStore(MeteorClient.FOLDER.toPath().resolve("chunk-insights"), world,
            level.dimension().identifier().toString());
        try {
            List<BaseCandidateHistory.Candidate> loaded = store.read();
            List<BaseCandidateHistory.Candidate> live = candidates.snapshot();
            candidates.clear();
            for (var candidate : loaded) candidates.observe(candidate.chunk(), candidate, candidate.preview());
            for (var candidate : live) candidates.observe(candidate.chunk(), candidate, candidate.preview());
            clueStore = store;
            savedClues = loaded;
        } catch (IOException e) {
            clueCacheFailed = true;
            MeteorClient.LOG.error("Could not load the local Chunk Insights cache", e);
            warning("Could not load the local clue cache; it will not be overwritten.");
        }
    }

    private void flushClueCache() {
        if (clueStore == null) return;
        List<BaseCandidateHistory.Candidate> snapshot = candidates.snapshot();
        if (snapshot.equals(savedClues)) return;
        try {
            clueStore.write(snapshot);
            savedClues = snapshot;
        } catch (IOException e) {
            MeteorClient.LOG.error("Could not save the local Chunk Insights cache", e);
            warning("Could not save local clues; check the client log.");
            clueCacheFailed = true;
            clueStore = null;
        }
    }

    private void stopClueCache() {
        flushClueCache();
        clueStore = null; savedClues = List.of(); cacheTicks = 0; clueCacheFailed = false;
    }

    private void checkLevel() {
        if (level != mc.level) {
            clear();
            level = mc.level;
            seed = true;
        }
    }

    @EventHandler
    private void onPacket(PacketEvent.Receive event) { packets.incrementAndGet(); }

    @EventHandler
    private void onChunk(ChunkDataEvent event) {
        checkLevel();
        if (level == null) return;
        // A full packet can replace a chunk in place while a scan is in progress.
        ChunkPos pos = event.chunk().getPos();
        removeLeadCells(pos);
        leadOverlayState.chunkChanged(pos);
        boundaryClues.invalidate(pos);
        Work old = work.remove(pos);
        if (old != null) {
            queue.remove(old);
            if (active == old) active = null;
        }
        results.remove(pos);
        previewStorage(event.chunk(), null, null);
        schedule(event.chunk());
        if (deepTunnels.get()) scheduleNeighbors(event.chunk().getPos(), -1, 1, -1, 1);
    }

    @EventHandler
    private void onBlock(BlockUpdateEvent event) {
        if (mc.level == null || event.oldState == null || event.oldState == event.newState) return;
        checkLevel();
        ChunkPos pos = new ChunkPos(event.pos.getX() >> 4, event.pos.getZ() >> 4);
        if (removeLeadCells(pos) || clearedAreaActive()) leadOverlayState.chunkChanged(pos);
        LevelChunk chunk = loaded(pos);
        int edgeX = event.pos.getX() & 15, edgeZ = event.pos.getZ() & 15;
        if ((edgeX < 4 || edgeX >= 12 || edgeZ < 4 || edgeZ >= 12)
            && boundaryType(event.oldState.getBlock()) != boundaryType(event.newState.getBlock())) {
            boundaryClues.invalidate(pos);
        }
        if (chunk != null) {
            Result previous = results.get(pos);
            if ((previous == null || previous.partial)
                && (isStorage(event.oldState.getBlock()) || isStorage(event.newState.getBlock()))) {
                previewStorage(chunk, event.pos, event.newState);
            }
            schedule(chunk);
        }
        if (deepTunnels.get() && event.pos.getY() <= 1) {
            int x = event.pos.getX() & 15, z = event.pos.getZ() & 15, reach = DeepTunnelDetector.NEIGHBOR_REACH;
            scheduleNeighbors(pos, x < reach ? -1 : 0, x >= 16 - reach ? 1 : 0,
                z < reach ? -1 : 0, z >= 16 - reach ? 1 : 0);
        }
    }

    @EventHandler
    private void onChunkUnloading(ChunkUnloadingEvent event) {
        if (level == null || level != mc.level) return;
        ChunkPos pos = event.chunk().getPos();
        Work existing = work.get(pos);
        if (existing != null && existing.chunk == event.chunk()) removeLeadCells(pos);
        // A cleared-floor observation can also depend on this chunk.
        if (existing == null || existing.chunk == event.chunk() || clearedAreaActive()) leadOverlayState.chunkChanged(pos);
    }

    private void previewStorage(LevelChunk chunk, BlockPos changed, BlockState newState) {
        Map<BlockPos, BlockState> observations = new HashMap<>();
        for (var entity : chunk.getBlockEntities().values()) {
            if (entity.isRemoved()) continue;
            BlockPos pos = entity.getBlockPos();
            BlockState state = chunk.getBlockState(pos);
            if (entity.getType().isValid(state)) observations.put(pos.immutable(), state);
        }
        if (changed != null) observations.put(changed.immutable(), newState);
        Result preview = storagePreview(chunk.getPos(), observations, markerLimit.get());
        if (preview == null) results.remove(chunk.getPos());
        else results.put(chunk.getPos(), preview);
        remember(chunk.getPos(), preview, true);
    }

    static Result storagePreview(ChunkPos pos, Map<BlockPos, BlockState> observations, int limit) {
        List<Marker> markers = new ArrayList<>();
        int storage = 0;
        for (var observation : observations.entrySet()) {
            if (!isStorage(observation.getValue().getBlock())) continue;
            storage++;
            if (markers.size() < limit) markers.add(new Marker(observation.getKey().immutable(), Kind.STORAGE));
        }
        if (storage == 0) return null;
        return new Result(pos, List.copyOf(markers), storage * 5, storage, 0, Map.of(Kind.STORAGE, storage), true);
    }

    private void scheduleNeighbors(ChunkPos pos, int minX, int maxX, int minZ, int maxZ) {
        for (int dx = minX; dx <= maxX; dx++) {
            for (int dz = minZ; dz <= maxZ; dz++) {
                if (dx == 0 && dz == 0) continue;
                LevelChunk neighbor = loaded(new ChunkPos(pos.x() + dx, pos.z() + dz));
                if (neighbor != null) schedule(neighbor);
            }
        }
    }

    private LevelChunk loaded(ChunkPos pos) {
        return level == null ? null : level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false);
    }

    private boolean removeLeadCells(ChunkPos pos) {
        if (leadCells.remove(pos) == null) return false;
        leadComputation.clear();
        return true;
    }

    private void schedule(LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        Work entry = work.get(pos);
        if (entry != null && entry.chunk == chunk) {
            if (entry == active) entry.dirty = true;
            else if (!entry.queued) { entry.queued = true; queue.addLast(entry); }
            return;
        }
        // A fresh chunk may already have a storage preview; discard results only on replacement.
        if (entry != null) { boundaryClues.invalidate(pos); removeLeadCells(pos); leadOverlayState.chunkChanged(pos); }
        prepareScheduledResult(results, pos, entry != null);
        entry = new Work(chunk);
        entry.queued = true;
        work.put(pos, entry);
        queue.addLast(entry);
    }

    static void prepareScheduledResult(Map<ChunkPos, Result> results, ChunkPos pos, boolean replacing) {
        if (replacing) results.remove(pos);
    }

    private void resetBaseLeads() {
        leadComputation.clear();
        surveyComputation.clear();
        surveyFilter = null;
        invalidateBaseLeadOverlay();
        leadCells.clear();
        rescanAll();
    }

    private void rescanAll() {
        if (mc.level == null || !isActive()) return;
        for (ChunkAccess chunk : Utils.chunks()) if (chunk instanceof LevelChunk loaded) schedule(loaded);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        checkLevel();
        if (level == null) return;
        if (persistClues.get() && clueStore == null && !clueCacheFailed) startClueCache();
        if (clueStore != null && ++cacheTicks >= 100) { cacheTicks = 0; flushClueCache(); }
        if (seed) {
            seed = false;
            List<LevelChunk> chunks = new ArrayList<>();
            for (ChunkAccess chunk : Utils.chunks()) if (chunk instanceof LevelChunk loaded) chunks.add(loaded);
            if (mc.player != null) {
                double playerX = mc.player.getX(), playerZ = mc.player.getZ();
                chunks.sort(Comparator.comparingDouble(chunk -> {
                    double dx = chunk.getPos().getMiddleBlockX() - playerX, dz = chunk.getPos().getMiddleBlockZ() - playerZ;
                    return dx * dx + dz * dz;
                }));
            }
            for (LevelChunk chunk : chunks) {
                if (!results.containsKey(chunk.getPos())) previewStorage(chunk, null, null);
                schedule(chunk);
            }
        }
        if (++cleanupTicks >= 20) {
            cleanupTicks = 0;
            List<ChunkPos> unloaded = new ArrayList<>();
            work.entrySet().removeIf(entry -> {
                if (loaded(entry.getKey()) == entry.getValue().chunk) return false;
                unloaded.add(entry.getKey());
                return true;
            });
            for (ChunkPos pos : unloaded) { results.remove(pos); removeLeadCells(pos); boundaryClues.invalidate(pos); leadOverlayState.chunkChanged(pos); }
            if (deepTunnels.get()) for (ChunkPos pos : unloaded) scheduleNeighbors(pos, -1, 1, -1, 1);
            queue.removeIf(entry -> work.get(entry.chunk.getPos()) != entry);
        }
        int remaining = budget.get();
        while (remaining > 0) {
            if (active == null) {
                active = queue.pollFirst();
                if (active == null) break;
                active.queued = false;
                if (work.get(active.chunk.getPos()) != active || loaded(active.chunk.getPos()) != active.chunk) { active = null; continue; }
                active.begin(markerLimit.get());
            }
            if (work.get(active.chunk.getPos()) != active || loaded(active.chunk.getPos()) != active.chunk) { active = null; continue; }
            remaining -= active.scan(remaining);
            if (active.done()) {
                Result result = active.finish();
                results.put(active.chunk.getPos(), result);
                if (!active.dirty) {
                    remember(active.chunk.getPos(), result, false);
                    if (baseLeads.get() && active.leadScan != null) {
                        var snapshot = active.leadScan.snapshot();
                        if (!snapshot.equals(leadCells.put(active.chunk.getPos(), snapshot))) {
                            leadComputation.clear();
                            leadOverlayState.chunkChanged(active.chunk.getPos());
                        }
                    }
                    for (var hit : boundaryClues.update(active.boundaryScan)) rememberBoundary(hit);
                }
                Work finished = active;
                active = null;
                if (finished.dirty) { finished.dirty = false; finished.queued = true; queue.addLast(finished); }
            }
        }
        leadOverlayState.tick(wantsBaseLeadOverlay() && view.get() == View.Activity, clearedAreaActive(), this::currentBaseLeads);
    }

    private void remember(ChunkPos pos, Result result, boolean preview) {
        BaseCandidateHistory.Candidate candidate = null;
        if (result != null) for (Marker marker : result.markers) {
            BaseCandidateHistory.Evidence evidence = switch (marker.kind) {
                case STORAGE -> BaseCandidateHistory.Evidence.STORAGE;
                case BUILD -> BaseCandidateHistory.Evidence.FIXTURE;
                case CIRCUIT -> BaseCandidateHistory.Evidence.CIRCUIT;
                case FARM -> BaseCandidateHistory.Evidence.FARM;
                case BUILDING_MATERIAL -> BaseCandidateHistory.Evidence.BUILDING;
                default -> null;
            };
            if (evidence != null && (candidate == null || evidence.priority > candidate.evidence().priority)) {
                candidate = new BaseCandidateHistory.Candidate(pos, marker.pos, evidence, result.score, preview);
            }
        }
        candidates.observeChunk(pos, candidate, preview);
    }

    static BaseCandidateHistory.Candidate boundaryCandidate(BoundaryClues.Hit hit) {
        BaseCandidateHistory.Evidence evidence = switch (hit.type()) {
            case BUILDING -> BaseCandidateHistory.Evidence.BOUNDARY_BUILDING;
            case FARM -> BaseCandidateHistory.Evidence.BOUNDARY_FARM;
            case CIRCUIT -> BaseCandidateHistory.Evidence.BOUNDARY_CIRCUIT;
        };
        BlockPos pos = hit.pos();
        return new BaseCandidateHistory.Candidate(new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4), pos, evidence, 3, false);
    }

    private void rememberBoundary(BoundaryClues.Hit hit) {
        candidates.observeBoundary(boundaryCandidate(hit));
    }

    enum Kind { BUILD, BUILDING_MATERIAL, CIRCUIT, FARM, LIGHT, WATER, TUNNEL, DEEP_TUNNEL, COVERED, SHAFT, SPAWNER, SPIDER, TRIAL_SPAWNER, VAULT, GEODE, DEBRIS, STORAGE }
    private record Marker(BlockPos pos, Kind kind) {}

    static final class Result {
        final ChunkPos pos;
        final List<Marker> markers;
        final int score, storage, poi;
        final boolean partial;
        final Map<Kind, Integer> evidence;
        Result(ChunkPos pos, List<Marker> markers, int score, int storage, int poi, Map<Kind, Integer> evidence, boolean partial) {
            this.pos = pos; this.markers = markers; this.score = score; this.storage = storage; this.poi = poi;
            this.evidence = Map.copyOf(evidence); this.partial = partial;
        }
    }

    private final class Work implements DeepTunnelDetector.Blocks {
        final LevelChunk chunk;
        boolean queued, dirty;
        int section, offset, limit, built, materials, lights, cobble, tunnels, deepTunnelCount, covered, shafts, storage, poi, amethyst;
        BlockPos geode, firstMaterial;
        BaseClues baseClues;
        BaseLeadClusters.Accumulator leadScan;
        BoundaryClues.Scan boundaryScan;
        List<Marker> markers;
        EnumMap<Kind, Integer> counts;
        final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

        Work(LevelChunk chunk) { this.chunk = chunk; }
        void begin(int limit) {
            section = offset = built = materials = lights = cobble = tunnels = deepTunnelCount = covered = shafts = storage = poi = amethyst = 0;
            leadScan = baseLeads.get()
                ? new BaseLeadClusters.Accumulator(BaseLeadClusters.capacityForSections(chunk.getSections().length)) : null;
            geode = firstMaterial = null; baseClues = new BaseClues(); boundaryScan = new BoundaryClues.Scan(chunk.getPos()); this.limit = limit; markers = new ArrayList<>(); counts = new EnumMap<>(Kind.class);
        }
        boolean done() { return section >= chunk.getSections().length; }
        int scan(int budget) {
            int used = 0;
            LevelChunkSection[] sections = chunk.getSections();
            while (used < budget && section < sections.length) {
                LevelChunkSection part = sections[section];
                boolean scanDeepAir = deepTunnels.get() && (chunk.getSectionYFromSectionIndex(section) << 4) < 0;
                if (offset == 0 && (part.hasOnlyAir() || !part.maybeHas(state -> interesting(state) || scanDeepAir && state.isAir()))) {
                    section++; used++; continue;
                }
                int localX = offset & 15, localZ = (offset >> 4) & 15, localY = offset >> 8;
                int y = (chunk.getSectionYFromSectionIndex(section) << 4) + localY;
                cursor.set(chunk.getPos().getMinBlockX() + localX, y, chunk.getPos().getMinBlockZ() + localZ);
                BlockState state = part.getBlockState(localX, localY, localZ);
                inspect(state, localX, localZ);
                offset++; used++;
                if (offset == 4096) { offset = 0; section++; }
            }
            return used;
        }
        void add(Kind kind) {
            int n = counts.getOrDefault(kind, 0);
            if (n < limit) markers.add(new Marker(cursor.immutable(), kind));
            counts.put(kind, n + 1);
        }
        void inspect(BlockState state, int localX, int localZ) {
            Block block = state.getBlock();
            if (leadScan != null) observeLeadBlock(leadScan, block, cursor);
            if (deepTunnels.get() && state.isAir() && cursor.getY() < 0 && cursor.getY() > level.getMinY()
                && cursor.getY() + 2 <= level.getMaxY()
                && DeepTunnelDetector.startsAt(this, cursor.getX(), cursor.getY(), cursor.getZ(),
                    chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockX() + 15,
                    chunk.getPos().getMinBlockZ(), chunk.getPos().getMinBlockZ() + 15)) {
                deepTunnelCount++; add(Kind.DEEP_TUNNEL);
            }
            baseClues.observe(block, cursor);
            if (localX < 4 || localX >= 12 || localZ < 4 || localZ >= 12) {
                BoundaryClues.Type type = boundaryType(block);
                if (type != null) boundaryScan.observe(type, cursor);
            }
            if (isStorage(block)) { storage++; add(Kind.STORAGE); }
            if (isLight(block)) { lights++; add(Kind.LIGHT); }
            if (isCrafted(block)) { built++; add(Kind.BUILD); }
            if (isBuildingMaterial(block)) {
                materials++;
                if (firstMaterial == null) firstMaterial = cursor.immutable();
            }
            if (block == Blocks.WATER && state.getFluidState().isSource()) add(Kind.WATER);
            if (block == Blocks.ANCIENT_DEBRIS) { poi++; add(Kind.DEBRIS); }
            if (TrialChamberInfo.isTrialSpawner(state)) { poi++; add(Kind.TRIAL_SPAWNER); }
            if (TrialChamberInfo.isVault(state)) { poi++; add(Kind.VAULT); }
            if (block == Blocks.AMETHYST_BLOCK || block == Blocks.BUDDING_AMETHYST) { amethyst++; if (geode == null) geode = cursor.immutable(); }
            if (block == Blocks.SPAWNER) {
                poi++;
                Kind kind = Kind.SPAWNER;
                if (chunk.getBlockEntity(cursor) instanceof SpawnerBlockEntity spawner) {
                    Entity entity = spawner.getSpawner().getOrCreateDisplayEntity(level, cursor);
                    if (entity != null && (entity.getType() == EntityTypes.SPIDER || entity.getType() == EntityTypes.CAVE_SPIDER)) kind = Kind.SPIDER;
                }
                add(kind);
            }
            if (block == Blocks.COBBLESTONE || block == Blocks.MOSSY_COBBLESTONE) {
                cobble++;
                if (localX > 0 && localX < 15 && localZ > 0 && localZ < 15 && cursor.getY() > level.getMinY() + 2 && cursor.getY() < level.getMinY() + level.dimensionType().height() - 3) {
                    int x = cursor.getX(), y = cursor.getY(), z = cursor.getZ();
                    if (air(x, y + 1, z) && air(x, y + 2, z) && solid(x, y + 3, z)) {
                        if ((solid(x - 1, y + 1, z) && solid(x + 1, y + 1, z) && air(x, y + 1, z - 1) && air(x, y + 1, z + 1))
                            || (solid(x, y + 1, z - 1) && solid(x, y + 1, z + 1) && air(x - 1, y + 1, z) && air(x + 1, y + 1, z))) {
                            tunnels++; add(Kind.TUNNEL);
                        } else { covered++; add(Kind.COVERED); }
                    }
                    for (Direction dir : Direction.Plane.HORIZONTAL) {
                        int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
                        if (air(nx, y, nz) && air(nx, y - 1, nz) && air(nx, y - 2, nz)) { shafts++; add(Kind.SHAFT); break; }
                    }
                }
            }
        }
        private BlockState probeState(int x, int y, int z) {
            int cx = x >> 4, cz = z >> 4;
            LevelChunk source = cx == chunk.getPos().x() && cz == chunk.getPos().z() ? chunk : loaded(new ChunkPos(cx, cz));
            return source == null ? null : source.getBlockState(probe.set(x, y, z));
        }
        public boolean air(int x, int y, int z) {
            BlockState state = probeState(x, y, z);
            return state != null && state.isAir();
        }
        public boolean solid(int x, int y, int z) {
            BlockState state = chunk.getBlockState(probe.set(x, y, z));
            return !state.isAir() && state.getFluidState().isEmpty();
        }
        public boolean solidWall(int x, int y, int z) {
            BlockState state = probeState(x, y, z);
            return state != null && state.isSolid();
        }
        public boolean deepFloor(int x, int y, int z) {
            BlockState floor = probeState(x, y, z);
            return floor != null && (floor.is(Blocks.DEEPSLATE) || floor.is(Blocks.COBBLED_DEEPSLATE));
        }
        Result finish() {
            if (amethyst >= 20 && geode != null) { markers.add(new Marker(geode, Kind.GEODE)); counts.put(Kind.GEODE, 1); poi++; }
            if (materials >= MIN_BUILDING_MATERIALS && firstMaterial != null) {
                markers.add(new Marker(firstMaterial, Kind.BUILDING_MATERIAL));
                counts.put(Kind.BUILDING_MATERIAL, materials);
            }
            if (baseClues.circuitMarker() != null) {
                markers.add(new Marker(baseClues.circuitMarker(), Kind.CIRCUIT));
                counts.put(Kind.CIRCUIT, baseClues.circuits());
            }
            if (baseClues.farmMarker() != null) {
                markers.add(new Marker(baseClues.farmMarker(), Kind.FARM));
                counts.put(Kind.FARM, baseClues.crops());
            }
            int score = scoreEvidence(storage, built, lights, cobble, tunnels, deepTunnelCount, covered, shafts)
                + materialScore(materials) + baseClues.score();
            return new Result(chunk.getPos(), List.copyOf(markers), score, storage, poi, counts, false);
        }
    }

    static void observeLeadBlock(BaseLeadClusters.Accumulator scan, Block block, BlockPos pos) {
        if (block == Blocks.SPAWNER || block == Blocks.TRIAL_SPAWNER || block == Blocks.VAULT)
            scan.observe(BaseLeadClusters.Kind.GENERATED, pos);
        if (isStorage(block)) scan.observe(BaseLeadClusters.Kind.STORAGE, pos);
        else if (isCrafted(block)) scan.observe(BaseLeadClusters.Kind.STATION, pos);
        else if (BaseClues.isCircuit(block)) scan.observe(BaseLeadClusters.Kind.REDSTONE, pos);
        else if (BaseClues.isCrop(block)) scan.observe(BaseLeadClusters.Kind.FARM, pos);
        else if (isBuildingMaterial(block)) scan.observe(BaseLeadClusters.Kind.BUILDING, pos);
        else if (block == Blocks.TORCH || block == Blocks.WALL_TORCH || block == Blocks.SOUL_TORCH || block == Blocks.SOUL_WALL_TORCH)
            scan.observe(BaseLeadClusters.Kind.LIGHT, pos);
    }

    static int scoreEvidence(int storage, int built, int lights, int cobble, int tunnels, int deepTunnels, int covered, int shafts) {
        // Repeated cave patterns are less informative than actual storage or workstations.
        return storage * 5 + built * 3 + lights * 2 + Math.min(cobble / 4, 4)
            + Math.min(tunnels * 2, 4) + Math.min(deepTunnels * 3, 6)
            + Math.min(covered, 2) + Math.min(shafts * 2, 2);
    }

    static int materialScore(int materials) {
        // Generated structures can contain these blocks too; bound their contribution.
        return materials >= MIN_BUILDING_MATERIALS ? 3 : 0;
    }

    static boolean interesting(BlockState state) {
        Block b = state.getBlock();
        return isStorage(b) || isLight(b) || isCrafted(b) || isBuildingMaterial(b) || BaseClues.isCircuit(b) || BaseClues.isCrop(b) || b == Blocks.COBBLESTONE || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.WATER
            || b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER || b == Blocks.VAULT || b == Blocks.ANCIENT_DEBRIS || b == Blocks.AMETHYST_BLOCK || b == Blocks.BUDDING_AMETHYST;
    }
    private static BoundaryClues.Type boundaryType(Block block) {
        if (BaseClues.isCircuit(block)) return BoundaryClues.Type.CIRCUIT;
        if (BaseClues.isCrop(block)) return BoundaryClues.Type.FARM;
        if (isBuildingMaterial(block)) return BoundaryClues.Type.BUILDING;
        return null;
    }
    static boolean isStorage(Block b) {
        return STORAGE_TYPES.computeIfAbsent(b, block -> {
            BlockState state = block.defaultBlockState();
            if (!state.hasBlockEntity()) return false;
            return block == Blocks.ENDER_CHEST || block instanceof ShulkerBoxBlock || BlockEntityTypes.CHEST.isValid(state)
                || BlockEntityTypes.TRAPPED_CHEST.isValid(state) || BlockEntityTypes.BARREL.isValid(state)
                || BlockEntityTypes.HOPPER.isValid(state) || BlockEntityTypes.DROPPER.isValid(state)
                || BlockEntityTypes.DISPENSER.isValid(state) || BlockEntityTypes.CRAFTER.isValid(state)
                || BlockEntityTypes.SHELF.isValid(state);
        });
    }
    private static boolean isLight(Block b) { return b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.SOUL_TORCH || b == Blocks.SOUL_WALL_TORCH || b == Blocks.LANTERN || b == Blocks.SOUL_LANTERN || b == Blocks.REDSTONE_TORCH || b == Blocks.REDSTONE_WALL_TORCH || b == Blocks.GLOWSTONE || b == Blocks.SEA_LANTERN || b == Blocks.REDSTONE_LAMP; }
    static boolean isBuildingMaterial(Block block) {
        return BUILDING_MATERIALS.computeIfAbsent(block, b -> {
            var id = BuiltInRegistries.BLOCK.getKey(b);
            if (!id.getNamespace().equals("minecraft")) return false;
            String name = id.getPath();
            return name.endsWith("_planks") || name.equals("glass") || name.equals("glass_pane")
                || name.endsWith("_stained_glass") || name.endsWith("_stained_glass_pane")
                || name.endsWith("_concrete") || name.equals("bricks") || name.startsWith("brick_")
                || name.contains("stone_brick") || name.contains("deepslate_brick")
                || name.contains("deepslate_tile") || name.equals("quartz_block")
                || name.equals("quartz_bricks") || name.equals("quartz_pillar")
                || name.startsWith("smooth_quartz")
                || name.equals("snow_bricks") || name.startsWith("snow_brick_")
                || name.equals("packed_ice_bricks") || name.startsWith("packed_ice_brick_") || name.equals("chiseled_packed_ice")
                || name.equals("calcite_pillar") || name.equals("calcite_slab") || name.equals("calcite_stairs") || name.equals("calcite_wall")
                || name.equals("polished_calcite") || name.startsWith("polished_calcite_");
        });
    }
    static boolean isCrafted(Block b) { return b == Blocks.CRAFTING_TABLE || b == Blocks.FURNACE || b == Blocks.BLAST_FURNACE || b == Blocks.SMOKER || b == Blocks.ANVIL || b == Blocks.CHIPPED_ANVIL || b == Blocks.DAMAGED_ANVIL || b == Blocks.ENCHANTING_TABLE || b == Blocks.CARTOGRAPHY_TABLE || b == Blocks.FLETCHING_TABLE || b == Blocks.SMITHING_TABLE || b == Blocks.BREWING_STAND || b == Blocks.LECTERN || b instanceof BedBlock || b == Blocks.BEACON || b == Blocks.LODESTONE || b == Blocks.RESPAWN_ANCHOR || b == Blocks.JUKEBOX || b == Blocks.NOTE_BLOCK || b == Blocks.GRINDSTONE || b == Blocks.STONECUTTER || b == Blocks.LOOM; }

    private boolean matches(Result result) {
        return switch (view.get()) { case Activity -> result.score >= minimumScore.get(); case Underground -> result.poi > 0; case Storage -> result.storage > 0; };
    }
    private boolean matches(Kind kind) {
        return matches(view.get(), kind);
    }
    static boolean matches(View view, Kind kind) {
        return switch (view) {
            case Activity -> switch (kind) { case BUILD, BUILDING_MATERIAL, CIRCUIT, FARM, LIGHT, WATER, TUNNEL, DEEP_TUNNEL, COVERED, SHAFT, STORAGE -> true; default -> false; };
            case Underground -> kind == Kind.SPAWNER || kind == Kind.SPIDER || kind == Kind.TRIAL_SPAWNER || kind == Kind.VAULT || kind == Kind.GEODE || kind == Kind.DEBRIS;
            case Storage -> kind == Kind.STORAGE;
        };
    }
    private Color color(Kind kind) {
        return switch (kind) { case LIGHT -> lightColor.get(); case WATER -> waterColor.get(); case SPAWNER, SPIDER, TRIAL_SPAWNER, VAULT, GEODE, DEBRIS -> poiColor.get(); case STORAGE -> storageColor.get(); default -> activityColor.get(); };
    }

    private BlockState trialState(Result result, Marker marker) {
        LevelChunk chunk = loaded(result.pos);
        if (chunk == null) return null;
        BlockState state = chunk.getBlockState(marker.pos);
        if (marker.kind == Kind.TRIAL_SPAWNER && TrialChamberInfo.isTrialSpawner(state)) return state;
        if (marker.kind == Kind.VAULT && TrialChamberInfo.isVault(state)) return state;
        return null;
    }

    public boolean wantsBaseLeadOverlay() { return isActive() && baseLeads.get() && leadOverlay.get(); }

    private boolean clearedAreaActive() {
        ClearedAreas cleared = Modules.get().get(ClearedAreas.class);
        return cleared != null && cleared.isActive();
    }

    private void invalidateBaseLeadOverlay() { leadOverlayState.invalidate(); }

    private boolean onScreenLead(BaseLeadClusters.Lead lead) {
        BlockPos pos = lead.anchor();
        if (loaded(new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4)) == null) return false;
        leadProjection.set(pos.getX() + 0.5, pos.getY() + 2, pos.getZ() + 0.5);
        return NametagUtils.to2D(leadProjection, 1, false) && Double.isFinite(leadProjection.x) && Double.isFinite(leadProjection.y)
            && leadProjection.x >= 0 && leadProjection.y >= 0
            && leadProjection.x <= mc.getWindow().getWidth() && leadProjection.y <= mc.getWindow().getHeight();
    }

    private boolean focusingLeads() {
        if (!wantsBaseLeadOverlay() || !focusBaseLeads.get() || !labels.get() || storageColor.get().a == 0 || view.get() != View.Activity) return false;
        for (var lead : leadOverlayState.leads()) if (onScreenLead(lead)) return true;
        return false;
    }

    private boolean trialMarker(Marker marker) { return marker.kind == Kind.TRIAL_SPAWNER || marker.kind == Kind.VAULT; }
    private double y() { return customHeight.get() ? markerY.get() : mc.player.getY(); }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null || level != mc.level) return;
        boolean focused = focusingLeads();
        if (wantsBaseLeadOverlay() && view.get() == View.Activity) for (var lead : leadOverlayState.leads()) {
            if (!onScreenLead(lead)) continue;
            BlockPos pos = lead.anchor();
            Color color = storageColor.get();
            event.renderer.box(pos, color, color, ShapeMode.Lines, 0);
            event.renderer.line(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5,
                pos.getX() + 0.5, pos.getY() + 2, pos.getZ() + 0.5, color);
        }
        boolean drawCircles = circles.get() && !focused;
        int circleSegments = segments.get();
        if (drawCircles) circleGeometry.update(radius.get(), circleSegments);
        for (Result result : results.values()) {
            if (focused || !matches(result)) continue;
            double x = result.pos.getMinBlockX(), z = result.pos.getMinBlockZ(), y = y();
            Color line = chunkColor.get();
            boolean atlas = markerStyle.get() == MarkerStyle.Atlas;
            if (atlas) {
                atlasBase.set(line).a(line.a * 20 / 100);
                atlasBright.set(line).a(line.a * 90 / 100);
                atlasFade.set(line).a(line.a * 30 / 100);
            }
            if (borders.get()) {
                if (atlas) ChunkMarkerArt.border((x1, z1, x2, z2, accent) -> {
                    Color start = accent ? atlasBright : atlasBase;
                    event.renderer.line(x + x1, y, z + z1, x + x2, y, z + z2, start, accent ? atlasFade : start);
                });
                else {
                    event.renderer.line(x, y, z, x + 16, y, z, line); event.renderer.line(x + 16, y, z, x + 16, y, z + 16, line);
                    event.renderer.line(x + 16, y, z + 16, x, y, z + 16, line); event.renderer.line(x, y, z + 16, x, y, z, line);
                }
            }
            if (drawCircles) {
                for (int i = 0; i < circleSegments; i++) {
                    if (atlas && !ChunkMarkerArt.arcSegment(i, circleSegments)) continue;
                    double x1 = x + 8 + circleGeometry.x(i), z1 = z + 8 + circleGeometry.z(i);
                    double x2 = x + 8 + circleGeometry.x(i + 1), z2 = z + 8 + circleGeometry.z(i + 1);
                    if (atlas) event.renderer.line(x1, y, z1, x2, y, z2, (i & 1) == 0 ? atlasBright : atlasFade, (i & 1) == 0 ? atlasFade : atlasBright);
                    else event.renderer.line(x1, y, z1, x2, y, z2, line);
                }
            }
            for (Marker marker : result.markers) if (matches(marker.kind)) {
                if (trialMarker(marker) && trialState(result, marker) == null) continue;
                Color c = color(marker.kind);
                if (subtleContext.get() && (marker.kind == Kind.WATER || marker.kind == Kind.LIGHT || marker.kind == Kind.BUILD || marker.kind == Kind.BUILDING_MATERIAL)) {
                    drawContextMarker(event.renderer, marker, c);
                } else event.renderer.box(marker.pos, c, c, ShapeMode.Lines, 0);
            }
        }
        if (!focused && view.get() == View.Activity && minimumScore.get() <= 3) {
            for (var group : boundaryClues.groups().entrySet()) {
                if (loaded(group.getKey().first()) == null || loaded(group.getKey().second()) == null) continue;
                for (var hit : group.getValue()) event.renderer.box(hit.pos(), activityColor.get(), activityColor.get(), ShapeMode.Lines, 0);
            }
        }
        if (view.get() == View.Activity && mobs.get()) for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof Mob && !entity.isRemoved()) event.renderer.box(entity.getBoundingBox(), mobColor.get(), mobColor.get(), ShapeMode.Lines, 0);
        }
    }

    private static void drawContextMarker(Renderer3D renderer, Marker marker, Color color) {
        double x = marker.pos.getX() + 0.5, y = marker.pos.getY(), z = marker.pos.getZ() + 0.5;
        if (marker.kind == Kind.LIGHT) {
            renderer.line(x, y + 0.15, z, x, y + 1, z, color);
            renderer.line(x - 0.25, y + 0.8, z, x + 0.25, y + 0.8, z, color);
            renderer.line(x, y + 0.8, z - 0.25, x, y + 0.8, z + 0.25, color);
        } else if (marker.kind == Kind.WATER) {
            renderer.line(x, y + 0.95, z - 0.3, x + 0.3, y + 0.95, z, color);
            renderer.line(x + 0.3, y + 0.95, z, x, y + 0.95, z + 0.3, color);
            renderer.line(x, y + 0.95, z + 0.3, x - 0.3, y + 0.95, z, color);
            renderer.line(x - 0.3, y + 0.95, z, x, y + 0.95, z - 0.3, color);
        } else {
            renderer.line(x - 0.3, y + 0.98, z - 0.3, x + 0.3, y + 0.98, z - 0.3, color);
            renderer.line(x + 0.3, y + 0.98, z - 0.3, x + 0.3, y + 0.98, z + 0.3, color);
            renderer.line(x + 0.3, y + 0.98, z + 0.3, x - 0.3, y + 0.98, z + 0.3, color);
            renderer.line(x - 0.3, y + 0.98, z + 0.3, x - 0.3, y + 0.98, z - 0.3, color);
        }
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (mc.player == null || level != mc.level) return;
        labelLayout.clear();
        if (labels.get() && declutterLabels.get() && avoidHudLabels.get()) WorldMarkerHudSpace.reserve(labelLayout, event.graphics);
        if (activityGrid.get() && view.get() == View.Activity && !mc.gameRenderer.gameRenderState().guiRenderState.isHudHidden) drawActivityGrid(event);
        boolean reserveSummary = labels.get() && declutterLabels.get() && packetCounter.get();
        if (reserveSummary) drawSummary(event);
        if (labels.get()) {
            boolean focused = focusingLeads();
            if (wantsBaseLeadOverlay() && view.get() == View.Activity) {
                int visible = 0;
                for (var lead : leadOverlayState.leads()) {
                    if (!onScreenLead(lead)) continue;
                    BlockPos pos = lead.anchor();
                    int distance = (int) Math.round(Math.sqrt(pos.distToCenterSqr(mc.player.position())));
                    drawLabel(event, BaseLeadOverlay.label(lead, distance), pos.getX() + 0.5, pos.getY() + 2, pos.getZ() + 0.5, storageColor.get());
                    if (++visible == 8) break;
                }
            }
            if (!focused && view.get() == View.Activity && minimumScore.get() <= 3) {
                for (var group : boundaryClues.groups().entrySet()) {
                    if (loaded(group.getKey().first()) == null || loaded(group.getKey().second()) == null) continue;
                    for (var hit : group.getValue()) {
                        String label = detail.get() == Detail.Expert ? hit.type().label + " (" + hit.count() + ")" : hit.type().label;
                        drawLabel(event, label, hit.pos().getX() + 0.5, hit.pos().getY() + 1, hit.pos().getZ() + 0.5, activityColor.get());
                    }
                }
            }
            List<Result> labelResults = new ArrayList<>();
            for (Result result : results.values()) if (!focused && matches(result)) labelResults.add(result);
            if (declutterLabels.get()) {
                double playerX = mc.player.getX(), playerZ = mc.player.getZ();
                labelResults.sort(Comparator.comparingDouble(result -> {
                    double dx = result.pos.getMiddleBlockX() - playerX, dz = result.pos.getMiddleBlockZ() - playerZ;
                    return dx * dx + dz * dz;
                }));
            }
            for (Result result : labelResults) {
                if (view.get() == View.Activity) drawLabel(event, detail.get() == Detail.Expert ? "Clue score " + result.score : activityLabel(result), result.pos.getMiddleBlockX(), y() + 0.5, result.pos.getMiddleBlockZ(), chunkColor.get());
                java.util.EnumSet<Kind> shown = java.util.EnumSet.noneOf(Kind.class);
                HashSet<String> trialLabels = null;
                for (Marker marker : result.markers) {
                    if (!matches(marker.kind)) continue;
                    if (trialMarker(marker)) {
                        BlockState state = trialState(result, marker);
                        if (state == null) continue;
                        String label = TrialChamberInfo.label(state, detail.get() == Detail.Expert);
                        String labelKey = TrialChamberInfo.label(state, detail.get() == Detail.Expert && allTrialStates.get());
                        if (label != null && marker.kind == Kind.VAULT && detail.get() == Detail.Expert && vaultPreview.get()) {
                            LevelChunk chunk = loaded(result.pos);
                            if (chunk != null && chunk.getBlockEntity(marker.pos) instanceof VaultBlockEntity vault) {
                                ItemStack item = vault.getSharedData().getDisplayItem();
                                if (!item.isEmpty()) label = TrialChamberInfo.withPreview(label, item.getHoverName().getString(), item.getCount());
                            }
                        }
                        if (label != null) {
                            if (trialLabels == null) trialLabels = new HashSet<>();
                            if (trialLabels.add(labelKey)) drawLabel(event, label, marker.pos.getX() + 0.5, marker.pos.getY() + 1, marker.pos.getZ() + 0.5, color(marker.kind));
                        }
                        continue;
                    }
                    if (!shown.add(marker.kind)) continue;
                    String label = switch (marker.kind) {
                        case BUILDING_MATERIAL -> "Possible building";
                        case CIRCUIT -> "Possible redstone build";
                        case FARM -> "Possible farm";
                        case TUNNEL -> "Possible tunnel";
                        case DEEP_TUNNEL -> "Possible deepslate tunnel";
                        case COVERED -> "Possible covered path";
                        case SHAFT -> "Possible shaft";
                        case SPIDER -> "Spider spawner";
                        case SPAWNER -> "Spawner (type unknown)";
                        case GEODE -> "Possible geode";
                        case DEBRIS -> "Ancient debris";
                        default -> null;
                    };
                    if (label != null) drawLabel(event, label, marker.pos.getX() + 0.5, marker.pos.getY() + 1, marker.pos.getZ() + 0.5, color(marker.kind));
                }
            }
        }
        if (packetCounter.get() && !reserveSummary) drawSummary(event);
    }

    private void drawActivityGrid(Render2DEvent event) {
        final int cellWidth = 14, cellHeight = 12, width = 9 * cellWidth + 8, height = 9 * cellHeight + 48;
        final int bottomInset = 40;
        if (event.screenWidth < width + 8 || event.screenHeight < height + bottomInset + 8) return;
        int left = Math.min(gridX.get(), event.screenWidth - width), top = Math.min(gridY.get(), event.screenHeight - height - bottomInset);
        event.graphics.fill(left, top, left + width, top + height, 0xE0181B21);
        event.graphics.text(mc.font, "Chunk scores (N up)", left + 4, top + 4, 0xFFE7F4F6);
        var camera = mc.gameRenderer.mainCamera().position();
        int centerX = Mth.floor(camera.x) >> 4, centerZ = Mth.floor(camera.z) >> 4;
        for (int row = 0; row < 9; row++) for (int column = 0; column < 9; column++) {
            ChunkPos pos = new ChunkPos(centerX + column - 4, centerZ + row - 4);
            LevelChunk chunk = loaded(pos);
            Work scan = work.get(pos);
            Result result = results.get(pos);
            boolean current = scan != null && scan.chunk == chunk && result != null;
            boolean pending = scan != null && (scan.queued || scan == active || scan.dirty);
            var value = ChunkActivityGrid.cell(chunk != null, current, pending, result != null && result.partial,
                result == null ? 0 : result.score, result == null ? 0 : result.storage);
            int x = left + 4 + column * cellWidth, y = top + 16 + row * cellHeight;
            event.graphics.fill(x, y, x + cellWidth - 1, y + cellHeight - 1, ChunkActivityGrid.color(value, minimumScore.get()));
            String text = ChunkActivityGrid.text(value);
            event.graphics.text(mc.font, text, x + (cellWidth - 1 - mc.font.width(text)) / 2, y + 1, 0xFFF5F7F8);
            if (value.storage()) event.graphics.fill(x, y + cellHeight - 2, x + cellWidth - 1, y + cellHeight - 1, 0xFF80F0F5);
            if (row == 4 && column == 4) event.graphics.fill(x, y + cellHeight - 1, x + cellWidth - 1, y + cellHeight, 0xFFFFFFFF);
        }
        int legendY = top + 16 + 9 * cellHeight + 2;
        event.graphics.text(mc.font, "? unloaded  . scanning", left + 4, legendY, 0xFFE2E8EA);
        event.graphics.text(mc.font, "~ preview  + >99", left + 4, legendY + 10, 0xFFE2E8EA);
        event.graphics.text(mc.font, "Cyan storage  orange score", left + 4, legendY + 20, 0xFFE2E8EA);
        if (labels.get() && declutterLabels.get()) {
            double scale = mc.getWindow().getGuiScale();
            labelLayout.reserve(left * scale, top * scale, width * scale, height * scale);
        }
    }

    private void drawSummary(Render2DEvent event) {
        View current = view.get();
        boolean expert = detail.get() == Detail.Expert;
        int queued = queue.size() + (active == null ? 0 : 1);
        int matching = 0;
        Result best = null;
        for (Result result : results.values()) {
            if (!matches(result)) continue;
            matching++;
            if (best == null || ranksBefore(result, best, current)) best = result;
        }

        List<String> lines = new ArrayList<>();
        lines.add("Chunk Insights / " + current);
        if (best == null) {
            if (current == View.Activity && minimumScore.get() <= 3 && boundaryClues.size() > 0) {
                lines.add("Possible activity across chunk edges.");
                lines.add("Natural or generated features can match.");
            } else {
                lines.add(queued > 0 ? "Scanning loaded terrain..."
                    : results.isEmpty() ? "Waiting for terrain to scan." : "No matching chunks in scanned terrain.");
            }
        } else {
            String chunks = matching == 1 ? "1 chunk" : matching + " chunks";
            lines.add(chunks + switch (current) {
                case Activity -> " with possible activity";
                case Underground -> " with underground finds";
                case Storage -> " with storage";
            });
            lines.add(switch (current) {
                case Activity -> "Natural or generated features can match.";
                case Underground -> "Most finds in one chunk: " + best.poi;
                case Storage -> (best.partial ? "Storage found so far: " : "Most storage blocks in one chunk: ") + best.storage;
            });
        }

        if (current == View.Activity && minimumScore.get() <= 3 && boundaryClues.size() > 0) {
            lines.add("Possible cross-chunk clues: " + boundaryClues.size());
        }
        if (best != null && best.partial) lines.add("Storage preview; terrain scan pending.");
        if (current == View.Activity && focusingLeads()) lines.add("Focused on combined base clues.");
        if (current == View.Activity && candidates.size() > 0) lines.add("Remembered clues: " + candidates.size() + " (module menu)");
        if (expert) {
            long scanned = results.values().stream().filter(result -> !result.partial).count();
            lines.add("Packets: " + packets.get() + " | Scanned: " + scanned + " | Queued: " + queued);
            if (best != null) {
                lines.add("Top matching chunk");
                lines.add("Block center X/Z: " + best.pos.getMiddleBlockX() + ", " + best.pos.getMiddleBlockZ()
                    + (current == View.Activity ? " | Clue score: " + best.score : ""));
                for (Kind kind : Kind.values()) {
                    int count = best.evidence.getOrDefault(kind, 0);
                    if (count > 0 && (matches(kind) || current == View.Activity && kind == Kind.STORAGE)) {
                        lines.add(evidenceName(kind) + ": " + count);
                    }
                }
            }
        }

        int maxWidth = event.screenWidth - 16;
        if (maxWidth < 20) return;
        int lineHeight = mc.font.lineHeight + 2;
        int visibleLines = Math.min(lines.size(), Math.max(0, (event.screenHeight - 16) / lineHeight));
        if (visibleLines == 0) return;
        int width = 0;
        for (int i = 0; i < visibleLines; i++) {
            String line = lines.get(i);
            if (mc.font.width(line) > maxWidth) {
                line = mc.font.plainSubstrByWidth(line, maxWidth - mc.font.width("...")) + "...";
                lines.set(i, line);
            }
            width = Math.max(width, mc.font.width(line));
        }
        event.graphics.fill(4, 4, 12 + width, 12 + visibleLines * lineHeight, 0xD0181B21);
        if (markerStyle.get() == MarkerStyle.Atlas) {
            event.graphics.fill(4, 4, 6, 12 + visibleLines * lineHeight, chunkColor.get().getPacked());
            event.graphics.fill(6, 4, 12 + width, 7 + lineHeight, 0x483C5969);
        }
        if (labels.get() && declutterLabels.get()) {
            double scale = mc.getWindow().getGuiScale();
            labelLayout.reserve(4 * scale, 4 * scale, (width + 8) * scale, (8 + visibleLines * lineHeight) * scale);
        }
        for (int i = 0; i < visibleLines; i++) {
            event.graphics.text(mc.font, lines.get(i), 8, 8 + i * lineHeight,
                i == 0 ? chunkColor.get().getPacked() : 0xFFF0F2F5);
        }
    }

    static String activityLabel(Result result) {
        if (result.partial) return "Storage preview: " + result.storage;
        StringJoiner text = new StringJoiner(" | ");
        int shown = 0;
        for (Kind kind : ACTIVITY_LABEL_ORDER) {
            int count = result.evidence.getOrDefault(kind, 0);
            if (count <= 0) continue;
            String label = switch (kind) {
                case STORAGE -> "Storage";
                case BUILD -> "Fixtures";
                case CIRCUIT -> "Redstone";
                case FARM -> "Crops";
                case BUILDING_MATERIAL -> "Building blocks";
                case DEEP_TUNNEL, TUNNEL -> "Possible tunnels";
                case COVERED -> "Possible paths";
                case SHAFT -> "Possible shafts";
                case LIGHT -> "Light sources";
                case WATER -> "Water sources";
                default -> throw new IllegalStateException();
            };
            text.add(label + ": " + count);
            if (++shown == 2) break;
        }
        return shown == 0 ? "Possible activity" : text.toString();
    }

    private static boolean ranksBefore(Result candidate, Result best, View view) {
        int comparison = switch (view) {
            case Activity -> Integer.compare(candidate.score, best.score);
            case Underground -> Integer.compare(candidate.poi, best.poi);
            case Storage -> Integer.compare(candidate.storage, best.storage);
        };
        if (comparison != 0) return comparison > 0;
        if (candidate.pos.x() != best.pos.x()) return candidate.pos.x() < best.pos.x();
        return candidate.pos.z() < best.pos.z();
    }

    private static String evidenceName(Kind kind) {
        return switch (kind) {
            case BUILD -> "Crafted blocks";
            case BUILDING_MATERIAL -> "Building material blocks";
            case CIRCUIT -> "Redstone components";
            case FARM -> "Crop blocks";
            case LIGHT -> "Light sources";
            case WATER -> "Water sources";
            case TUNNEL -> "Possible tunnel clues";
            case DEEP_TUNNEL -> "Possible deepslate tunnels";
            case COVERED -> "Possible covered path clues";
            case SHAFT -> "Possible shaft clues";
            case SPAWNER -> "Other spawners";
            case SPIDER -> "Spider spawners";
            case TRIAL_SPAWNER -> "Trial spawners";
            case VAULT -> "Vaults";
            case GEODE -> "Possible geodes";
            case DEBRIS -> "Ancient debris";
            case STORAGE -> "Storage blocks";
        };
    }

    private void drawLabel(Render2DEvent event, String label, double x, double y, double z, Color color) {
        labelPos.set(x, y, z);
        if (declutterLabels.get()) WorldMarkerLabel.drawCondensed(event.graphics, labelPos, label, color, labelLayout);
        else WorldMarkerLabel.draw(event.graphics, labelPos, label, color, labelLayout);
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        list.add(theme.label(clueStore == null ? "Remembered clues (until disabled; may have changed)"
            : "Local cache enabled (clues may have changed)"));
        int[] page = { 0 };
        int[] mode = { 0 };
        var modes = list.add(theme.horizontalList()).widget();
        var individuals = modes.add(theme.button("Individual clues")).widget();
        var groups = modes.add(theme.button("Nearby groups")).widget();
        var leads = modes.add(theme.button("Base leads")).widget();
        WTable table = list.add(theme.table()).widget();
        individuals.action = () -> { mode[0] = 0; page[0] = 0; fillCandidates(theme, table, page, 0); };
        groups.action = () -> { mode[0] = 1; page[0] = 0; fillCandidates(theme, table, page, 1); };
        leads.action = () -> { mode[0] = 2; page[0] = 0; fillCandidates(theme, table, page, 2); };
        fillCandidates(theme, table, page, mode[0]);
        var paging = list.add(theme.horizontalList()).widget();
        var previous = paging.add(theme.button("Previous")).widget();
        previous.action = () -> { page[0] = Math.max(0, page[0] - 1); fillCandidates(theme, table, page, mode[0]); };
        var next = paging.add(theme.button("Next")).widget();
        next.action = () -> { page[0]++; fillCandidates(theme, table, page, mode[0]); };
        var refresh = list.add(theme.button("Refresh clues")).widget();
        refresh.action = () -> fillCandidates(theme, table, page, mode[0]);
        var clearButton = list.add(theme.button("Clear remembered clues")).widget();
        clearButton.action = () -> {
            if (isActive() && level != null && level == mc.level) { candidates.clear(); flushClueCache(); }
            page[0] = 0;
            fillCandidates(theme, table, page, mode[0]);
        };
        return list;
    }

    private void fillCandidates(GuiTheme theme, WTable table, int[] page, int mode) {
        table.clear();
        ClientLevel menuLevel = level;
        if (menuLevel == null || level != menuLevel || mc.level != menuLevel || !isActive()) {
            table.add(theme.label("Enable Chunk Insights in a world."));
            return;
        }
        if (mode == 2) { fillBaseLeads(theme, table, page, menuLevel); return; }
        var recent = candidates.ranked(256);
        if (recent.isEmpty()) { page[0] = 0; table.add(theme.label("No remembered clues yet.")); return; }
        if (mode == 1) {
            fillGroups(theme, table, page, menuLevel, recent);
            return;
        }
        int pages = (recent.size() + 9) / 10;
        page[0] = Math.min(page[0], pages - 1);
        table.add(theme.label("Page " + (page[0] + 1) + " of " + pages));
        table.row();
        int start = page[0] * 10;
        for (var candidate : recent.subList(start, Math.min(start + 10, recent.size()))) {
            String preview = candidate.preview() ? " | preview" : "";
            table.add(theme.label(candidate.evidence().label + " | " + candidate.pos().toShortString()
                + " | score " + candidate.score() + preview));
            var save = table.add(theme.button("Save waypoint")).widget();
            save.action = () -> saveCandidate(candidate, menuLevel);
            table.row();
        }
    }

    private void fillGroups(GuiTheme theme, WTable table, int[] page, ClientLevel menuLevel,
                            List<BaseCandidateHistory.Candidate> observations) {
        var groups = BaseCandidateGroups.find(observations);
        if (groups.isEmpty()) { page[0] = 0; table.add(theme.label("No nearby clue groups yet.")); return; }
        int pages = (groups.size() + 4) / 5;
        page[0] = Math.min(page[0], pages - 1);
        table.add(theme.label("Nearby links: 48 horizontal, 24 vertical blocks; chains can span farther."));
        table.row();
        table.add(theme.label("Page " + (page[0] + 1) + " of " + pages + " | Clues may be old or generated."));
        table.row();
        int start = page[0] * 5;
        for (var group : groups.subList(start, Math.min(start + 5, groups.size()))) {
            String preview = group.previews() == 0 ? "" : " | " + group.previews() + " preview(s)";
            table.add(theme.label("Linked: " + group.clues().size() + " chunks | " + group.types() + " types" + preview));
            table.row();
            int shown = Math.min(8, group.clues().size());
            for (var candidate : group.clues().subList(0, shown)) {
                String partial = candidate.preview() ? " | preview" : "";
                table.add(theme.label(candidate.evidence().label + " | " + candidate.pos().toShortString() + partial));
                var save = table.add(theme.button("Save waypoint")).widget();
                save.action = () -> saveCandidate(candidate, menuLevel);
                table.row();
            }
            if (shown < group.clues().size()) {
                table.add(theme.label((group.clues().size() - shown) + " more; see individual clues."));
                table.row();
            }
        }
    }

    /** A snapshot of loaded evidence for automation; scores are not proof of a base. */
    public record ObservedLead(BlockPos position, int score, int categories, boolean generatedNearby) {
        public ObservedLead { position = position.immutable(); }
    }

    /** available means the module and Base Leads setting are enabled in the current world. */
    public record LeadSurvey(boolean available, boolean ready, boolean truncated, List<ObservedLead> leads) {
        public LeadSurvey { leads = List.copyOf(leads); }
    }

    /**
     * Only completed scans from currently loaded chunks are considered. Readiness covers the
     * chunks presently received in range, not chunks the server has yet to send. The extra
     * margin supplies neighboring evidence used by the lead scorer.
     */
    public LeadSurvey surveyBaseLeads(BlockPos center, int radius, int minScore, int minCategories, boolean allowGenerated) {
        if (!isActive() || !baseLeads.get() || level == null || level != mc.level || center == null || radius < 0
            || radius > 256 || minScore < 0 || minCategories < 0) {
            return new LeadSurvey(false, false, false, List.of());
        }
        int reach = radius + 32;
        ChunkPos centerChunk = new ChunkPos(center.getX() >> 4, center.getZ() >> 4);
        LevelChunk centerLoaded = loaded(centerChunk);
        Work centerWork = work.get(centerChunk);
        if (centerLoaded == null) return new LeadSurvey(true, false, false, List.of());
        boolean pending = centerWork == null || centerWork.chunk != centerLoaded || !leadCells.containsKey(centerChunk);
        List<BaseLeadClusters.Snapshot> snapshots = new ArrayList<>();
        for (ChunkAccess chunk : Utils.chunks()) {
            if (!(chunk instanceof LevelChunk loadedChunk) || !surveyChunkInRange(loadedChunk.getPos(), center, reach)) continue;
            Work scanned = work.get(loadedChunk.getPos());
            BaseLeadClusters.Snapshot snapshot = leadCells.get(loadedChunk.getPos());
            if (scanned == null || scanned.chunk != loadedChunk || snapshot == null
                || loaded(loadedChunk.getPos()) != loadedChunk) {
                pending = true;
                continue;
            }
            snapshots.add(snapshot);
        }
        // Scanned chunks can already contain a useful lead. Incomplete neighbors still
        // keep the survey unready, so Auto RTP cannot leave before those scans finish.
        if (snapshots.isEmpty()) return new LeadSurvey(true, false, false, List.of());
        ClearedAreas cleared = Modules.get().get(ClearedAreas.class);
        List<BlockPos> floors = cleared == null ? List.of() : cleared.currentFloorClues(level).stream()
            .filter(pos -> surveyChunkInRange(new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4), center, reach)).toList();
        SurveyFilter filter = new SurveyFilter(center.immutable(), radius, minScore, minCategories, allowGenerated);
        if (!filter.equals(surveyFilter)) {
            surveyFilter = filter;
            surveyComputation.clear();
        }
        List<ObservedLead> observations = surveyComputation.find(snapshots, floors).stream()
            .map(lead -> new ObservedLead(lead.anchor(), lead.score(), lead.evidence().size(), lead.generatedNearby())).toList();
        return surveyedLeads(pending, snapshots, observations);
    }

    static LeadSurvey surveyedLeads(boolean pending, List<BaseLeadClusters.Snapshot> snapshots, List<ObservedLead> observations) {
        boolean truncated = !surveyComplete(snapshots);
        return new LeadSurvey(true, !pending && !truncated, truncated, observations);
    }

    static boolean surveyComplete(List<BaseLeadClusters.Snapshot> snapshots) {
        return snapshots.stream().noneMatch(BaseLeadClusters.Snapshot::truncated);
    }

    record SurveyFilter(BlockPos center, int radius, int minScore, int minCategories, boolean allowGenerated) {
        boolean matches(BaseLeadClusters.Lead lead) {
            double dx = (double) lead.anchor().getX() - center.getX();
            double dz = (double) lead.anchor().getZ() - center.getZ();
            return dx * dx + dz * dz <= (double) radius * radius && lead.score() >= minScore
                && lead.evidence().size() >= minCategories && (allowGenerated || !lead.generatedNearby());
        }
    }

    static boolean surveyChunkInRange(ChunkPos chunk, BlockPos center, int radius) {
        long minX = (long) chunk.x() * 16, minZ = (long) chunk.z() * 16;
        long dx = Math.max(0, Math.max(minX - center.getX(), (long) center.getX() - (minX + 15)));
        long dz = Math.max(0, Math.max(minZ - center.getZ(), (long) center.getZ() - (minZ + 15)));
        // Reject distant coordinates before squaring so even malformed positions cannot overflow.
        return dx <= radius && dz <= radius && dx * dx + dz * dz <= (long) radius * radius;
    }

    private List<BaseLeadClusters.Lead> currentBaseLeads() {
        List<BaseLeadClusters.Snapshot> snapshots = new ArrayList<>();
        for (var entry : leadCells.entrySet()) {
            Work scanned = work.get(entry.getKey());
            if (scanned != null && loaded(entry.getKey()) == scanned.chunk) snapshots.add(entry.getValue());
        }
        ClearedAreas cleared = Modules.get().get(ClearedAreas.class);
        List<BlockPos> floors = cleared == null ? List.of() : cleared.currentFloorClues(level);
        return leadComputation.find(snapshots, floors);
    }

    private void fillBaseLeads(GuiTheme theme, WTable table, int[] page, ClientLevel menuLevel) {
        if (!baseLeads.get()) { page[0] = 0; table.add(theme.label("Enable Base Leads and allow chunks to scan.")); return; }
        var leads = currentBaseLeads();
        table.add(theme.label("Heuristic leads; generated structures can match. Enable Cleared Areas for floors."));
        table.row();
        if (leadCells.values().stream().anyMatch(BaseLeadClusters.Snapshot::truncated)) {
            table.add(theme.label("Some dense chunks were sampled; leads may be incomplete."));
            table.row();
        }
        if (leads.isEmpty()) { page[0] = 0; table.add(theme.label("No combined leads yet; scan loaded chunks and refresh.")); return; }
        int pages = (leads.size() + 4) / 5;
        page[0] = Math.min(page[0], pages - 1);
        table.add(theme.label("Page " + (page[0] + 1) + " of " + pages));
        table.row();
        int start = page[0] * 5;
        for (var lead : leads.subList(start, Math.min(start + 5, leads.size()))) {
            String nearby = lead.generatedNearby() ? " | generated structure clue nearby" : "";
            table.add(theme.label("Possible base " + lead.anchor().toShortString() + " | score " + lead.score() + nearby));
            var save = table.add(theme.button("Save waypoint")).widget();
            save.action = () -> saveBaseLead(lead, menuLevel);
            table.row();
            String evidence = java.util.Arrays.stream(BaseLeadClusters.Kind.values()).filter(lead.evidence()::contains)
                .map(kind -> kind.name().toLowerCase(java.util.Locale.ROOT)).collect(java.util.stream.Collectors.joining(", "));
            table.add(theme.label("Evidence: " + evidence));
            table.row();
        }
    }

    private void saveBaseLead(BaseLeadClusters.Lead lead, ClientLevel menuLevel) {
        if (!isActive() || !baseLeads.get() || menuLevel == null || level != menuLevel || mc.level != menuLevel
            || !currentBaseLeads().contains(lead)) {
            warning("That lead changed; refresh the list.");
            return;
        }
        saveLeadWaypoint(lead.anchor(), "Possible base - combined clues");
    }

    private void saveCandidate(BaseCandidateHistory.Candidate candidate, ClientLevel menuLevel) {
        if (!isActive() || menuLevel == null || level != menuLevel || mc.level != menuLevel
            || !candidate.equals(candidates.get(candidate.chunk()))) {
            warning("That clue changed; refresh the list.");
            return;
        }
        saveLeadWaypoint(candidate.pos(), "Possible base - " + candidate.evidence().label);
    }

    private void saveLeadWaypoint(BlockPos pos, String name) {
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        var waypoints = Waypoints.get();
        for (Waypoint waypoint : waypoints) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos) && waypoint.name.get().equals(name)) {
                info("This clue is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        waypoints.add(waypoint);
        info("Saved %s at %s.", name, pos.toShortString());
    }

    @Override
    public String getInfoString() { return results.values().stream().filter(result -> !result.partial).count() + " chunks"; }

    public enum View { Activity, Underground, Storage }
    public enum Detail { Summary, Expert }
    public enum MarkerStyle { Atlas, Classic }
}
