/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.ServerBlockActionEvent;
import meteordevelopment.meteorclient.events.packets.ServerStorageDataEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.renderer.MeshBuilder;
import meteordevelopment.meteorclient.renderer.MeshRenderer;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.MeshBuilderVertexConsumerProvider;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.SimpleBlockRenderer;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.render.postprocess.PostProcessShaders;
import meteordevelopment.meteorclient.utils.world.Dir;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class StorageESP extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgOpened = settings.createGroup("Opened Rendering");
    private final Set<BlockPos> interactedBlocks = new HashSet<>();
    private final StorageBlockStates blockStates = new StorageBlockStates();
    private final StoragePacketReports packetReports = new StoragePacketReports();
    private final WorldMarkerLabelLayout packetLabelLayout = new WorldMarkerLabelLayout();
    private final Vector3d packetLabelPos = new Vector3d();
    private ClientLevel packetLevel;

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Rendering mode.")
        .defaultValue(Mode.Shader)
        .build()
    );

    private final Setting<List<BlockEntityType<?>>> storageBlocks = sgGeneral.add(new StorageBlockListSetting.Builder()
        .name("storage-blocks")
        .description("Select the storage blocks to display.")
        .defaultValue(StorageBlockListSetting.STORAGE_BLOCKS)
        .build()
    );

    private final Setting<Boolean> tracers = sgGeneral.add(new BoolSetting.Builder()
        .name("tracers")
        .description("Draws tracers to storage blocks.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> storageVehicles = sgGeneral.add(new BoolSetting.Builder()
        .name("storage-vehicles")
        .description("Highlights tracked chest boats, chest minecarts, and hopper minecarts.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> shulkerItems = sgGeneral.add(new BoolSetting.Builder()
        .name("shulker-items")
        .description("Highlights dropped shulker boxes and those in item frames or item displays.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> blockStateFallback = sgGeneral.add(new BoolSetting.Builder()
        .name("block-state-fallback")
        .description("Highlights storage blocks identified by their chunk block state, even when the block entity is missing.")
        .defaultValue(true)
        .onChanged(enabled -> { if (!enabled) blockStates.clear(); })
        .build()
    );

    private final Setting<Boolean> storageDisplays = sgGeneral.add(new BoolSetting.Builder()
        .name("storage-displays")
        .description("Highlights block displays that show selected storage blocks. These displays do not have inventories.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> shelves = sgGeneral.add(new BoolSetting.Builder()
        .name("shelves")
        .description("Highlights shelves, with a separate color when the server sends visible items.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> packetReportMarkers = sgGeneral.add(new BoolSetting.Builder()
        .name("packet-report-markers")
        .description("Show recent server-reported storage data and lid events, even if a block entity is unavailable. Keeps the latest 256 positions.")
        .defaultValue(false)
        .onChanged(enabled -> { if (!enabled) clearPacketReports(); })
        .build()
    );

    private final Setting<Integer> packetReportSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("packet-report-seconds").description("How long to show each server report.")
        .defaultValue(10).range(1, 120).sliderRange(1, 60).visible(packetReportMarkers::get).build());

    private final Setting<SettingColor> packetReportColor = sgGeneral.add(new ColorSetting.Builder()
        .name("packet-report-color").description("Color of separate server-report markers and labels.")
        .defaultValue(new SettingColor(75, 220, 255, 230)).visible(packetReportMarkers::get).build());

    private final Setting<SettingColor> stockedShelfColor = sgGeneral.add(new ColorSetting.Builder()
        .name("stocked-shelf-color")
        .description("The color of shelves with items confirmed by the client.")
        .defaultValue(new SettingColor(90, 235, 165, 255))
        .visible(shelves::get)
        .build()
    );

    private final Setting<SettingColor> storageDisplayColor = sgGeneral.add(new ColorSetting.Builder()
        .name("storage-display-color")
        .description("The color of decorative storage block displays.")
        .defaultValue(new SettingColor(95, 195, 255, 255))
        .visible(storageDisplays::get)
        .build()
    );

    public final Setting<ShapeMode> shapeMode = sgGeneral.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the shapes are rendered.")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    public final Setting<Integer> fillOpacity = sgGeneral.add(new IntSetting.Builder()
        .name("fill-opacity")
        .description("The opacity of the shape fill.")
        .visible(() -> shapeMode.get() != ShapeMode.Lines)
        .defaultValue(50)
        .range(0, 255)
        .sliderMax(255)
        .build()
    );

    public final Setting<Integer> outlineWidth = sgGeneral.add(new IntSetting.Builder()
        .name("width")
        .description("The width of the shader outline.")
        .visible(() -> mode.get() == Mode.Shader)
        .defaultValue(1)
        .range(1, 10)
        .sliderRange(1, 5)
        .build()
    );

    public final Setting<Double> glowMultiplier = sgGeneral.add(new DoubleSetting.Builder()
        .name("glow-multiplier")
        .description("Multiplier for glow effect")
        .visible(() -> mode.get() == Mode.Shader)
        .decimalPlaces(3)
        .defaultValue(3.5)
        .min(0)
        .sliderMax(10)
        .build()
    );

    private final Setting<SettingColor> chest = sgGeneral.add(new ColorSetting.Builder()
        .name("chest")
        .description("The color of chests and chest vehicles.")
        .defaultValue(new SettingColor(255, 160, 0, 255))
        .build()
    );

    private final Setting<SettingColor> trappedChest = sgGeneral.add(new ColorSetting.Builder()
        .name("trapped-chest")
        .description("The color of trapped chests.")
        .defaultValue(new SettingColor(255, 0, 0, 255))
        .build()
    );

    private final Setting<SettingColor> barrel = sgGeneral.add(new ColorSetting.Builder()
        .name("barrel")
        .description("The color of barrels.")
        .defaultValue(new SettingColor(255, 160, 0, 255))
        .build()
    );

    private final Setting<SettingColor> shulker = sgGeneral.add(new ColorSetting.Builder()
        .name("shulker")
        .description("The color of shulker blocks and items without confirmed contents.")
        .defaultValue(new SettingColor(255, 160, 0, 255))
        .build()
    );

    private final Setting<SettingColor> filledShulkerItem = sgGeneral.add(new ColorSetting.Builder()
        .name("filled-shulker-item")
        .description("Color for shulker items whose transmitted container component contains items.")
        .defaultValue(new SettingColor(80, 255, 120, 255))
        .visible(shulkerItems::get)
        .build()
    );

    private final Setting<SettingColor> enderChest = sgGeneral.add(new ColorSetting.Builder()
        .name("ender-chest")
        .description("The color of Ender Chests.")
        .defaultValue(new SettingColor(120, 0, 255, 255))
        .build()
    );

    private final Setting<SettingColor> other = sgGeneral.add(new ColorSetting.Builder()
        .name("other")
        .description("The color of other storage blocks and hopper minecarts.")
        .defaultValue(new SettingColor(140, 140, 140, 255))
        .build()
    );

    private final Setting<Double> fadeDistance = sgGeneral.add(new DoubleSetting.Builder()
        .name("fade-distance")
        .description("The distance at which the color will fade.")
        .defaultValue(6)
        .min(0)
        .sliderMax(12)
        .build()
    );

    private final Setting<Boolean> hideOpened = sgOpened.add(new BoolSetting.Builder()
        .name("hide-opened")
        .description("Hides opened containers.")
        .defaultValue(false)
        .build()
    );

    private final Setting<SettingColor> openedColor = sgOpened.add(new ColorSetting.Builder()
        .name("opened-color")
        .description("Optional setting to change colors of opened chests, as opposed to not rendering. Disabled at zero opacity.")
        .defaultValue(new SettingColor(203, 90, 203, 0)) // TRANSPARENT BY DEFAULT.
        .build()
    );


    private final Color lineColor = new Color(0, 0, 0, 0);
    private final Color sideColor = new Color(0, 0, 0, 0);
    private int count;

    private final MeshBuilder mesh;
    private final MeshBuilderVertexConsumerProvider vertexConsumerProvider;

    public StorageESP() {
        super(Categories.Render, "storage-esp", "Renders selected storage blocks, vehicles, and shulker items.");

        mesh = new MeshBuilder(MeteorRenderPipelines.WORLD_COLORED);
        vertexConsumerProvider = new MeshBuilderVertexConsumerProvider(mesh);
    }

    private Color storageColor(BlockEntityType<?> type) {
        if (type == BlockEntityTypes.SHELF) return shelves.get() ? other.get() : null;
        if (type == null || !storageBlocks.get().contains(type)) return null;
        if (type == BlockEntityTypes.TRAPPED_CHEST) return trappedChest.get();
        if (type == BlockEntityTypes.CHEST) return chest.get();
        if (type == BlockEntityTypes.BARREL) return barrel.get();
        if (type == BlockEntityTypes.SHULKER_BOX) return shulker.get();
        if (type == BlockEntityTypes.ENDER_CHEST) return enderChest.get();
        return other.get();
    }

    @Override
    public void onDeactivate() {
        blockStates.clear();
        clearPacketReports();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        blockStates.clear();
        clearPacketReports();
    }

    public boolean wantsPacketReports() { return isActive() && packetReportMarkers.get(); }

    private void clearPacketReports() { packetReports.clear(); packetLevel = null; }

    private void syncPacketLevel() {
        if (packetLevel != mc.level) { packetReports.clear(); packetLevel = mc.level; }
    }

    private static long reportTime() { return System.nanoTime() / 1_000_000L; }

    private String packetTypeName(BlockEntityType<?> type) {
        var id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
        return id == null ? "Storage" : id.getPath().replace('_', ' ');
    }

    @EventHandler
    private void onStorageData(ServerStorageDataEvent event) {
        if (!wantsPacketReports() || mc.level == null) return;
        syncPacketLevel();
        var packet = event.packet();
        if (storageColor(packet.getType()) == null) return;
        packetReports.add(packet.getPos(), packet.getType(), "Server-reported " + packetTypeName(packet.getType()) + " data", reportTime());
    }

    @EventHandler
    private void onStorageAction(ServerBlockActionEvent event) {
        if (!wantsPacketReports() || mc.level == null) return;
        syncPacketLevel();
        var packet = event.packet();
        BlockEntityType<?> type = StoragePacketReports.actionType(packet.getBlock(), packet.getB0(), packet.getB1());
        if (storageColor(type) == null) return;
        packetReports.add(packet.getPos(), type, StoragePacketReports.activityLabel(packetTypeName(type), packet.getB1()), reportTime());
    }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        // A full chunk packet can replace the sections without replacing the LevelChunk.
        blockStates.invalidate(event.chunk());
    }

    @EventHandler
    private void onBlockUpdate(BlockUpdateEvent event) {
        if (!blockStateFallback.get() || mc.level == null || event.oldState == null) return;
        if (StorageBlockStates.type(event.oldState) == StorageBlockStates.type(event.newState)) return;

        BlockPos pos = event.pos;
        LevelChunk chunk = mc.level.getChunkSource().getChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()), ChunkStatus.FULL, false);
        if (chunk != null) blockStates.update(chunk, pos, event.newState);
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();

        // Button to Clear Interacted Blocks
        WButton clear = list.add(theme.button("Clear Rendering Cache")).expandX().widget();

        clear.action = interactedBlocks::clear;

        return list;
    }

    @EventHandler
    private void onBlockInteract(InteractBlockEvent event) {
        BlockPos pos = event.result.getBlockPos();
        BlockEntity blockEntity = mc.level.getBlockEntity(pos);

        BlockState state = mc.level.getBlockState(pos);
        if (blockEntity == null && (!blockStateFallback.get() || StorageBlockStates.type(state) == null)) return;

        interactedBlocks.add(pos);
        if (isChest(state) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            interactedBlocks.add(pos.relative(ChestBlock.getConnectedDirection(state)));
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        count = 0;

        for (var chunkAccess : Utils.chunks()) {
            if (!(chunkAccess instanceof LevelChunk chunk)) continue;

            var blockEntities = chunk.getBlockEntities();
            for (BlockEntity blockEntity : blockEntities.values()) {
                if (blockEntity.isRemoved()) continue;
                BlockPos pos = blockEntity.getBlockPos();
                BlockState state = chunk.getBlockState(pos);
                if (!blockEntity.getType().isValid(state)) continue;
                renderStorageBlock(event, pos, state, blockEntity, storageColor(blockEntity.getType()));
            }

            if (!blockStateFallback.get()) continue;
            for (BlockPos pos : blockStates.positions(chunk)) {
                BlockState state = chunk.getBlockState(pos);
                BlockEntityType<?> type = StorageBlockStates.type(state);
                BlockEntity blockEntity = blockEntities.get(pos);
                if (blockEntity != null && !blockEntity.isRemoved() && blockEntity.getType() == type) continue;
                renderStorageBlock(event, pos, state, null, storageColor(type));
            }
        }

        if (storageVehicles.get() || shulkerItems.get() || storageDisplays.get()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                Color color;
                AABB box;
                if (entity instanceof Display.BlockDisplay display) {
                    if (!storageDisplays.get() || display.blockRenderState() == null) continue;
                    if (storageColor(StorageBlockStates.type(display.blockRenderState().blockState())) == null) continue;
                    var camera = mc.gameRenderer.mainCamera();
                    box = StorageEntityData.displayBounds(display, event.tickDelta, camera.yRot(), camera.xRot());
                    if (box == null) continue;
                    color = storageDisplayColor.get();
                } else {
                    StorageEntityData.Kind kind = StorageEntityData.classify(entity, storageVehicles.get(), shulkerItems.get());
                    if (kind == null) continue;
                    color = switch (kind) {
                        case CHEST_VEHICLE -> chest.get();
                        case HOPPER_VEHICLE -> other.get();
                        case SHULKER_ITEM -> shulker.get();
                        case FILLED_SHULKER_ITEM -> filledShulkerItem.get();
                    };
                    double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
                    double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
                    double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();
                    box = entity.getBoundingBox().move(x, y, z);
                    // Item displays can have an empty culling box.
                    box = box.inflate(Math.max(0, (0.4 - box.getXsize()) / 2), Math.max(0, (0.4 - box.getYsize()) / 2), Math.max(0, (0.4 - box.getZsize()) / 2));
                }

                var center = box.getCenter();
                if (!prepareColors(color, center.x, center.y, center.z)) continue;
                drawTracer(event, center.x, center.y, center.z);
                if (mode.get() == Mode.Box) event.renderer.box(box, sideColor, lineColor, shapeMode.get(), 0);
                else renderShaderBox(box);
                count++;
            }
        }

        if (mode.get() == Mode.Shader && count > 0) {
            MeshRenderer.begin()
                .attachments(PostProcessShaders.STORAGE_OUTLINE.framebuffer)
                .clearColor(Color.CLEAR)
                .pipeline(MeteorRenderPipelines.WORLD_COLORED)
                .mesh(mesh, event.matrices)
                .end();

            PostProcessShaders.STORAGE_OUTLINE.render();
        }

        if (packetReportMarkers.get()) {
            syncPacketLevel();
            packetReports.expire(reportTime(), packetReportSeconds.get() * 1000L);
            for (StoragePacketReports.Report report : packetReports.reports()) {
                if (storageColor(report.type()) == null || (hideOpened.get() && interactedBlocks.contains(report.pos()))) continue;
                BlockPos pos = report.pos();
                AABB box = new AABB(pos.getX() - 0.03, pos.getY() - 0.03, pos.getZ() - 0.03, pos.getX() + 1.03, pos.getY() + 1.03, pos.getZ() + 1.03);
                event.renderer.box(box, packetReportColor.get(), packetReportColor.get(), ShapeMode.Lines, 0);
            }
        }
    }

    @EventHandler
    private void onPacketLabels(Render2DEvent event) {
        if (!packetReportMarkers.get() || mc.level == null || mc.player == null) return;
        syncPacketLevel();
        packetReports.expire(reportTime(), packetReportSeconds.get() * 1000L);
        packetLabelLayout.clear();
        for (StoragePacketReports.Report report : packetReports.reports()) {
            if (storageColor(report.type()) == null || (hideOpened.get() && interactedBlocks.contains(report.pos()))) continue;
            packetLabelPos.set(report.pos().getX() + 0.5, report.pos().getY() + 1.05, report.pos().getZ() + 0.5);
            WorldMarkerLabel.draw(event.graphics, packetLabelPos, report.label(), packetReportColor.get(), packetLabelLayout);
        }
    }


    private void renderStorageBlock(Render3DEvent event, BlockPos pos, BlockState state, BlockEntity blockEntity, Color color) {
        if (color == null) return;
        if (blockEntity instanceof ShelfBlockEntity shelf && !shelf.isEmpty()) color = stockedShelfColor.get();
        if (interactedBlocks.contains(pos)) {
            if (hideOpened.get()) return;
            if (openedColor.get().a > 0) color = openedColor.get();
        }

        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;
        if (!prepareColors(color, x, y, z)) return;
        drawTracer(event, x, y, z);

        if (mode.get() == Mode.Shader && blockEntity != null) {
            vertexConsumerProvider.setColor(lineColor);
            SimpleBlockRenderer.renderWithBlockEntity(blockEntity, event.tickDelta, vertexConsumerProvider);
        } else {
            int excludeDir = isChest(state) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                ? Dir.get(ChestBlock.getConnectedDirection(state)) : 0;
            AABB box = storageBox(pos, state, excludeDir);
            if (mode.get() == Mode.Shader) renderShaderBox(box);
            else event.renderer.box(box, sideColor, lineColor, shapeMode.get(), excludeDir);
        }
        count++;
    }

    private boolean prepareColors(Color color, double x, double y, double z) {
        double fade = fadeDistance.get();
        double dist = PlayerUtils.squaredDistanceTo(x, y, z);
        double alpha = fade > 0 ? Math.min(1, dist / (fade * fade)) : 1;
        if (alpha < 0.075) return false;

        lineColor.set(color);
        lineColor.a *= alpha;
        sideColor.set(color).a((int) (fillOpacity.get() * alpha));

        if (mode.get() == Mode.Shader && count == 0) mesh.begin();
        return true;
    }

    private void drawTracer(Render3DEvent event, double x, double y, double z) {
        if (tracers.get()) event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, x, y, z, lineColor);
    }

    private static boolean isChest(BlockState state) {
        return state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST);
    }

    private static AABB storageBox(BlockPos pos, BlockState state, int excludeDir) {
        double x1 = pos.getX();
        double y1 = pos.getY();
        double z1 = pos.getZ();

        double x2 = pos.getX() + 1;
        double y2 = pos.getY() + 1;
        double z2 = pos.getZ() + 1;

        if (isChest(state) || state.is(Blocks.ENDER_CHEST)) {
            double a = 1.0 / 16.0;

            if (Dir.isNot(excludeDir, Dir.WEST)) x1 += a;
            if (Dir.isNot(excludeDir, Dir.NORTH)) z1 += a;

            if (Dir.isNot(excludeDir, Dir.EAST)) x2 -= a;
            y2 -= a * 2;
            if (Dir.isNot(excludeDir, Dir.SOUTH)) z2 -= a;
        }

        return new AABB(x1, y1, z1, x2, y2, z2);
    }

    private void renderShaderBox(AABB box) {
        mesh.ensureCapacity(8, 36);
        int blb = mesh.vec3(box.minX, box.minY, box.minZ).color(lineColor).next();
        int blf = mesh.vec3(box.minX, box.minY, box.maxZ).color(lineColor).next();
        int brb = mesh.vec3(box.maxX, box.minY, box.minZ).color(lineColor).next();
        int brf = mesh.vec3(box.maxX, box.minY, box.maxZ).color(lineColor).next();
        int tlb = mesh.vec3(box.minX, box.maxY, box.minZ).color(lineColor).next();
        int tlf = mesh.vec3(box.minX, box.maxY, box.maxZ).color(lineColor).next();
        int trb = mesh.vec3(box.maxX, box.maxY, box.minZ).color(lineColor).next();
        int trf = mesh.vec3(box.maxX, box.maxY, box.maxZ).color(lineColor).next();
        mesh.quad(blb, blf, tlf, tlb);
        mesh.quad(brb, trb, trf, brf);
        mesh.quad(blb, tlb, trb, brb);
        mesh.quad(blf, brf, trf, tlf);
        mesh.quad(blb, brb, brf, blf);
        mesh.quad(tlb, tlf, trf, trb);
    }

    @Override
    public String getInfoString() {
        return Integer.toString(count);
    }

    public boolean isShader() {
        return isActive() && mode.get() == Mode.Shader;
    }

    public enum Mode {
        Box,
        Shader
    }
}
