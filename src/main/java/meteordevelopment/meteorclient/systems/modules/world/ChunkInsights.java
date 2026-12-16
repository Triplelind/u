/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Incrementally indexes evidence in loaded chunks; none of the clues prove who made a structure. */
public class ChunkInsights extends Module {
    private static final Map<Block, Boolean> STORAGE_TYPES = new IdentityHashMap<>();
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

    private final Map<ChunkPos, Work> work = new HashMap<>();
    private final Map<ChunkPos, Result> results = new HashMap<>();
    private final ArrayDeque<Work> queue = new ArrayDeque<>();
    private final AtomicLong packets = new AtomicLong();
    private final Vector3d labelPos = new Vector3d();
    private final WorldMarkerLabelLayout labelLayout = new WorldMarkerLabelLayout();
    private ClientLevel level;
    private Work active;
    private boolean seed;
    private int cleanupTicks;

    public ChunkInsights() {
        super(Categories.World, "chunk-insights", "Finds possible activity, underground features, and storage in received chunks.");
    }

    @Override
    public void onActivate() {
        clear();
        level = mc.level;
        seed = true;
    }

    @Override
    public void onDeactivate() { clear(); }

    @EventHandler
    private void onLeave(GameLeftEvent event) { clear(); }

    private void clear() {
        work.clear(); results.clear(); queue.clear(); active = null; level = null;
        packets.set(0); cleanupTicks = 0; seed = false;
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
        schedule(event.chunk());
        if (deepTunnels.get()) scheduleNeighbors(event.chunk().getPos(), -1, 1, -1, 1);
    }

    @EventHandler
    private void onBlock(BlockUpdateEvent event) {
        if (mc.level == null || event.oldState == null || event.oldState == event.newState) return;
        checkLevel();
        ChunkPos pos = new ChunkPos(event.pos.getX() >> 4, event.pos.getZ() >> 4);
        LevelChunk chunk = loaded(pos);
        if (chunk != null) schedule(chunk);
        if (deepTunnels.get() && event.pos.getY() <= 1) {
            int x = event.pos.getX() & 15, z = event.pos.getZ() & 15, reach = DeepTunnelDetector.NEIGHBOR_REACH;
            scheduleNeighbors(pos, x < reach ? -1 : 0, x >= 16 - reach ? 1 : 0,
                z < reach ? -1 : 0, z >= 16 - reach ? 1 : 0);
        }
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

    private void schedule(LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        Work entry = work.get(pos);
        if (entry != null && entry.chunk == chunk) {
            if (entry == active) entry.dirty = true;
            else if (!entry.queued) { entry.queued = true; queue.addLast(entry); }
            return;
        }
        entry = new Work(chunk);
        entry.queued = true;
        work.put(pos, entry);
        results.remove(pos);
        queue.addLast(entry);
    }

    private void rescanAll() {
        if (mc.level == null || !isActive()) return;
        for (ChunkAccess chunk : Utils.chunks()) if (chunk instanceof LevelChunk loaded) schedule(loaded);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        checkLevel();
        if (level == null) return;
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
            for (LevelChunk chunk : chunks) schedule(chunk);
        }
        if (++cleanupTicks >= 20) {
            cleanupTicks = 0;
            List<ChunkPos> unloaded = new ArrayList<>();
            work.entrySet().removeIf(entry -> {
                if (loaded(entry.getKey()) == entry.getValue().chunk) return false;
                unloaded.add(entry.getKey());
                return true;
            });
            for (ChunkPos pos : unloaded) results.remove(pos);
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
                results.put(active.chunk.getPos(), active.finish());
                Work finished = active;
                active = null;
                if (finished.dirty) { finished.dirty = false; finished.queued = true; queue.addLast(finished); }
            }
        }
    }

    enum Kind { BUILD, LIGHT, WATER, TUNNEL, DEEP_TUNNEL, COVERED, SHAFT, SPAWNER, SPIDER, TRIAL_SPAWNER, VAULT, GEODE, DEBRIS, STORAGE }
    private record Marker(BlockPos pos, Kind kind) {}

    private static final class Result {
        final ChunkPos pos;
        final List<Marker> markers;
        final int score, storage, poi;
        final Map<Kind, Integer> evidence;
        Result(ChunkPos pos, List<Marker> markers, int score, int storage, int poi, Map<Kind, Integer> evidence) {
            this.pos = pos; this.markers = markers; this.score = score; this.storage = storage; this.poi = poi;
            this.evidence = Map.copyOf(evidence);
        }
    }

    private final class Work implements DeepTunnelDetector.Blocks {
        final LevelChunk chunk;
        boolean queued, dirty;
        int section, offset, limit, built, lights, cobble, tunnels, deepTunnelCount, covered, shafts, storage, poi, amethyst;
        BlockPos geode;
        List<Marker> markers;
        EnumMap<Kind, Integer> counts;
        final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

        Work(LevelChunk chunk) { this.chunk = chunk; }
        void begin(int limit) {
            section = offset = built = lights = cobble = tunnels = deepTunnelCount = covered = shafts = storage = poi = amethyst = 0;
            geode = null; this.limit = limit; markers = new ArrayList<>(); counts = new EnumMap<>(Kind.class);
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
            if (deepTunnels.get() && state.isAir() && cursor.getY() < 0 && cursor.getY() > level.getMinY()
                && cursor.getY() + 2 <= level.getMaxY()
                && DeepTunnelDetector.startsAt(this, cursor.getX(), cursor.getY(), cursor.getZ(),
                    chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockX() + 15,
                    chunk.getPos().getMinBlockZ(), chunk.getPos().getMinBlockZ() + 15)) {
                deepTunnelCount++; add(Kind.DEEP_TUNNEL);
            }
            if (isStorage(block)) { storage++; add(Kind.STORAGE); }
            if (isLight(block)) { lights++; add(Kind.LIGHT); }
            if (isCrafted(block)) { built++; add(Kind.BUILD); }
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
            int score = scoreEvidence(storage, built, lights, cobble, tunnels, deepTunnelCount, covered, shafts);
            return new Result(chunk.getPos(), List.copyOf(markers), score, storage, poi, counts);
        }
    }

    static int scoreEvidence(int storage, int built, int lights, int cobble, int tunnels, int deepTunnels, int covered, int shafts) {
        // Repeated cave patterns are less informative than actual storage or workstations.
        return storage * 5 + built * 3 + lights * 2 + Math.min(cobble / 4, 4)
            + Math.min(tunnels * 2, 4) + Math.min(deepTunnels * 3, 6)
            + Math.min(covered, 2) + Math.min(shafts * 2, 2);
    }

    private static boolean interesting(BlockState state) {
        Block b = state.getBlock();
        return isStorage(b) || isLight(b) || isCrafted(b) || b == Blocks.COBBLESTONE || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.WATER
            || b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER || b == Blocks.VAULT || b == Blocks.ANCIENT_DEBRIS || b == Blocks.AMETHYST_BLOCK || b == Blocks.BUDDING_AMETHYST;
    }
    static boolean isStorage(Block b) {
        return STORAGE_TYPES.computeIfAbsent(b, block -> {
            BlockState state = block.defaultBlockState();
            if (!state.hasBlockEntity()) return false;
            return block == Blocks.ENDER_CHEST || block instanceof ShulkerBoxBlock || BlockEntityTypes.CHEST.isValid(state)
                || BlockEntityTypes.TRAPPED_CHEST.isValid(state) || BlockEntityTypes.BARREL.isValid(state)
                || BlockEntityTypes.HOPPER.isValid(state) || BlockEntityTypes.DROPPER.isValid(state)
                || BlockEntityTypes.DISPENSER.isValid(state) || BlockEntityTypes.CRAFTER.isValid(state);
        });
    }
    private static boolean isLight(Block b) { return b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.SOUL_TORCH || b == Blocks.SOUL_WALL_TORCH || b == Blocks.LANTERN || b == Blocks.SOUL_LANTERN || b == Blocks.REDSTONE_TORCH || b == Blocks.REDSTONE_WALL_TORCH || b == Blocks.GLOWSTONE || b == Blocks.SEA_LANTERN || b == Blocks.REDSTONE_LAMP; }
    private static boolean isCrafted(Block b) { return b == Blocks.CRAFTING_TABLE || b == Blocks.FURNACE || b == Blocks.BLAST_FURNACE || b == Blocks.SMOKER || b == Blocks.ANVIL || b == Blocks.CHIPPED_ANVIL || b == Blocks.DAMAGED_ANVIL || b == Blocks.ENCHANTING_TABLE || b == Blocks.CARTOGRAPHY_TABLE || b == Blocks.FLETCHING_TABLE || b == Blocks.SMITHING_TABLE || b == Blocks.BREWING_STAND || b == Blocks.LECTERN; }

    private boolean matches(Result result) {
        return switch (view.get()) { case Activity -> result.score >= minimumScore.get(); case Underground -> result.poi > 0; case Storage -> result.storage > 0; };
    }
    private boolean matches(Kind kind) {
        return matches(view.get(), kind);
    }
    static boolean matches(View view, Kind kind) {
        return switch (view) {
            case Activity -> switch (kind) { case BUILD, LIGHT, WATER, TUNNEL, DEEP_TUNNEL, COVERED, SHAFT, STORAGE -> true; default -> false; };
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

    private boolean trialMarker(Marker marker) { return marker.kind == Kind.TRIAL_SPAWNER || marker.kind == Kind.VAULT; }
    private double y() { return customHeight.get() ? markerY.get() : mc.player.getY(); }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null || level != mc.level) return;
        boolean drawCircles = circles.get();
        int circleSegments = segments.get();
        if (drawCircles) circleGeometry.update(radius.get(), circleSegments);
        for (Result result : results.values()) {
            if (!matches(result)) continue;
            double x = result.pos.getMinBlockX(), z = result.pos.getMinBlockZ(), y = y();
            Color line = chunkColor.get();
            if (borders.get()) {
                event.renderer.line(x, y, z, x + 16, y, z, line); event.renderer.line(x + 16, y, z, x + 16, y, z + 16, line);
                event.renderer.line(x + 16, y, z + 16, x, y, z + 16, line); event.renderer.line(x, y, z + 16, x, y, z, line);
            }
            if (drawCircles) {
                for (int i = 0; i < circleSegments; i++) {
                    event.renderer.line(x + 8 + circleGeometry.x(i), y, z + 8 + circleGeometry.z(i), x + 8 + circleGeometry.x(i + 1), y, z + 8 + circleGeometry.z(i + 1), line);
                }
            }
            for (Marker marker : result.markers) if (matches(marker.kind)) {
                if (trialMarker(marker) && trialState(result, marker) == null) continue;
                Color c = color(marker.kind);
                if (subtleContext.get() && (marker.kind == Kind.WATER || marker.kind == Kind.LIGHT || marker.kind == Kind.BUILD)) {
                    drawContextMarker(event.renderer, marker, c);
                } else event.renderer.box(marker.pos, c, c, ShapeMode.Lines, 0);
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
        boolean reserveSummary = labels.get() && declutterLabels.get() && packetCounter.get();
        if (reserveSummary) drawSummary(event);
        if (labels.get()) {
            List<Result> labelResults = new ArrayList<>();
            for (Result result : results.values()) if (matches(result)) labelResults.add(result);
            if (declutterLabels.get()) {
                double playerX = mc.player.getX(), playerZ = mc.player.getZ();
                labelResults.sort(Comparator.comparingDouble(result -> {
                    double dx = result.pos.getMiddleBlockX() - playerX, dz = result.pos.getMiddleBlockZ() - playerZ;
                    return dx * dx + dz * dz;
                }));
            }
            for (Result result : labelResults) {
                if (view.get() == View.Activity) drawLabel(event, detail.get() == Detail.Expert ? "Clue score " + result.score : "Possible activity", result.pos.getMiddleBlockX(), y() + 0.5, result.pos.getMiddleBlockZ(), chunkColor.get());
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
            lines.add(queued > 0 ? "Scanning loaded terrain..."
                : results.isEmpty() ? "Waiting for terrain to scan." : "No matching chunks in scanned terrain.");
        } else {
            String chunks = matching == 1 ? "1 chunk" : matching + " chunks";
            lines.add(chunks + switch (current) {
                case Activity -> " with possible activity";
                case Underground -> " with underground finds";
                case Storage -> " with storage";
            });
            lines.add(switch (current) {
                case Activity -> "Activity clues can occur naturally.";
                case Underground -> "Most finds in one chunk: " + best.poi;
                case Storage -> "Most storage blocks in one chunk: " + best.storage;
            });
        }

        if (expert) {
            lines.add("Packets: " + packets.get() + " | Scanned: " + results.size() + " | Queued: " + queued);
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
        if (labels.get() && declutterLabels.get()) {
            double scale = mc.getWindow().getGuiScale();
            labelLayout.reserve(4 * scale, 4 * scale, (width + 8) * scale, (8 + visibleLines * lineHeight) * scale);
        }
        for (int i = 0; i < visibleLines; i++) {
            event.graphics.text(mc.font, lines.get(i), 8, 8 + i * lineHeight,
                i == 0 ? chunkColor.get().getPacked() : 0xFFF0F2F5);
        }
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
    public String getInfoString() { return results.size() + " chunks"; }

    public enum View { Activity, Underground, Storage }
    public enum Detail { Summary, Expert }
}
