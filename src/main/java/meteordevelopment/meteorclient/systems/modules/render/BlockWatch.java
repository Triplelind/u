/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.HashSet;
import java.util.function.IntPredicate;

/** Finds selected block states in received chunks, with a bounded amount of scan work per tick. */
public class BlockWatch extends Module {
    private static final int SIGN_PREVIEW_LIMIT = 12;
    private static final double SIGN_PREVIEW_DISTANCE_SQUARED = 64 * 64;
    private static final Comparator<SignLabel> SIGN_LABEL_ORDER = Comparator.comparingDouble(SignLabel::distanceSquared)
        .thenComparingLong(label -> label.pos().asLong());

    private final SettingGroup general = settings.getDefaultGroup();
    private final SettingGroup appearance = settings.createGroup("Appearance");

    private final Setting<Boolean> spawners = toggle("spawners", "Mark spawners.");
    private final Setting<Boolean> fullHives = toggle("full-beehives", "Mark bee nests and hives with a full honey level.");
    private final Setting<Boolean> ripeBerries = toggle("ripe-berries", "Mark sweet berry bushes at the selected growth stage.");
    private final Setting<Integer> berryAge = general.add(new IntSetting.Builder().name("berry-stage")
        .description("Growth stage to mark, from 0 to 3.").defaultValue(3).range(0, 3).sliderRange(0, 3)
        .visible(ripeBerries::get).onChanged(_ -> rescan()).build());
    private final Setting<Boolean> rotatedDeepslate = toggle("rotated-deepslate", "Mark deepslate whose axis is horizontal. Natural blocks may match.");
    private final Setting<Boolean> pistons = toggle("pistons", "Mark normal and sticky pistons.");
    private final Setting<Boolean> banners = general.add(new BoolSetting.Builder().name("banners")
        .description("Mark standing and wall banners.").defaultValue(false).onChanged(_ -> rescan()).build());
    private final Setting<Boolean> signPreviews = general.add(new BoolSetting.Builder().name("sign-previews")
        .description("Mark signs and preview the front and back text of nearby signs the client has received.")
        .defaultValue(false).onChanged(_ -> rescan()).build());
    private final Setting<Boolean> longDripstone = general.add(new BoolSetting.Builder().name("long-dripstone")
        .description("Mark vertical runs of pointed dripstone.").defaultValue(false).onChanged(_ -> rescan()).build());
    private final Setting<Integer> dripstoneLength = general.add(new IntSetting.Builder().name("minimum-dripstone-length")
        .description("Minimum connected vertical length in blocks.").defaultValue(3).range(2, 32).sliderRange(2, 16)
        .visible(longDripstone::get).onChanged(_ -> rescan()).build());
    private final Setting<Boolean> groundVines = general.add(new BoolSetting.Builder().name("ground-contact-vines")
        .description("Mark vines whose block immediately below is solid.").defaultValue(false).onChanged(_ -> rescan()).build());
    private final Setting<List<Block>> selected = general.add(new BlockListSetting.Builder().name("other-blocks")
        .description("Additional non-air block types to highlight and watch for updates.")
        .filter(block -> !block.defaultBlockState().isAir())
        .onChanged(_ -> rescan()).build());
    private final Setting<Integer> budget = general.add(new IntSetting.Builder().name("blocks-per-tick")
        .description("Maximum block positions scanned per client tick.").defaultValue(8192).range(256, 65536).sliderRange(256, 32768).build());
    private final Setting<Boolean> notifications = general.add(new BoolSetting.Builder().name("update-notifications")
        .description("Notify when a block update starts matching. Loading chunks does not produce individual alerts.")
        .defaultValue(true).build());
    private final Setting<Boolean> chunkNotifications = general.add(new BoolSetting.Builder().name("chunk-notifications")
        .description("Show a summary when a loaded chunk is first scanned and contains matches.").defaultValue(false).build());
    private final Setting<Boolean> tracers = appearance.add(new BoolSetting.Builder().name("tracers")
        .description("Draw a line toward each marked block.").defaultValue(false).build());
    private final Setting<SettingColor> lineColor = appearance.add(new ColorSetting.Builder().name("line-color")
        .description("Color of markers and tracers.").defaultValue(new SettingColor(100, 220, 255, 220)).build());

    private final Map<ChunkPos, Work> work = new HashMap<>();
    private final Map<ChunkPos, List<BlockPos>> found = new HashMap<>();
    private final ArrayDeque<Work> queue = new ArrayDeque<>();
    private final Set<ChunkPos> scanned = new HashSet<>();
    private final PriorityQueue<SignLabel> signLabels = new PriorityQueue<>(SIGN_PREVIEW_LIMIT, SIGN_LABEL_ORDER.reversed());
    private final Vector3d signLabelPoint = new Vector3d();
    private final WorldMarkerLabelLayout signLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch signLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private ClientLevel level;
    private Work active;
    private boolean seed;
    private int cleanupTicks;

    public BlockWatch() {
        super(Categories.Render, "block-watch", "Highlights selected block types and useful block states in loaded chunks.");
    }

    private Setting<Boolean> toggle(String name, String description) {
        return general.add(new BoolSetting.Builder().name(name).description(description).defaultValue(true)
            .onChanged(_ -> rescan()).build());
    }

    @Override
    public void onActivate() { clear(); level = mc.level; seed = true; }

    @Override
    public void onDeactivate() { clear(); }

    @EventHandler
    private void onLeave(GameLeftEvent event) { clear(); }

    private void clear() {
        signLabels.clear();
        work.clear(); found.clear(); queue.clear(); scanned.clear(); active = null; level = null; seed = false; cleanupTicks = 0;
    }

    private void checkLevel() {
        if (level != mc.level) { clear(); level = mc.level; seed = true; }
    }

    private LevelChunk loaded(ChunkPos pos) {
        return level == null ? null : level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false);
    }

    private void rescan() {
        if (!isActive() || mc.level == null) return;
        for (ChunkAccess chunk : Utils.chunks()) if (chunk instanceof LevelChunk c) schedule(c);
    }

    private void schedule(LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        Work entry = work.get(pos);
        if (entry != null && entry.chunk == chunk) {
            if (entry == active) entry.dirty = true;
            else if (!entry.queued) { entry.queued = true; queue.addLast(entry); }
            return;
        }
        entry = new Work(chunk); entry.queued = true;
        work.put(pos, entry); found.remove(pos); scanned.remove(pos); queue.addLast(entry);
    }

    @EventHandler
    private void onChunk(ChunkDataEvent event) {
        checkLevel();
        if (level != null) schedule(event.chunk());
    }

    @EventHandler
    private void onBlock(BlockUpdateEvent event) {
        if (mc.level == null || event.oldState == null || event.oldState == event.newState) return;
        checkLevel();
        boolean before = matches(event.oldState), after = matches(event.newState);
        if (!before && !after && !longDripstone.get() && !groundVines.get()) return;
        if (notifications.get() && !before && after) {
            info("Found %s at %d, %d, %d.", event.newState.getBlock().getName().getString(), event.pos.getX(), event.pos.getY(), event.pos.getZ());
        }
        LevelChunk chunk = loaded(new ChunkPos(event.pos.getX() >> 4, event.pos.getZ() >> 4));
        if (chunk != null) schedule(chunk);
    }

    static boolean matchesState(BlockState state, boolean spawners, boolean hives, boolean berries, boolean rotated, boolean pistons, List<Block> selected) {
        return matchesState(state, spawners, hives, berries, 3, rotated, pistons, selected);
    }

    static boolean matchesState(BlockState state, boolean spawners, boolean hives, boolean berries, int berryStage, boolean rotated, boolean pistons, List<Block> selected) {
        Block b = state.getBlock();
        return (spawners && b == Blocks.SPAWNER)
            || (hives && (b == Blocks.BEEHIVE || b == Blocks.BEE_NEST) && state.getValue(BeehiveBlock.HONEY_LEVEL) == BeehiveBlock.MAX_HONEY_LEVELS)
            || (berries && b == Blocks.SWEET_BERRY_BUSH && state.getValue(BlockStateProperties.AGE_3) == berryStage)
            || (rotated && b == Blocks.DEEPSLATE && state.getValue(BlockStateProperties.AXIS) != Direction.Axis.Y)
            || (pistons && (b == Blocks.PISTON || b == Blocks.STICKY_PISTON))
            || (!state.isAir() && selected.contains(b));
    }

    private boolean matches(BlockState state) {
        return (signPreviews.get() && state.is(BlockTags.ALL_SIGNS))
            || (banners.get() && state.getBlock() instanceof AbstractBannerBlock)
            || matchesState(state, spawners.get(), fullHives.get(), ripeBerries.get(), berryAge.get(), rotatedDeepslate.get(), pistons.get(), selected.get());
    }

    private boolean candidate(BlockState state) {
        return matches(state) || (longDripstone.get() && state.is(Blocks.POINTED_DRIPSTONE)) || (groundVines.get() && state.is(Blocks.VINE));
    }

    private boolean matchesAt(LevelChunk chunk, BlockPos pos, BlockState state) {
        if (matches(state)) return true;
        if (groundVines.get() && state.is(Blocks.VINE) && pos.getY() > level.getMinY()) {
            BlockState below = chunk.getBlockState(pos.below());
            if (groundedVine(state, below)) return true;
        }
        if (longDripstone.get() && state.is(Blocks.POINTED_DRIPSTONE)) {
            return dripstoneRun(pos.getY(), level.getMinY(), level.getMinY() + level.dimensionType().height() - 1,
                dripstoneLength.get(), y -> chunk.getBlockState(new BlockPos(pos.getX(), y, pos.getZ())).is(Blocks.POINTED_DRIPSTONE));
        }
        return false;
    }

    static boolean groundedVine(BlockState state, BlockState below) { return state.is(Blocks.VINE) && below.isSolid(); }

    static boolean dripstoneRun(int y, int minY, int maxY, int length, IntPredicate pointedAt) {
        if (y > maxY || y < minY || (y < maxY && pointedAt.test(y + 1))) return false;
        for (int i = 0; i < length; i++) if (y - i < minY || !pointedAt.test(y - i)) return false;
        return true;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        checkLevel();
        if (level == null) return;
        if (seed) { seed = false; rescan(); }
        if (++cleanupTicks >= 20) {
            cleanupTicks = 0;
            work.entrySet().removeIf(e -> loaded(e.getKey()) != e.getValue().chunk);
            found.keySet().removeIf(pos -> !work.containsKey(pos));
            scanned.removeIf(pos -> !work.containsKey(pos));
            queue.removeIf(entry -> work.get(entry.chunk.getPos()) != entry);
        }
        int remaining = budget.get();
        while (remaining > 0) {
            if (active == null) {
                active = queue.pollFirst();
                if (active == null) break;
                active.queued = false;
                if (work.get(active.chunk.getPos()) != active || loaded(active.chunk.getPos()) != active.chunk) { active = null; continue; }
                active.begin();
            }
            if (work.get(active.chunk.getPos()) != active || loaded(active.chunk.getPos()) != active.chunk) { active = null; continue; }
            remaining -= active.scan(remaining);
            if (active.done()) {
                found.put(active.chunk.getPos(), List.copyOf(active.positions));
                if (scanned.add(active.chunk.getPos()) && chunkNotifications.get() && !active.positions.isEmpty()) {
                    info("Found %d watched blocks in chunk %d, %d.", active.positions.size(), active.chunk.getPos().x(), active.chunk.getPos().z());
                }
                Work finished = active; active = null;
                if (finished.dirty) { finished.dirty = false; finished.queued = true; queue.addLast(finished); }
            }
        }
    }

    private final class Work {
        final LevelChunk chunk;
        boolean queued, dirty;
        int section, offset;
        List<BlockPos> positions;

        Work(LevelChunk chunk) { this.chunk = chunk; }
        void begin() { section = 0; offset = 0; positions = new ArrayList<>(); }
        boolean done() { return section >= chunk.getSections().length; }
        int scan(int remaining) {
            int used = 0;
            LevelChunkSection[] sections = chunk.getSections();
            while (used < remaining && section < sections.length) {
                LevelChunkSection part = sections[section];
                if (offset == 0 && (part.hasOnlyAir() || !part.maybeHas(BlockWatch.this::candidate))) { section++; used++; continue; }
                int x = offset & 15, z = (offset >> 4) & 15, y = offset >> 8;
                BlockState state = part.getBlockState(x, y, z);
                if (candidate(state)) {
                    BlockPos pos = new BlockPos(chunk.getPos().getMinBlockX() + x, (chunk.getSectionYFromSectionIndex(section) << 4) + y, chunk.getPos().getMinBlockZ() + z);
                    if (matchesAt(chunk, pos, state)) positions.add(pos);
                }
                used++; offset++;
                if (offset == 4096) { offset = 0; section++; }
            }
            return used;
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        signLabels.clear();
        if (mc.level == null || mc.level != level) return;
        for (Map.Entry<ChunkPos, List<BlockPos>> entry : found.entrySet()) {
            LevelChunk chunk = loaded(entry.getKey());
            if (chunk == null) continue;
            for (BlockPos pos : entry.getValue()) {
                BlockState state = chunk.getBlockState(pos);
                if (!matchesAt(chunk, pos, state)) continue;
                if (signPreviews.get() && state.is(BlockTags.ALL_SIGNS)) collectSignLabel(chunk, pos);
                event.renderer.box(pos, lineColor.get(), lineColor.get(), ShapeMode.Lines, 0);
                if (tracers.get()) event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, lineColor.get());
            }
        }
    }

    private void collectSignLabel(LevelChunk chunk, BlockPos pos) {
        var camera = mc.gameRenderer.mainCamera().position();
        double distanceSquared = pos.distToCenterSqr(camera);
        if (distanceSquared > SIGN_PREVIEW_DISTANCE_SQUARED) return;
        if (signLabels.size() == SIGN_PREVIEW_LIMIT) {
            SignLabel farthest = signLabels.element();
            if (distanceSquared > farthest.distanceSquared()
                || (distanceSquared == farthest.distanceSquared() && pos.asLong() >= farthest.pos().asLong())) return;
        }
        if (!(chunk.getBlockEntities().get(pos) instanceof SignBlockEntity sign)) return;
        positionSignLabel(pos);
        if (!NametagUtils.to2D(signLabelPoint, 1, false) || !Double.isFinite(signLabelPoint.x) || !Double.isFinite(signLabelPoint.y)
            || signLabelPoint.x < 0 || signLabelPoint.y < 0 || signLabelPoint.x > mc.getWindow().getWidth()
            || signLabelPoint.y > mc.getWindow().getHeight()) return;

        String text = SignPreview.label(sign.getText(SignTextSlot.FRONT), sign.getText(SignTextSlot.BACK), mc.isTextFilteringEnabled());
        if (text == null) return;
        if (signLabels.size() == SIGN_PREVIEW_LIMIT) signLabels.remove();
        signLabels.add(new SignLabel(pos, text, distanceSquared));
    }

    @EventHandler
    private void onSignLabels(Render2DEvent event) {
        if (!signPreviews.get() || level == null || level != mc.level) {
            signLabels.clear();
            return;
        }
        if (signLabels.isEmpty()) return;
        List<SignLabel> nearest = new ArrayList<>(signLabels);
        signLabels.clear();
        nearest.sort(SIGN_LABEL_ORDER);
        signLabelLayout.clear();
        WorldMarkerHudSpace.reserve(signLabelLayout, event.graphics);
        signLabelBatch.begin(event.graphics);
        for (SignLabel label : nearest) {
            positionSignLabel(label.pos());
            signLabelBatch.add(signLabelPoint, label.text(), lineColor.get(), signLabelLayout, false);
        }
        signLabelBatch.end(event.graphics);
    }

    private void positionSignLabel(BlockPos pos) {
        signLabelPoint.set(pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5);
    }

    private record SignLabel(BlockPos pos, String text, double distanceSquared) {}
}
