/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.packets.ServerBlockActionEvent;
import meteordevelopment.meteorclient.events.packets.ServerStorageDataEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.ChunkUnloadingEvent;
import meteordevelopment.meteorclient.events.world.ChunkViewChangingEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.renderer.MeshBuilder;
import meteordevelopment.meteorclient.renderer.MeshRenderer;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.MeshBuilderVertexConsumerProvider;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.SimpleBlockRenderer;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.render.postprocess.PostProcessShaders;
import meteordevelopment.meteorclient.utils.world.Dir;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.component.ItemContainerContents;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

public class StorageESP extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgOpened = settings.createGroup("Opened Rendering");
    private final SettingGroup sgReceipt = settings.createGroup("Marker Receipts");
    private final SettingGroup sgSightings = settings.createGroup("Storage Sightings");
    private final SettingGroup sgClusters = settings.createGroup("Storage Groups");
    private final SettingGroup sgBeams = settings.createGroup("Storage Beams");
    private final SettingGroup sgReceivedItems = settings.createGroup("Received Item Finder");
    private static final int STORAGE_SCAN_BUDGET = 8192;
    private static final int CLUSTER_LIMIT = 2048;
    private static final int CLUSTER_SCAN_BUDGET = 16384;
    private static final long CLUSTER_MAX_AGE_NANOS = 10_000_000_000L;
    private final OpenedStorageHistory openedStorage = new OpenedStorageHistory();
    private ClientLevel scanLevel;
    private boolean seedStorageScan = true;
    private final StorageBlockStates blockStates = new StorageBlockStates();
    private final StoragePacketReports packetReports = new StoragePacketReports();
    private final WorldMarkerLabel.CondensedBatch packetLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final WorldMarkerLabelLayout packetLabelLayout = new WorldMarkerLabelLayout();
    private final Vector3d packetLabelPos = new Vector3d();
    private ClientLevel packetLevel;
    private final StorageMarkerReceipt receipt = new StorageMarkerReceipt();
    private final StorageSightings sightings = new StorageSightings(512);
    private final WorldMarkerLabelLayout sightingLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch sightingLabels = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d sightingLabelPos = new Vector3d();
    private final StorageLiveLabels liveLabels = new StorageLiveLabels();
    private final WorldMarkerLabel.CondensedBatch liveLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final WorldMarkerLabelLayout liveLabelLayout = new WorldMarkerLabelLayout();
    private final Vector3d liveLabelPos = new Vector3d();
    private ClientLevel liveLabelLevel;
    private ClientLevel sightingLevel;
    private ClientLevel receiptLevel;
    private boolean receiptLocked;
    private boolean waypointRequested;
    private Vec3 receiptRayStart, receiptRayEnd;
    private BlockPos receiptCandidate;
    private double receiptDistance;
    private final Set<BlockPos> clusterSnapshot = new LinkedHashSet<>();
    private final WorldMarkerLabel.CondensedBatch clusterLabels = new WorldMarkerLabel.CondensedBatch();
    private final WorldMarkerLabelLayout clusterLayout = new WorldMarkerLabelLayout();
    private final Vector3d clusterLabelPos = new Vector3d();
    private final Vector3d clusterProjection = new Vector3d();
    private final Color groupBeamFade = new Color();
    private final Color groupBeamEdge = new Color();
    private final StorageIndividualBeams individualBeamCandidates = new StorageIndividualBeams(16);
    private ClientLevel clusterLevel;
    private StorageClusters.Scan clusterScan;
    private List<StorageClusters.Group> clusterGroups = List.of();
    private boolean clusterCaptureRequested, clusterCapturing, clusterTruncated, clusterScanTruncated, clusterResultTruncated;
    private int clusterRefreshTicks, clusterFilterHash;
    private long clusterScanTime, clusterResultTime;

    private final Setting<Boolean> storageGroups = sgClusters.add(new BoolSetting.Builder()
        .name("storage-groups")
        .description("Group nearby selected storage blocks from loaded client data.")
        .defaultValue(false).onChanged(_ -> clearStorageGroups()).build());

    private final Setting<Integer> groupRadius = sgClusters.add(new IntSetting.Builder()
        .name("group-radius").description("Maximum distance between linked storage blocks.")
        .defaultValue(8).range(1, 16).sliderRange(1, 16).visible(storageGroups::get)
        .onChanged(_ -> clearStorageGroups()).build());

    private final Setting<Integer> groupMinimum = sgClusters.add(new IntSetting.Builder()
        .name("group-minimum-blocks").description("Minimum observed block count for a group.")
        .defaultValue(3).range(2, 32).sliderRange(2, 32).visible(storageGroups::get)
        .onChanged(_ -> clearStorageGroups()).build());

    private final Setting<SettingColor> groupColor = sgClusters.add(new ColorSetting.Builder()
        .name("group-color").description("Color of observed storage group labels.")
        .defaultValue(new SettingColor(95, 225, 255, 230)).visible(storageGroups::get).build());

    private final Setting<Boolean> groupBeams = sgClusters.add(new BoolSetting.Builder()
        .name("group-beams").description("Draw a fading vertical marker at each recently observed storage group.")
        .defaultValue(false).visible(storageGroups::get).build());

    private final Setting<Integer> groupBeamHeight = sgClusters.add(new IntSetting.Builder()
        .name("group-beam-height").description("Maximum height of group markers in blocks.")
        .defaultValue(24).range(2, 128).sliderRange(2, 64)
        .visible(() -> storageGroups.get() && groupBeams.get()).build());

    private final Setting<Boolean> individualBeams = sgBeams.add(new BoolSetting.Builder()
        .name("individual-beams").description("Mark the nearest 16 currently observed storage blocks, including isolated ones.")
        .defaultValue(false).build());

    private final Setting<Boolean> itemFinderEnabled = sgReceivedItems.add(new BoolSetting.Builder()
        .name("received-item-finder")
        .description("Search item data received for shelves, campfires, and displayed shulker items.")
        .defaultValue(false).onChanged(_ -> clearItemFinder()).build());

    private final Setting<String> itemFinderQuery = sgReceivedItems.add(new StringSetting.Builder()
        .name("received-item-search")
        .description("Find stacks by item name or registry ID. Separate words with spaces; empty shows all received stacks.")
        .defaultValue("").visible(itemFinderEnabled::get).build());

    private final Setting<ReceivedItemFinder.SourceFilter> itemFinderSource = sgReceivedItems.add(new EnumSetting.Builder<ReceivedItemFinder.SourceFilter>()
        .name("received-item-source").description("Select which received item sources to search.")
        .defaultValue(ReceivedItemFinder.SourceFilter.All).visible(itemFinderEnabled::get).build());

    private final Setting<Integer> itemFinderRange = sgReceivedItems.add(new IntSetting.Builder()
        .name("received-item-range").description("Maximum distance from your player to an observed source.")
        .defaultValue(128).range(8, 512).sliderRange(8, 256).visible(itemFinderEnabled::get).build());

    private final Setting<Integer> itemFinderLimit = sgReceivedItems.add(new IntSetting.Builder()
        .name("received-item-limit").description("Maximum number of nearest matching stacks to retain per sample.")
        .defaultValue(64).range(1, ReceivedItemFinder.MAX_RESULTS).sliderRange(1, ReceivedItemFinder.MAX_RESULTS)
        .visible(itemFinderEnabled::get).build());

    private final Setting<Boolean> itemJournalEnabled = sgReceivedItems.add(new BoolSetting.Builder()
        .name("received-item-journal")
        .description("Remember newly observed matches and count changes between complete samples.")
        .defaultValue(false).onChanged(_ -> clearItemJournal()).visible(itemFinderEnabled::get).build());

    private final Setting<Integer> itemJournalLimit = sgReceivedItems.add(new IntSetting.Builder()
        .name("item-journal-limit").description("Maximum number of historical observations to retain for this session.")
        .defaultValue(64).range(1, ReceivedItemJournal.MAX_HISTORY).sliderRange(1, ReceivedItemJournal.MAX_HISTORY)
        .visible(() -> itemFinderEnabled.get() && itemJournalEnabled.get()).build());

    private final Setting<Integer> itemJournalSeconds = sgReceivedItems.add(new IntSetting.Builder()
        .name("item-journal-seconds").description("How long to keep historical item observations in the current world.")
        .defaultValue(180).range(5, 900).sliderRange(5, 300)
        .visible(() -> itemFinderEnabled.get() && itemJournalEnabled.get()).build());

    private final Setting<Boolean> itemJournalAlert = sgReceivedItems.add(new BoolSetting.Builder()
        .name("item-journal-chat-alert").description("Notify in chat when a complete sample records observations.")
        .defaultValue(false).visible(() -> itemFinderEnabled.get() && itemJournalEnabled.get()).build());

    private final Setting<ReceivedItemJournal.Filter> itemJournalFilter = sgReceivedItems.add(new EnumSetting.Builder<ReceivedItemJournal.Filter>()
        .name("item-journal-filter").description("Filter historical events by newly observed matches or count changes.")
        .defaultValue(ReceivedItemJournal.Filter.All).visible(() -> itemFinderEnabled.get() && itemJournalEnabled.get()).build());

    private final Setting<String> itemJournalSearch = sgReceivedItems.add(new StringSetting.Builder()
        .name("item-journal-search").description("Filter historical observations by item name or registry ID.")
        .defaultValue("").visible(() -> itemFinderEnabled.get() && itemJournalEnabled.get()).build());

    private final Setting<Integer> individualBeamHeight = sgBeams.add(new IntSetting.Builder()
        .name("individual-beam-height").description("Maximum height of individual storage markers in blocks.")
        .defaultValue(24).range(2, 128).sliderRange(2, 64).visible(individualBeams::get).build());

    private final Setting<Keybind> inspectMarker = sgReceipt.add(new KeybindSetting.Builder()
        .name("inspect-marker")
        .description("Hold while aiming at a storage block marker to pin its receipt. Hold again away from a marker to review the last pin.")
        .onChanged(_ -> clearReceipt())
        .build()
    );

    private final Setting<Keybind> saveAimedMarker = sgReceipt.add(new KeybindSetting.Builder()
        .name("save-aimed-marker")
        .description("Press while aiming at a storage block marker to save it as a waypoint.")
        .onChanged(_ -> waypointRequested = false)
        .build()
    );

    private final Setting<Boolean> expertReceipt = sgReceipt.add(new BoolSetting.Builder()
        .name("expert-receipt")
        .description("Shows coordinates, data source and the three most recent observations.")
        .defaultValue(false)
        .visible(() -> inspectMarker.get().isSet())
        .build()
    );

    private final Setting<Boolean> storageSightings = sgSightings.add(new BoolSetting.Builder()
        .name("last-seen-storage")
        .description("Remember storage when chunks leave the client cache; its current state is unknown.")
        .defaultValue(false)
        .onChanged(_ -> clearSightings())
        .build());

    private final Setting<Integer> sightingSeconds = sgSightings.add(new IntSetting.Builder()
        .name("sighting-seconds")
        .description("How long to keep a last-seen storage location, up to 512 locations.")
        .defaultValue(120).range(1, 900).sliderRange(1, 300).visible(storageSightings::get).build());

    private final Setting<StorageSightingBrowser.Category> sightingBrowserCategory = sgSightings.add(new EnumSetting.Builder<StorageSightingBrowser.Category>()
        .name("browser-storage-type").description("Filter the historical sightings browser by storage type.")
        .defaultValue(StorageSightingBrowser.Category.All).visible(storageSightings::get).build());

    private final Setting<StorageSightingBrowser.Order> sightingBrowserOrder = sgSightings.add(new EnumSetting.Builder<StorageSightingBrowser.Order>()
        .name("browser-order").description("Order historical storage locations or chunks in the browser.")
        .defaultValue(StorageSightingBrowser.Order.Nearest).visible(storageSightings::get).build());

    private final Setting<String> sightingBrowserSearch = sgSightings.add(new StringSetting.Builder()
        .name("browser-search").description("Filter historical locations by type or coordinates; refresh the browser after editing.")
        .defaultValue("").visible(storageSightings::get).build());

    private final Setting<Integer> sightingBrowserRange = sgSightings.add(new IntSetting.Builder()
        .name("browser-range").description("Maximum 3D distance to historical sightings; zero shows all.")
        .defaultValue(0).range(0, 30000).sliderRange(0, 2048).visible(storageSightings::get).build());

    private final Setting<Boolean> showSightingLabels = sgSightings.add(new BoolSetting.Builder()
        .name("sighting-labels").description("Show the storage type and time since it was last seen.")
        .defaultValue(true).visible(storageSightings::get).build());

    private final Setting<SettingColor> sightingColor = sgSightings.add(new ColorSetting.Builder()
        .name("sighting-color").description("Color for historical storage outlines and labels.")
        .defaultValue(new SettingColor(255, 190, 65, 220)).visible(storageSightings::get).build());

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

    private final Setting<Boolean> showLiveLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("live-storage-labels")
        .description("Show the type and distance of nearby visible storage markers.")
        .defaultValue(false).onChanged(enabled -> { if (!enabled) clearLiveLabels(); }).build());

    private final Setting<Integer> liveLabelLimit = sgGeneral.add(new IntSetting.Builder()
        .name("live-label-limit")
        .description("Maximum nearby storage labels; crowded labels may be hidden.")
        .defaultValue(16).range(1, 64).sliderRange(1, 64).visible(showLiveLabels::get).build());

    private final Setting<Boolean> receivedItemDetails = sgGeneral.add(new BoolSetting.Builder()
        .name("received-item-details")
        .description("Show received shelf and campfire items and shulker item contents in live labels when available.")
        .defaultValue(true).visible(showLiveLabels::get).build());

    private final Setting<Boolean> receivedStateDetails = sgGeneral.add(new BoolSetting.Builder()
        .name("received-state-details")
        .description("Show received block states such as book slots, brewing bottles, and whether furnaces are lit.")
        .defaultValue(false).visible(showLiveLabels::get).build());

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
        .description("Scans received block states over successive ticks to highlight storage even when its block entity is missing.")
        .defaultValue(true)
        .onChanged(enabled -> resetStorageScan())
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

    private final Setting<Boolean> compactPacketLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("compact-packet-labels")
        .description("Prioritize newer storage reports, keep labels near their markers, and leave chat and notifications clear.")
        .defaultValue(false).visible(packetReportMarkers::get).build());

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

    public final Setting<Boolean> softGlow = sgGeneral.add(new BoolSetting.Builder()
        .name("soft-glow").description("Add a soft halo around shader outlines.")
        .defaultValue(true).visible(() -> mode.get() == Mode.Shader).build());

    public final Setting<Integer> glowRadius = sgGeneral.add(new IntSetting.Builder()
        .name("glow-radius").description("Width of the soft halo in pixels.")
        .defaultValue(6).range(1, 12).sliderRange(1, 12)
        .visible(() -> mode.get() == Mode.Shader && softGlow.get()).build());

    private final Setting<Boolean> glowPulse = sgGeneral.add(new BoolSetting.Builder()
        .name("glow-pulse").description("Gently pulse the halo while keeping the outline steady.")
        .defaultValue(false).visible(() -> mode.get() == Mode.Shader && softGlow.get()).build());

    private final Setting<Double> glowPulseSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("glow-pulse-speed").description("Halo pulse cycles per second.")
        .defaultValue(0.6).range(0.25, 3).sliderRange(0.25, 3)
        .visible(() -> mode.get() == Mode.Shader && softGlow.get() && glowPulse.get()).build());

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
        .description("Controls the halo strength in Shader mode.")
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
        resetStorageScan();
        clearPacketReports();
        clearReceipt();
        clearSightings();
        clearLiveLabels();
        clearStorageGroups();
        clearItemFinder();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        openedStorage.clear();
        resetStorageScan();
        clearPacketReports();
        clearReceipt();
        clearSightings();
        clearLiveLabels();
        clearStorageGroups();
        clearItemFinder();
    }

    public boolean wantsPacketReports() { return isActive() && packetReportMarkers.get(); }

    public boolean wantsStorageSightings() { return isActive() && storageSightings.get(); }

    public boolean wantsChunkUnloadEvents() { return isActive() && (storageSightings.get() || blockStateFallback.get()); }

    private void clearSightings() {
        sightings.clear();
        sightingLayout.clear();
        sightingLevel = null;
    }

    private void syncSightings() {
        if (sightingLevel == mc.level) return;
        clearSightings();
        sightingLevel = mc.level;
    }

    @EventHandler
    private void onChunkUnloading(ChunkUnloadingEvent event) {
        if (mc.level == null) return;
        if (wantsStorageSightings()) {
            syncSightings();
            captureSightings(event.chunk(), System.nanoTime());
        }
        if (scanLevel == mc.level) blockStates.forget(event.chunk());
    }

    @EventHandler
    private void onChunkViewChanging(ChunkViewChangingEvent event) {
        if (!wantsStorageSightings() || mc.level == null) return;
        syncSightings();
        long now = System.nanoTime();
        for (var candidate : Utils.chunks()) {
            if (!(candidate instanceof LevelChunk chunk)) continue;
            var pos = chunk.getPos();
            if (!StorageSightings.leavesView(pos, event.centerX(), event.centerZ(), event.radius())) continue;
            // The cache can retain old slots outside the current view. Only capture a chunk
            // that Minecraft still recognizes as loaded before its view changes.
            if (mc.level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false) != chunk) continue;
            captureSightings(chunk, now);
        }
    }

    private void captureSightings(LevelChunk chunk, long now) {

        for (BlockEntity entity : chunk.getBlockEntities().values()) {
            if (entity.isRemoved()) continue;
            BlockPos pos = entity.getBlockPos();
            BlockState state = chunk.getBlockState(pos);
            if (StorageBlockStates.type(state) == entity.getType() && entity.getType().isValid(state)) {
                sightings.observe(pos, entity.getType(), now);
            }
        }

        if (blockStateFallback.get() && scanLevel == mc.level) {
            for (BlockPos pos : blockStates.positions(chunk)) {
                BlockState state = chunk.getBlockState(pos);
                BlockEntityType<?> type = StorageBlockStates.type(state);
                if (type == null) continue;
                BlockEntity entity = chunk.getBlockEntities().get(pos);
                if (entity != null && !entity.isRemoved() && entity.getType() == type) continue;
                sightings.observe(pos, type, now);
            }
        }
    }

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

    private void resetStorageScan() {
        blockStates.clear();
        scanLevel = null;
        seedStorageScan = true;
    }

    private void syncStorageScan() {
        if (scanLevel != mc.level) {
            resetStorageScan();
            scanLevel = mc.level;
        }
    }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (mc.level == null) return;
        if (storageSightings.get()) {
            syncSightings();
            sightings.onChunkLoaded(event.chunk().getPos());
        }
        if (!blockStateFallback.get()) return;
        syncStorageScan();
        // Full chunk packets can replace sections in place, including during a partial scan.
        blockStates.restart(event.chunk());
        // Observe the refresh before the scanner can finish it on the next tick.
        BlockPos pos = receipt.pos();
        if (receiptLevel == mc.level && pos != null
            && SectionPos.blockToSectionCoord(pos.getX()) == event.chunk().getPos().x()
            && SectionPos.blockToSectionCoord(pos.getZ()) == event.chunk().getPos().z()) updateReceipt();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.level == null) return;
        syncReceiptLevel();
        tickStorageGroups();
        tickItemFinder();
        if (storageSightings.get()) {
            syncSightings();
            sightings.expire(System.nanoTime(), sightingSeconds.get() * 1_000_000_000L);
        }
        if (!blockStateFallback.get()) {
            updateReceipt();
            return;
        }
        syncStorageScan();
        if (seedStorageScan) {
            seedStorageScan = false;
            for (var access : Utils.chunks()) if (access instanceof LevelChunk chunk) blockStates.queue(chunk);
        }
        var chunks = mc.level.getChunkSource();
        blockStates.tick(STORAGE_SCAN_BUDGET, pos -> chunks.getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false));
        updateReceipt();
    }

    private void clearStorageGroups() {
        clusterSnapshot.clear();
        clusterScan = null;
        clusterGroups = List.of();
        clusterLevel = null;
        clusterCaptureRequested = clusterCapturing = clusterTruncated = clusterScanTruncated = clusterResultTruncated = false;
        clusterRefreshTicks = clusterFilterHash = 0;
        clusterScanTime = clusterResultTime = 0;
    }

    private void tickStorageGroups() {
        if (!storageGroups.get()) return;
        int filter = storageGroupFilter();
        if (clusterLevel != mc.level || clusterFilterHash != filter) {
            clearStorageGroups();
            clusterLevel = mc.level;
            clusterFilterHash = filter;
        }
        if (clusterScan != null) {
            clusterScan.advance(CLUSTER_SCAN_BUDGET);
            if (clusterScan.done()) {
                clusterGroups = clusterScan.groups();
                clusterResultTime = clusterScanTime;
                clusterResultTruncated = clusterScanTruncated;
                clusterScan = null;
                clusterRefreshTicks = 20;
            }
        } else if (!clusterCaptureRequested && --clusterRefreshTicks <= 0) clusterCaptureRequested = true;
    }

    private int storageGroupFilter() {
        return Objects.hash(storageBlocks.get(), shelves.get(), hideOpened.get(), blockStateFallback.get(), groupRadius.get(), groupMinimum.get());
    }

    private Set<BlockPos> openedBlocks() {
        var connection = mc.getConnection();
        return connection == null || mc.level == null ? Set.of() : openedStorage.in(connection, mc.level.dimension());
    }

    @EventHandler
    private void onBlockUpdate(BlockUpdateEvent event) {
        if (mc.level == null || event.oldState == null) return;
        BlockPos pos = event.pos;
        if (blockStateFallback.get() && StorageBlockStates.type(event.oldState) != StorageBlockStates.type(event.newState)) {
            LevelChunk chunk = loadedChunkAt(pos);
            if (chunk != null) blockStates.update(chunk, pos, event.newState);
        }
        if (receiptLevel == mc.level && pos.equals(receipt.pos()) && event.oldState.getBlock() != event.newState.getBlock()) {
            updateReceipt();
        }
    }

    private void clearReceipt() {
        receipt.clear();
        receiptLevel = null;
        receiptLocked = false;
        waypointRequested = false;
        receiptRayStart = null;
        receiptRayEnd = null;
        receiptCandidate = null;
    }

    private void syncReceiptLevel() {
        if (receiptLevel == mc.level) return;
        clearReceipt();
        receiptLevel = mc.level;
    }

    private boolean inspecting() {
        return mc.level != null && mc.gui.screen() == null && !mc.gui.hud.isHidden() && inspectMarker.get().isPressed();
    }

    @EventHandler
    private void onWaypointKey(KeyInputEvent event) {
        if (event.action == KeyAction.Press && saveAimedMarker.get().matches(event.input)) requestAimedWaypoint();
    }

    @EventHandler
    private void onWaypointMouse(MouseClickEvent event) {
        if (event.action == KeyAction.Press && saveAimedMarker.get().matches(event.input)) requestAimedWaypoint();
    }

    private void requestAimedWaypoint() {
        if (mc.level == null || mc.player == null || mc.gui.screen() != null || mc.gui.hud.isHidden()) return;
        syncReceiptLevel();
        waypointRequested = true;
    }

    private LevelChunk loadedChunkAt(BlockPos pos) {
        return mc.level.getChunkSource().getChunk(SectionPos.blockToSectionCoord(pos.getX()),
            SectionPos.blockToSectionCoord(pos.getZ()), ChunkStatus.FULL, false);
    }

    private void updateReceipt() {
        BlockPos pos = receipt.pos();
        if (pos == null) return;

        LevelChunk chunk = loadedChunkAt(pos);
        if (chunk == null) {
            receipt.observe(StorageMarkerReceipt.Status.Unloaded, null, reportTime());
            return;
        }

        BlockState state = chunk.getBlockState(pos);
        var entity = chunk.getBlockEntities().get(pos);
        boolean validEntity = entity != null && !entity.isRemoved() && entity.getType().isValid(state);
        var type = validEntity ? entity.getType() : StorageBlockStates.type(state);
        StorageMarkerReceipt.Status status;
        if (type == null) status = StorageMarkerReceipt.Status.Changed;
        else if (storageColor(type) == null) status = StorageMarkerReceipt.Status.Filtered;
        else if (hideOpened.get() && openedBlocks().contains(pos)) status = StorageMarkerReceipt.Status.HiddenOpened;
        else if (validEntity) status = StorageMarkerReceipt.Status.BlockEntity;
        else if (!blockStateFallback.get()) status = StorageMarkerReceipt.Status.FallbackOff;
        else if (blockStates.positions(chunk).contains(pos)) status = StorageMarkerReceipt.Status.BlockState;
        else if (blockStates.isPending(chunk)) status = StorageMarkerReceipt.Status.Scanning;
        else status = StorageMarkerReceipt.Status.NotIndexed;

        receipt.observe(status, state.getBlock(), reportTime());
    }

    private void beginReceiptSelection() {
        syncReceiptLevel();
        if (waypointRequested && (mc.player == null || mc.gui.screen() != null || mc.gui.hud.isHidden())) waypointRequested = false;
        if (!inspecting() && !waypointRequested) {
            receiptLocked = false;
            return;
        }
        if (receiptLocked && !waypointRequested) return;
        var camera = mc.gameRenderer.mainCamera();
        receiptRayStart = camera.position();
        receiptRayEnd = receiptRayStart.add(Vec3.directionFromRotation(camera.xRot(), camera.yRot()).scale(4_096));
        receiptCandidate = null;
        receiptDistance = Double.POSITIVE_INFINITY;
    }

    private void considerReceipt(BlockPos pos, AABB bounds) {
        if (receiptRayStart == null) return;
        var hit = bounds.clip(receiptRayStart, receiptRayEnd);
        if (hit.isEmpty() && !bounds.contains(receiptRayStart)) return;
        double distance = hit.isPresent() ? receiptRayStart.distanceToSqr(hit.get()) : 0;
        if (distance >= receiptDistance) return;
        receiptDistance = distance;
        receiptCandidate = pos;
    }

    private void finishReceiptSelection() {
        boolean requested = waypointRequested;
        waypointRequested = false;
        boolean selected = receipt.selectIfPresent(receiptCandidate);
        if (selected) {
            receiptLocked = true;
            updateReceipt();
        }
        receiptRayStart = null;
        receiptRayEnd = null;
        receiptCandidate = null;
        if (requested) {
            if (selected) saveSelectedMarker();
            else warning("Aim at a storage block marker to save it.");
        }
    }

    @EventHandler
    private void onReceiptOverlay(Render2DEvent event) {
        if (!inspecting()) return;
        syncReceiptLevel();
        var current = receipt.current();
        List<String> lines = new ArrayList<>();
        lines.add(receiptLocked ? "Marker receipt" : current != null ? "Last selected marker" : "Marker receipt");
        if (current == null) lines.add("Aim at a storage block marker to inspect it.");
        else {
            lines.add(current.status().label);
            lines.add(saveAimedMarker.get().isSet() ? "Press " + saveAimedMarker.get() + " to save an aimed block marker."
                : "Save waypoint in Storage ESP settings.");
            if (expertReceipt.get()) {
                lines.add(receipt.pos().toShortString());
                long now = reportTime();
                for (var observation : receipt.history()) {
                    String block = observation.block() == null ? "" : " | " + BuiltInRegistries.BLOCK.getKey(observation.block()).getPath();
                    lines.add(Math.max(0, now - observation.millis()) / 1000 + "s: " + observation.status().source + block);
                }
            }
        }

        int lineHeight = mc.font.lineHeight + 2;
        int maxWidth = event.screenWidth - 16;
        int visible = Math.min(lines.size(), (event.screenHeight - 16) / lineHeight);
        if (maxWidth < 20 || visible < 1) return;
        int width = 0;
        for (int i = 0; i < visible; i++) {
            String line = lines.get(i);
            if (mc.font.width(line) > maxWidth) {
                line = mc.font.plainSubstrByWidth(line, maxWidth - mc.font.width("...")) + "...";
                lines.set(i, line);
            }
            width = Math.max(width, mc.font.width(line));
        }
        int x = (event.screenWidth - width) / 2;
        event.graphics.fill(x - 4, 4, x + width + 4, 12 + visible * lineHeight, 0xE0181B21);
        for (int i = 0; i < visible; i++) {
            event.graphics.text(mc.font, lines.get(i), x, 8 + i * lineHeight, i == 0 ? 0xFF8ADFFC : 0xFFF0F2F5);
        }
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();

        // Button to Clear Interacted Blocks
        WButton clear = list.add(theme.button("Clear Rendering Cache")).expandX().widget();

        clear.action = openedStorage::clear;

        WButton save = list.add(theme.button("Save Selected Marker as Waypoint")).expandX().widget();
        save.action = this::saveSelectedMarker;

        if (itemFinderEnabled.get()) addReceivedItemBrowser(theme, list);
        if (itemFinderEnabled.get() && itemJournalEnabled.get()) addItemJournalBrowser(theme, list);

        list.add(theme.label("Observed storage groups: centers are approximate."));
        WTable groupTable = list.add(theme.table()).widget();
        int[] groupPage = {0};
        fillStorageGroupBrowser(theme, groupTable, groupPage);
        var groupControls = list.add(theme.horizontalList()).widget();
        groupControls.add(theme.button("Previous groups")).widget().action = () -> {
            groupPage[0] = Math.max(0, groupPage[0] - 1);
            fillStorageGroupBrowser(theme, groupTable, groupPage);
        };
        groupControls.add(theme.button("Next groups")).widget().action = () -> {
            groupPage[0]++;
            fillStorageGroupBrowser(theme, groupTable, groupPage);
        };
        groupControls.add(theme.button("Refresh groups")).widget().action = () -> fillStorageGroupBrowser(theme, groupTable, groupPage);

        list.add(theme.label("Historical storage: unloaded and unconfirmed; enable Last Seen Storage."));
        WTable table = list.add(theme.table()).widget();
        int[] page = {0};
        boolean[] groups = {false};
        ChunkPos[] selectedChunk = {null};
        fillSightingBrowser(theme, table, page, groups, selectedChunk);
        var controls = list.add(theme.horizontalList()).widget();
        var previous = controls.add(theme.button("Previous")).widget();
        previous.action = () -> { page[0] = Math.max(0, page[0] - 1); fillSightingBrowser(theme, table, page, groups, selectedChunk); };
        var next = controls.add(theme.button("Next")).widget();
        next.action = () -> { page[0]++; fillSightingBrowser(theme, table, page, groups, selectedChunk); };
        var switchView = controls.add(theme.button("Locations / chunks")).widget();
        switchView.action = () -> { groups[0] = !groups[0]; selectedChunk[0] = null; page[0] = 0; fillSightingBrowser(theme, table, page, groups, selectedChunk); };
        var refresh = controls.add(theme.button("Refresh sightings")).widget();
        refresh.action = () -> fillSightingBrowser(theme, table, page, groups, selectedChunk);
        var clearSightings = list.add(theme.button("Clear historical storage")).expandX().widget();
        clearSightings.action = () -> {
            if (sightingLevel != null && sightingLevel == mc.level) sightings.clear();
            selectedChunk[0] = null;
            page[0] = 0;
            fillSightingBrowser(theme, table, page, groups, selectedChunk);
        };
        return list;
    }

    private static final int ITEM_FINDER_INTERVAL_TICKS = 40;
    private static final int ITEM_FINDER_MAX_STACKS_PER_SOURCE = 64;
    private static final long ITEM_FINDER_MAX_AGE_NANOS = 10_000_000_000L;

    private record ItemFinderConfig(String query, ReceivedItemFinder.SourceFilter source, int range, int limit) {}

    private ClientLevel itemFinderLevel;
    private ItemFinderConfig itemFinderConfig;
    private ReceivedItemFinder.Snapshot itemFinderSnapshot;
    private boolean itemFinderRequested;
    private int itemFinderTicks;
    private final ReceivedItemJournal itemJournal = new ReceivedItemJournal();
    private ReceivedItemFinder.Snapshot itemJournalLastSample;

    private ItemFinderConfig currentItemFinderConfig() {
        return new ItemFinderConfig(itemFinderQuery.get(), itemFinderSource.get(), itemFinderRange.get(), itemFinderLimit.get());
    }

    private void clearItemFinder() {
        itemFinderLevel = null;
        itemFinderConfig = null;
        itemFinderSnapshot = null;
        itemFinderRequested = false;
        itemFinderTicks = 0;
        clearItemJournal();
    }

    private void clearItemJournal() {
        itemJournal.clear();
        itemJournalLastSample = null;
    }

    private void tickItemFinder() {
        if (!itemFinderEnabled.get() || mc.level == null || mc.player == null) {
            if (itemFinderLevel != null) clearItemFinder();
            return;
        }
        ItemFinderConfig config = currentItemFinderConfig();
        if (itemFinderLevel != mc.level || !config.equals(itemFinderConfig)) {
            clearItemFinder();
            itemFinderLevel = mc.level;
            itemFinderConfig = config;
        }
        tickItemJournal();
        if (--itemFinderTicks <= 0) {
            itemFinderRequested = true;
            itemFinderTicks = ITEM_FINDER_INTERVAL_TICKS;
        }
    }

    private void tickItemJournal() {
        if (!itemJournalEnabled.get()) return;
        long now = System.nanoTime();
        long lifetime = itemJournalSeconds.get() * 1_000_000_000L;
        itemJournal.prune(now, itemJournalLimit.get(), lifetime);
        ReceivedItemFinder.Snapshot snapshot = itemFinderSnapshot;
        if (snapshot == null || !ReceivedItemFinder.fresh(snapshot.observedAt(), now, ITEM_FINDER_MAX_AGE_NANOS)) {
            itemJournal.suspend();
            return;
        }
        if (snapshot == itemJournalLastSample) return;
        itemJournalLastSample = snapshot;
        var update = itemJournal.observe(snapshot, itemJournalLimit.get(), lifetime);
        if (itemJournalAlert.get() && update.newEvents() > 0) {
            info("%d received-item observation(s) changed. Open the item journal for details.", update.newEvents());
        }
    }

    private ReceivedItemFinder.Collector beginItemFinderCapture() {
        if (!itemFinderEnabled.get() || !itemFinderRequested || itemFinderLevel != mc.level
            || mc.player == null || !currentItemFinderConfig().equals(itemFinderConfig)) return null;
        itemFinderRequested = false;
        Vec3 position = mc.player.position();
        if (!Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)) return null;
        return new ReceivedItemFinder.Collector(itemFinderConfig.query(), itemFinderConfig.source(), itemFinderConfig.limit(),
            position.x, position.y, position.z, itemFinderConfig.range());
    }

    private void captureReceivedBlockItems(ReceivedItemFinder.Collector collector, BlockEntity entity) {
        if (collector == null) return;
        BlockPos pos = entity.getBlockPos();
        if (entity instanceof ShelfBlockEntity shelf) {
            captureReceivedStacks(collector, ReceivedItemFinder.Source.Shelf, pos, shelf.getItems());
        } else if (entity instanceof CampfireBlockEntity campfire) {
            captureReceivedStacks(collector, ReceivedItemFinder.Source.Campfire, pos, campfire.getItems());
        }
    }

    private static void captureReceivedStacks(ReceivedItemFinder.Collector collector, ReceivedItemFinder.Source source,
                                              BlockPos pos, Iterable<ItemStack> stacks) {
        if (!collector.beginSource(source, pos)) return;
        int visited = 0;
        for (ItemStack stack : stacks) {
            if (visited++ >= ITEM_FINDER_MAX_STACKS_PER_SOURCE) {
                collector.markPartial();
                break;
            }
            offerReceivedStack(collector, source, pos, stack);
        }
    }

    private static void offerReceivedStack(ReceivedItemFinder.Collector collector, ReceivedItemFinder.Source source,
                                           BlockPos pos, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return;
        collector.offer(source, pos, id.toString(), stack.getHoverName().getString(), stack.getCount());
    }

    private static void captureReceivedEntityItems(ReceivedItemFinder.Collector collector, Entity entity) {
        if (collector == null || entity.isRemoved()
            || StorageEntityData.classify(entity, false, true) != StorageEntityData.Kind.FILLED_SHULKER_ITEM) return;
        ItemStack item = StorageEntityData.displayedItem(entity);
        ItemContainerContents contents = item.get(DataComponents.CONTAINER);
        if (contents == null) return;
        BlockPos pos = entity.blockPosition();
        var source = ReceivedItemFinder.Source.ShulkerItem;
        if (!collector.beginSource(source, pos)) return;
        int visited = 0;
        for (var stack : contents.nonEmptyItems()) {
            if (visited++ >= ITEM_FINDER_MAX_STACKS_PER_SOURCE) {
                collector.markPartial();
                break;
            }
            ItemStack itemStack = stack.withCount(1).create();
            if (itemStack.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(itemStack.getItem());
            if (id != null) collector.offer(source, pos, id.toString(), itemStack.getHoverName().getString(), stack.count());
        }
    }

    private boolean currentItemFinderSnapshot(ClientLevel level, ReceivedItemFinder.Snapshot snapshot) {
        return isActive() && itemFinderEnabled.get() && level != null && level == mc.level
            && level == itemFinderLevel && mc.player != null && snapshot != null
            && currentItemFinderConfig().equals(itemFinderConfig)
            && ReceivedItemFinder.fresh(snapshot.observedAt(), System.nanoTime(), ITEM_FINDER_MAX_AGE_NANOS);
    }

    private void addReceivedItemBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Received item finder: observations may change."));
        WTable table = list.add(theme.table()).widget();
        int[] page = {0};
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous items")).widget().action = () -> {
            page[0] = Math.max(0, page[0] - 1);
            fillReceivedItemBrowser(theme, table, page);
        };
        controls.add(theme.button("Next items")).widget().action = () -> {
            page[0]++;
            fillReceivedItemBrowser(theme, table, page);
        };
        controls.add(theme.button("Refresh items")).widget().action = () -> fillReceivedItemBrowser(theme, table, page);
        fillReceivedItemBrowser(theme, table, page);
    }

    private void fillReceivedItemBrowser(GuiTheme theme, WTable table, int[] page) {
        table.clear();
        ClientLevel level = mc.level;
        ReceivedItemFinder.Snapshot snapshot = itemFinderSnapshot;
        if (!currentItemFinderSnapshot(level, snapshot)) {
            page[0] = 0;
            table.add(theme.label("Enable Received Item Finder in a world and wait for a sample."));
            return;
        }
        var current = StorageSightingBrowser.page(snapshot.entries(), page[0], 5);
        page[0] = current.index();
        String status = current.total() + " matching stacks · " + snapshot.searchedSources() + " sources";
        if (snapshot.partial()) status += " · partial sample";
        if (snapshot.omittedMatches() > 0) status += " · " + snapshot.omittedMatches() + " beyond limit";
        table.add(theme.label(status));
        table.row();
        table.add(theme.label("Page " + (current.index() + 1) + "/" + current.pages()
            + " · observed " + StorageSightingBrowser.age(System.nanoTime() - snapshot.observedAt()) + " ago"));
        table.row();
        for (var entry : current.entries()) {
            table.add(theme.label(entry.itemName() + " ×" + entry.count() + " · " + entry.source().label));
            table.row();
            table.add(theme.label(entry.itemId() + " · " + entry.pos().toShortString() + " · "
                + StorageSightingBrowser.distance(entry.distanceSquared())));
            table.row();
            var actions = table.add(theme.horizontalList()).widget();
            actions.add(theme.button("Copy observed XYZ")).widget().action = () -> copyReceivedItem(level, snapshot, entry);
            actions.add(theme.button("Save observed waypoint")).widget().action = () -> saveReceivedItem(level, snapshot, entry);
            table.row();
        }
    }

    private void copyReceivedItem(ClientLevel level, ReceivedItemFinder.Snapshot snapshot, ReceivedItemFinder.Entry entry) {
        if (!currentItemFinderSnapshot(level, snapshot)) {
            warning("That item observation expired; refresh the list.");
            return;
        }
        BlockPos pos = entry.pos();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ") - observed item " + entry.itemId());
        info("Copied the observed item location.");
    }

    private void saveReceivedItem(ClientLevel level, ReceivedItemFinder.Snapshot snapshot, ReceivedItemFinder.Entry entry) {
        if (!currentItemFinderSnapshot(level, snapshot)) {
            warning("That item observation expired; refresh the list.");
            return;
        }
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        String name = "Observed item";
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(entry.pos())
                && waypoint.name.get().equals(name)) {
                info("This observed location is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name(name).pos(entry.pos()).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the observed item location at %s.", entry.pos().toShortString());
    }

    private static final class ItemJournalMenu {
        int page;
        boolean locations;
        ReceivedItemJournal.LocationKey location;
    }

    private void addItemJournalBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Item journal: historical samples; current contents may differ."));
        WTable table = list.add(theme.table()).widget();
        var menu = new ItemJournalMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous events")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillItemJournalBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next events")).widget().action = () -> {
            menu.page++;
            fillItemJournalBrowser(theme, table, menu);
        };
        controls.add(theme.button("Events / locations")).widget().action = () -> {
            menu.locations = !menu.locations;
            menu.location = null;
            menu.page = 0;
            fillItemJournalBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh journal")).widget().action = () -> fillItemJournalBrowser(theme, table, menu);
        controls.add(theme.button("Copy journal CSV")).widget().action = this::copyItemJournal;
        var clear = list.add(theme.button("Clear item journal")).widget();
        clear.action = () -> {
            if (itemJournalAvailable(mc.level)) itemJournal.clearEvents();
            menu.page = 0;
            menu.location = null;
            fillItemJournalBrowser(theme, table, menu);
        };
        fillItemJournalBrowser(theme, table, menu);
    }

    private boolean itemJournalAvailable(ClientLevel level) {
        return isActive() && itemFinderEnabled.get() && itemJournalEnabled.get() && level != null
            && mc.level == level && itemFinderLevel == level && mc.player != null
            && currentItemFinderConfig().equals(itemFinderConfig);
    }

    private void fillItemJournalBrowser(GuiTheme theme, WTable table, ItemJournalMenu menu) {
        table.clear();
        ClientLevel level = mc.level;
        if (!itemJournalAvailable(level)) {
            menu.page = 0;
            menu.location = null;
            table.add(theme.label("Enable Received Item Finder and Item Journal in a world."));
            return;
        }
        table.add(theme.label(itemJournal.state().label() + " · " + itemJournal.size() + " retained events"));
        table.row();
        table.add(theme.label("Missing sources are not reported as emptied."));
        table.row();
        var filter = itemJournalFilter.get();
        String search = itemJournalSearch.get();
        if (menu.locations && menu.location == null) {
            var locations = itemJournal.locations(filter, search);
            var page = StorageSightingBrowser.page(locations, menu.page, 5);
            menu.page = page.index();
            table.add(theme.label("Locations: " + page.total() + " · page " + (page.index() + 1) + "/" + page.pages()));
            table.row();
            for (var location : page.entries()) {
                var key = location.key();
                table.add(theme.label(key.source().label + " · " + key.pos().toShortString()
                    + " · " + location.events().size() + " event(s)"));
                table.row();
                var open = table.add(theme.button("View location events")).widget();
                open.action = () -> {
                    if (!itemJournalAvailable(level)) return;
                    menu.location = key;
                    menu.page = 0;
                    fillItemJournalBrowser(theme, table, menu);
                };
                table.row();
            }
            return;
        }

        var events = itemJournal.newestFirst(filter, search);
        if (menu.location != null) {
            var key = menu.location;
            events = events.stream().filter(event -> event.observation().key().source() == key.source()
                && event.observation().key().pos().equals(key.pos())).toList();
            var back = table.add(theme.button("Back to journal locations")).widget();
            back.action = () -> {
                menu.location = null;
                menu.page = 0;
                fillItemJournalBrowser(theme, table, menu);
            };
            table.row();
        }
        var page = StorageSightingBrowser.page(events, menu.page, 5);
        menu.page = page.index();
        table.add(theme.label("Events: " + page.total() + " · page " + (page.index() + 1) + "/" + page.pages()));
        table.row();
        long now = System.nanoTime();
        for (var event : page.entries()) {
            var observation = event.observation();
            var key = observation.key();
            String counts = event.kind() == ReceivedItemJournal.Kind.NewlyObserved
                ? " · observed " + event.after() : " · " + event.before() + " to " + event.after();
            table.add(theme.label(event.kind().label + counts + " · " + observation.itemName()));
            table.row();
            table.add(theme.label(key.source().label + " · " + key.pos().toShortString() + " · "
                + StorageSightingBrowser.age(Math.max(0, now - event.observedAt())) + " ago"));
            table.row();
            var actions = table.add(theme.horizontalList()).widget();
            actions.add(theme.button("Copy event XYZ")).widget().action = () -> copyItemJournalEvent(level, event);
            actions.add(theme.button("Save event waypoint")).widget().action = () -> saveItemJournalEvent(level, event);
            actions.add(theme.button("Forget event")).widget().action = () -> {
                if (currentItemJournalEvent(level, event)) itemJournal.remove(event);
                else warning("That historical observation expired; refresh the journal.");
                fillItemJournalBrowser(theme, table, menu);
            };
            table.row();
        }
    }

    private boolean currentItemJournalEvent(ClientLevel level, ReceivedItemJournal.Event event) {
        if (!itemJournalAvailable(level) || !itemJournal.contains(event)) return false;
        return ReceivedItemFinder.fresh(event.observedAt(), System.nanoTime(),
            itemJournalSeconds.get() * 1_000_000_000L);
    }

    private void copyItemJournalEvent(ClientLevel level, ReceivedItemJournal.Event event) {
        if (!currentItemJournalEvent(level, event)) {
            warning("That historical observation expired; refresh the journal.");
            return;
        }
        var key = event.observation().key();
        BlockPos pos = key.pos();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ") - historical item observation " + key.itemId());
        info("Copied the historical item observation.");
    }

    private void saveItemJournalEvent(ClientLevel level, ReceivedItemJournal.Event event) {
        if (!currentItemJournalEvent(level, event)) {
            warning("That historical observation expired; refresh the journal.");
            return;
        }
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        BlockPos pos = event.observation().key().pos();
        String name = "Historical item observation";
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals(name)) {
                info("This historical item location is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the historical observation at %s.", pos.toShortString());
    }

    private void copyItemJournal() {
        ClientLevel level = mc.level;
        if (!itemJournalAvailable(level)) {
            warning("Enable Received Item Finder and Item Journal in a world.");
            return;
        }
        long now = System.nanoTime();
        var events = itemJournal.newestFirst(itemJournalFilter.get(), itemJournalSearch.get()).stream()
            .filter(event -> currentItemJournalEvent(level, event)).toList();
        if (events.isEmpty()) {
            warning("No historical item observations match the journal filter.");
            return;
        }
        String csv = ReceivedItemJournalCsv.build(level.dimension().identifier().toString(), events, now);
        mc.keyboardHandler.setClipboard(csv);
        info("Copied %d historical item observation(s) as CSV.", events.size());
    }

    private void fillStorageGroupBrowser(GuiTheme theme, WTable table, int[] page) {
        table.clear();
        if (!isActive() || !storageGroups.get() || mc.level == null || mc.player == null || clusterLevel != mc.level) {
            page[0] = 0;
            table.add(theme.label("Enable Storage Groups in a world and wait for a scan."));
            return;
        }
        long observedAt = clusterResultTime;
        long now = System.nanoTime();
        if (clusterGroups.isEmpty() || !StorageGroupBrowser.isFresh(observedAt, clusterResultTime, now, CLUSTER_MAX_AGE_NANOS)
            || clusterFilterHash != storageGroupFilter()) {
            page[0] = 0;
            table.add(theme.label("No recent groups; return to the world and refresh."));
            return;
        }
        ClientLevel observedLevel = mc.level;
        Vec3 origin = mc.player.position();
        var entries = StorageGroupBrowser.nearest(clusterGroups, origin.x, origin.y, origin.z);
        var current = StorageSightingBrowser.page(entries, page[0], 5);
        page[0] = current.index();
        table.add(theme.label((clusterResultTruncated ? "Partial scan · " : "") + current.total()
            + " groups · page " + (current.index() + 1) + "/" + current.pages()));
        table.row();
        for (var entry : current.entries()) {
            table.add(theme.label(entry.group().blocks() + " observed blocks · "
                + StorageSightingBrowser.distance(entry.distanceSquared()) + " · seen "
                + StorageSightingBrowser.age(now - observedAt) + " ago"));
            table.row();
            table.add(theme.label("Approximate center: " + entry.center().toShortString()));
            table.row();
            var actions = table.add(theme.horizontalList()).widget();
            actions.add(theme.button("Copy center")).widget().action = () -> copyStorageGroup(entry, observedLevel, observedAt);
            actions.add(theme.button("Save center")).widget().action = () -> saveStorageGroup(entry, observedLevel, observedAt);
            table.row();
        }
    }

    private boolean currentStorageGroup(StorageGroupBrowser.Entry entry, ClientLevel observedLevel, long observedAt) {
        return isActive() && storageGroups.get() && mc.player != null && observedLevel != null
            && observedLevel == mc.level && observedLevel == clusterLevel && clusterFilterHash == storageGroupFilter()
            && StorageGroupBrowser.canAct(entry, clusterGroups, observedAt, clusterResultTime, System.nanoTime(), CLUSTER_MAX_AGE_NANOS);
    }

    private void copyStorageGroup(StorageGroupBrowser.Entry entry, ClientLevel level, long observedAt) {
        if (!currentStorageGroup(entry, level, observedAt)) {
            warning("That group changed or expired; refresh the groups list.");
            return;
        }
        BlockPos pos = entry.center();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ") - approximate observed storage group center");
        info("Copied the approximate group center.");
    }

    private void saveStorageGroup(StorageGroupBrowser.Entry entry, ClientLevel level, long observedAt) {
        if (!currentStorageGroup(entry, level, observedAt)) {
            warning("That group changed or expired; refresh the groups list.");
            return;
        }
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        BlockPos pos = entry.center();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals("Observed storage group")) {
                info("This group center is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name("Observed storage group").pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved approximate storage group center at %s.", pos.toShortString());
    }

    private void fillSightingBrowser(GuiTheme theme, WTable table, int[] page, boolean[] groups, ChunkPos[] selectedChunk) {
        table.clear();
        if (!isActive() || !storageSightings.get() || mc.level == null || mc.player == null) {
            page[0] = 0;
            table.add(theme.label("Enable Storage ESP and Last Seen Storage in a world."));
            return;
        }
        if (sightingLevel != mc.level) {
            page[0] = 0;
            table.add(theme.label("No sightings yet; return to the world and explore."));
            return;
        }
        ClientLevel menuLevel = mc.level;
        var player = mc.player.position();
        Set<BlockPos> opened = openedBlocks();
        var snapshot = StorageSightingBrowser.build(sightings.newestFirst(), player.x, player.y, player.z,
            System.nanoTime(), sightingSeconds.get() * 1_000_000_000L, sightingBrowserCategory.get(),
            sightingBrowserOrder.get(), sightingBrowserSearch.get(), sightingBrowserRange.get(),
            sighting -> showSighting(sighting, opened), this::packetTypeName);
        if (groups[0] && selectedChunk[0] == null) {
            var current = StorageSightingBrowser.page(snapshot.groups(), page[0], 5);
            page[0] = current.index();
            table.add(theme.label("Chunks: " + current.total() + " | page " + (current.index() + 1) + "/" + current.pages()));
            table.row();
            for (var group : current.entries()) {
                table.add(theme.label("Chunk " + group.chunk().x() + ", " + group.chunk().z() + " | " + group.entries().size()
                    + " locations | newest " + StorageSightingBrowser.age(group.newestAgeNanos())
                    + " | nearest " + StorageSightingBrowser.distance(group.nearest().distanceSquared())));
                table.row();
                var view = table.add(theme.button("View chunk")).widget();
                view.action = () -> { selectedChunk[0] = group.chunk(); page[0] = 0; fillSightingBrowser(theme, table, page, groups, selectedChunk); };
                table.row();
            }
        } else {
            var entries = selectedChunk[0] == null ? snapshot.entries() : StorageSightingBrowser.inChunk(snapshot, selectedChunk[0]);
            var current = StorageSightingBrowser.page(entries, page[0], 5);
            page[0] = current.index();
            String title = selectedChunk[0] == null ? "Locations" : "Chunk " + selectedChunk[0].x() + ", " + selectedChunk[0].z();
            table.add(theme.label(title + ": " + current.total() + " | page " + (current.index() + 1) + "/" + current.pages()));
            table.row();
            if (selectedChunk[0] != null) {
                var back = table.add(theme.button("Back to chunks")).widget();
                back.action = () -> { selectedChunk[0] = null; page[0] = 0; fillSightingBrowser(theme, table, page, groups, selectedChunk); };
                table.row();
            }
            for (var entry : current.entries()) {
                table.add(theme.label(entry.typeName() + " | " + entry.pos().toShortString() + " | "
                    + StorageSightingBrowser.age(entry.ageNanos()) + " ago | " + StorageSightingBrowser.distance(entry.distanceSquared())));
                table.row();
                var actions = table.add(theme.horizontalList()).widget();
                var save = actions.add(theme.button("Save waypoint")).widget();
                save.action = () -> saveSighting(entry, menuLevel);
                var copy = actions.add(theme.button("Copy XYZ")).widget();
                copy.action = () -> copySighting(entry, menuLevel);
                var forget = actions.add(theme.button("Forget")).widget();
                forget.action = () -> {
                    if (currentSighting(entry, menuLevel)) sightings.remove(entry.pos());
                    else warning("That observation changed; refresh the browser.");
                    fillSightingBrowser(theme, table, page, groups, selectedChunk);
                };
                table.row();
            }
        }
    }

    private boolean currentSighting(StorageSightingBrowser.Entry entry, ClientLevel menuLevel) {
        if (!isActive() || !storageSightings.get() || menuLevel == null || menuLevel != mc.level || menuLevel != sightingLevel
            || mc.player == null || Math.max(0, System.nanoTime() - entry.seenAt()) >= sightingSeconds.get() * 1_000_000_000L) return false;
        StorageSightings.Sighting current = sightings.get(entry.pos());
        return current != null && current.type() == entry.type() && current.seenAtNanos() == entry.seenAt()
            && showSighting(current, openedBlocks());
    }

    private void saveSighting(StorageSightingBrowser.Entry entry, ClientLevel menuLevel) {
        if (!currentSighting(entry, menuLevel)) {
            warning("That observation changed or expired; refresh the browser.");
            return;
        }
        if (menuLevel.dimension() != Level.OVERWORLD && menuLevel.dimension() != Level.NETHER && menuLevel.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(entry.pos())
                && StorageMarkerReceipt.isStorageWaypointName(waypoint.name.get())) {
                info("This storage location is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name("Last seen storage").pos(entry.pos()).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved historical storage at %s; its current state is unknown.", entry.pos().toShortString());
    }

    private void copySighting(StorageSightingBrowser.Entry entry, ClientLevel menuLevel) {
        if (!currentSighting(entry, menuLevel)) {
            warning("That observation changed or expired; refresh the browser.");
            return;
        }
        BlockPos pos = entry.pos();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + menuLevel.dimension().identifier() + ") - last seen storage; current state unknown");
        info("Copied historical storage coordinates.");
    }

    private void saveSelectedMarker() {
        if (!isActive() || mc.level == null || mc.player == null || receiptLevel != mc.level || receipt.pos() == null) {
            warning("Inspect a storage marker first.");
            return;
        }
        if (mc.level.dimension() != Level.OVERWORLD && mc.level.dimension() != Level.NETHER && mc.level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        updateReceipt();
        String name = receipt.waypointName();
        if (name == null) { warning("No storage observation to save."); return; }
        BlockPos pos = receipt.pos();
        var dimension = PlayerUtils.getDimension();
        var waypoints = Waypoints.get();
        for (Waypoint waypoint : waypoints) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && StorageMarkerReceipt.isStorageWaypointName(waypoint.name.get())) {
                info("This storage location is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        waypoints.add(waypoint);
        info("Saved %s at %s.", name, pos.toShortString());
    }

    @EventHandler
    private void onBlockInteract(InteractBlockEvent event) {
        BlockPos pos = event.result.getBlockPos();
        BlockEntity blockEntity = mc.level.getBlockEntity(pos);

        BlockState state = mc.level.getBlockState(pos);
        if (blockEntity == null && (!blockStateFallback.get() || StorageBlockStates.type(state) == null)) return;

        if (mc.getConnection() == null) return;
        var interactedBlocks = openedBlocks();
        interactedBlocks.add(pos.immutable());
        if (isChest(state) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            interactedBlocks.add(pos.relative(ChestBlock.getConnectedDirection(state)));
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        liveLabels.clear();
        ReceivedItemFinder.Collector itemCapture = beginItemFinderCapture();
        individualBeamCandidates.clear();
        liveLabelLevel = mc.level;
        clusterCapturing = storageGroups.get() && clusterLevel == mc.level && clusterCaptureRequested && clusterScan == null;
        if (clusterCapturing) {
            clusterSnapshot.clear();
            clusterTruncated = !blockStateFallback.get() || scanLevel != mc.level;
        }
        beginReceiptSelection();
        count = 0;
        var interactedBlocks = openedBlocks();

        for (var chunkAccess : Utils.chunks()) {
            if (!(chunkAccess instanceof LevelChunk chunk)) continue;
            if (clusterCapturing && blockStateFallback.get() && blockStates.isPending(chunk)) clusterTruncated = true;

            var blockEntities = chunk.getBlockEntities();
            boolean itemChunkLoaded = itemCapture != null && mc.level.getChunkSource()
                .getChunk(chunk.getPos().x(), chunk.getPos().z(), ChunkStatus.FULL, false) == chunk;
            for (BlockEntity blockEntity : blockEntities.values()) {
                if (blockEntity.isRemoved()) continue;
                BlockPos pos = blockEntity.getBlockPos();
                BlockState state = chunk.getBlockState(pos);
                if (!blockEntity.getType().isValid(state)) continue;
                if (itemChunkLoaded) captureReceivedBlockItems(itemCapture, blockEntity);
                renderStorageBlock(event, pos, state, blockEntity, storageColor(blockEntity.getType()), interactedBlocks);
            }

            if (!blockStateFallback.get() || scanLevel != mc.level) continue;
            for (BlockPos pos : blockStates.positions(chunk)) {
                BlockState state = chunk.getBlockState(pos);
                BlockEntityType<?> type = StorageBlockStates.type(state);
                BlockEntity blockEntity = blockEntities.get(pos);
                if (blockEntity != null && !blockEntity.isRemoved() && blockEntity.getType() == type) continue;
                renderStorageBlock(event, pos, state, null, storageColor(type), interactedBlocks);
            }
        }

        if (clusterCapturing) {
            clusterScan = new StorageClusters.Scan(new ArrayList<>(clusterSnapshot), groupRadius.get(), groupMinimum.get());
            clusterScanTime = System.nanoTime();
            clusterScanTruncated = clusterTruncated;
            clusterCaptureRequested = false;
            clusterCapturing = false;
            clusterSnapshot.clear();
        }

        finishReceiptSelection();

        if (storageVehicles.get() || shulkerItems.get() || storageDisplays.get() || itemCapture != null) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                captureReceivedEntityItems(itemCapture, entity);
                Color color;
                AABB box;
                String labelName;
                Supplier<String> itemDetail = null;
                if (entity instanceof Display.BlockDisplay display) {
                    if (!storageDisplays.get() || display.blockRenderState() == null) continue;
                    if (storageColor(StorageBlockStates.type(display.blockRenderState().blockState())) == null) continue;
                    var camera = mc.gameRenderer.mainCamera();
                    box = StorageEntityData.displayBounds(display, event.tickDelta, camera.yRot(), camera.xRot());
                    if (box == null) continue;
                    color = storageDisplayColor.get();
                    labelName = showLiveLabels.get() ? display.blockRenderState().blockState().getBlock().getName().getString() + " display" : null;
                } else {
                    StorageEntityData.Kind kind = StorageEntityData.classify(entity, storageVehicles.get(), shulkerItems.get());
                    if (kind == null) continue;
                    color = switch (kind) {
                        case CHEST_VEHICLE -> chest.get();
                        case HOPPER_VEHICLE -> other.get();
                        case SHULKER_ITEM -> shulker.get();
                        case FILLED_SHULKER_ITEM -> filledShulkerItem.get();
                    };
                    labelName = switch (kind) {
                        case CHEST_VEHICLE -> "Chest vehicle";
                        case HOPPER_VEHICLE -> "Hopper minecart";
                        case SHULKER_ITEM -> "Shulker box item";
                        case FILLED_SHULKER_ITEM -> "Shulker box item (contents received)";
                    };
                    if (showLiveLabels.get() && receivedItemDetails.get() && kind == StorageEntityData.Kind.FILLED_SHULKER_ITEM) {
                        itemDetail = () -> StorageItemSummary.container(StorageEntityData.displayedItem(entity));
                    }
                    double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
                    double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
                    double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();
                    box = entity.getBoundingBox().move(x, y, z);
                    // Item displays can have an empty culling box.
                    box = box.inflate(Math.max(0, (0.4 - box.getXsize()) / 2), Math.max(0, (0.4 - box.getYsize()) / 2), Math.max(0, (0.4 - box.getZsize()) / 2));
                }

                var center = box.getCenter();
                if (!prepareColors(color, center.x, center.y, center.z)) continue;
                if (showLiveLabels.get()) considerLiveLabel(labelName, itemDetail, center.x, box.maxY + 0.15, center.z,
                    center.x, center.y, center.z, lineColor);
                drawTracer(event, center.x, center.y, center.z);
                if (mode.get() == Mode.Box) event.renderer.box(box, sideColor, lineColor, shapeMode.get(), 0);
                else renderShaderBox(box);
                count++;
            }
        }

        if (itemCapture != null) itemFinderSnapshot = itemCapture.finish(System.nanoTime());

        if (mesh.isBuilding()) renderStorageMask(event);

        drawStorageGroupBeams(event);
        if (individualBeams.get()) for (var beam : individualBeamCandidates.nearest()) {
            BlockPos pos = beam.pos();
            drawBeam(event, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                individualBeamHeight.get(), new Color(beam.color()));
        }

        if (storageSightings.get() && sightingLevel == mc.level) {
            for (var sighting : sightings.newestFirst()) {
                if (!showSighting(sighting, interactedBlocks)) continue;
                drawSighting(event, sighting.pos());
            }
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

    private void renderStorageMask(Render3DEvent event) {
        mesh.end();
        // A selected block entity can emit no triangles. Do not sample the old mask.
        if (mesh.getIndicesCount() == 0) return;

        var profiler = Profiler.get();
        profiler.push("project_u_storage_mask");
        try {
            MeshRenderer.begin()
                .attachments(PostProcessShaders.STORAGE_OUTLINE.framebuffer)
                .clearColor(Color.CLEAR)
                .pipeline(MeteorRenderPipelines.WORLD_COLORED)
                .mesh(mesh, event.matrices)
                .end();

            PostProcessShaders.STORAGE_OUTLINE.render();
        } finally {
            profiler.pop();
        }
    }

    private boolean showSighting(StorageSightings.Sighting sighting, Set<BlockPos> interactedBlocks) {
        BlockPos pos = sighting.pos();
        return storageColor(sighting.type()) != null && (!hideOpened.get() || !interactedBlocks.contains(pos))
            && loadedChunkAt(pos) == null;
    }

    private void drawSighting(Render3DEvent event, BlockPos pos) {
        // A broken frame separates historical locations from confirmed storage boxes.
        double x = pos.getX(), y = pos.getY() + 1.02, z = pos.getZ();
        Color color = sightingColor.get();
        double dash = 0.22;
        for (int i = 0; i < 2; i++) {
            double edge = i == 0 ? 0 : 1;
            event.renderer.line(x, y, z + edge, x + dash, y, z + edge, color);
            event.renderer.line(x + 1 - dash, y, z + edge, x + 1, y, z + edge, color);
            event.renderer.line(x + edge, y, z, x + edge, y, z + dash, color);
            event.renderer.line(x + edge, y, z + 1 - dash, x + edge, y, z + 1, color);
        }
    }

    @EventHandler
    private void onSightingLabels(Render2DEvent event) {
        if (!storageSightings.get() || !showSightingLabels.get() || sightingLevel != mc.level || mc.player == null) return;
        if (sightings.newestFirst().isEmpty()) return;
        sightingLayout.clear();
        WorldMarkerHudSpace.reserve(sightingLayout, event.graphics);
        sightingLabels.begin(event.graphics);
        var interactedBlocks = openedBlocks();
        long now = System.nanoTime();
        for (var sighting : sightings.newestFirst()) {
            if (!showSighting(sighting, interactedBlocks)) continue;
            BlockPos pos = sighting.pos();
            long age = Math.max(0, now - sighting.seenAtNanos()) / 1_000_000_000L;
            String text = "Last seen: " + packetTypeName(sighting.type()) + " (" + age + "s)";
            sightingLabelPos.set(pos.getX() + 0.5, pos.getY() + 1.15, pos.getZ() + 0.5);
            sightingLabels.add(sightingLabelPos, text, sightingColor.get(), sightingLayout, false);
        }
        sightingLabels.end(event.graphics);
    }

    @EventHandler
    private void onPacketLabels(Render2DEvent event) {
        if (!packetReportMarkers.get() || mc.level == null || mc.player == null) return;
        syncPacketLevel();
        packetReports.expire(reportTime(), packetReportSeconds.get() * 1000L);
        if (packetReports.reports().isEmpty()) return;
        packetLabelLayout.clear();
        var interactedBlocks = openedBlocks();
        boolean compact = compactPacketLabels.get();
        if (compact) {
            WorldMarkerHudSpace.reserve(packetLabelLayout, event.graphics);
            packetLabelBatch.begin(event.graphics);
        }

        var reports = compact ? packetReports.newestFirst() : packetReports.reports();
        for (StoragePacketReports.Report report : reports) {
            if (storageColor(report.type()) == null || (hideOpened.get() && interactedBlocks.contains(report.pos()))) continue;
            packetLabelPos.set(report.pos().getX() + 0.5, report.pos().getY() + 1.05, report.pos().getZ() + 0.5);
            if (compact) packetLabelBatch.add(packetLabelPos, report.label(), packetReportColor.get(), packetLabelLayout, false);
            else WorldMarkerLabel.draw(event.graphics, packetLabelPos, report.label(), packetReportColor.get(), packetLabelLayout);
        }

        if (compact) packetLabelBatch.end(event.graphics, true);
    }

    private void clearLiveLabels() {
        liveLabels.clear();
        liveLabelLevel = null;
    }

    private void considerLiveLabel(String name, Supplier<String> detail, double labelX, double labelY, double labelZ,
                                   double targetX, double targetY, double targetZ, Color color) {
        if (color.a == 0) return;
        liveLabelPos.set(labelX, labelY, labelZ);
        if (!NametagUtils.to2D(liveLabelPos, 1, false) || !Double.isFinite(liveLabelPos.x) || !Double.isFinite(liveLabelPos.y)
            || liveLabelPos.x < 0 || liveLabelPos.y < 0 || liveLabelPos.x > mc.getWindow().getWidth()
            || liveLabelPos.y > mc.getWindow().getHeight()) return;
        var camera = mc.gameRenderer.mainCamera().position();
        double dx = targetX - camera.x, dy = targetY - camera.y, dz = targetZ - camera.z;
        liveLabels.offer(name, detail, labelX, labelY, labelZ, dx * dx + dy * dy + dz * dz, color.getPacked(), liveLabelLimit.get());
    }

    @EventHandler
    private void onLiveLabels(Render2DEvent event) {
        if (!showLiveLabels.get() || liveLabelLevel == null || liveLabelLevel != mc.level || mc.player == null) {
            clearLiveLabels();
            return;
        }
        var labels = liveLabels.nearestFirst();
        clearLiveLabels();
        if (labels.isEmpty()) return;
        liveLabelLayout.clear();
        WorldMarkerHudSpace.reserve(liveLabelLayout, event.graphics);
        liveLabelBatch.begin(event.graphics);
        for (var label : labels) {
            liveLabelPos.set(label.x(), label.y(), label.z());
            liveLabelBatch.add(liveLabelPos, StorageLiveLabels.text(label), StorageLiveLabels.compactText(label),
                new Color(label.color()), liveLabelLayout, false);
        }
        liveLabelBatch.end(event.graphics, true);
    }

    @EventHandler
    private void onStorageGroupLabels(Render2DEvent event) {
        if (!storageGroups.get() || clusterLevel != mc.level || mc.level == null || mc.player == null || clusterGroups.isEmpty()) return;
        long age = Math.max(0, System.nanoTime() - clusterResultTime);
        if (age > CLUSTER_MAX_AGE_NANOS) return;
        clusterLayout.clear();
        WorldMarkerHudSpace.reserve(clusterLayout, event.graphics);
        clusterLabels.begin(event.graphics);
        int visible = 0;
        for (var group : clusterGroups) {
            clusterProjection.set(group.x(), group.y() + 0.75, group.z());
            if (!NametagUtils.to2D(clusterProjection, 1, false) || !Double.isFinite(clusterProjection.x) || !Double.isFinite(clusterProjection.y)
                || clusterProjection.x < 0 || clusterProjection.y < 0 || clusterProjection.x > mc.getWindow().getWidth()
                || clusterProjection.y > mc.getWindow().getHeight()) continue;
            String text = (clusterResultTruncated ? "Partial storage group: " : "Storage group: ")
                + group.blocks() + " blocks · seen " + age / 1_000_000_000L + "s ago";
            clusterLabelPos.set(group.x(), group.y() + 0.75, group.z());
            clusterLabels.add(clusterLabelPos, text, groupColor.get(), clusterLayout, false);
            if (++visible == 16) break;
        }
        clusterLabels.end(event.graphics, true);
    }

    private void drawStorageGroupBeams(Render3DEvent event) {
        if (!storageGroups.get() || !groupBeams.get() || groupColor.get().a == 0 || clusterLevel != mc.level || mc.level == null) return;
        long age = Math.max(0, System.nanoTime() - clusterResultTime);
        if (age > CLUSTER_MAX_AGE_NANOS) return;
        int count = 0;
        // Groups are ranked by size. A fixed cap keeps dense bases readable and bounds geometry.
        for (var group : clusterGroups) {
            if (drawBeam(event, group.x(), group.y() + 0.25, group.z(), groupBeamHeight.get(), groupColor.get()) && ++count == 16) break;
        }
    }

    private boolean drawBeam(Render3DEvent event, double x, double y, double z, int height, Color color) {
        double top = Math.min(y + height, mc.level.getMaxY() + 1.0);
        if (top <= y || color.a == 0) return false;
        groupBeamFade.set(color).a(0);
        groupBeamEdge.set(color).a(color.a * 2 / 5);
        event.renderer.line(x, y, z, x, top, z, color, groupBeamFade);
        for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) {
            double railX = x + dx * 0.18, railZ = z + dz * 0.18;
            event.renderer.line(railX, y, railZ, railX, top, railZ, groupBeamEdge, groupBeamFade);
        }
        event.renderer.line(x - 0.45, y, z, x + 0.45, y, z, color);
        event.renderer.line(x, y, z - 0.45, x, y, z + 0.45, color);
        return true;
    }


    private void renderStorageBlock(Render3DEvent event, BlockPos pos, BlockState state, BlockEntity blockEntity, Color color, Set<BlockPos> interactedBlocks) {
        if (color == null) return;
        if (blockEntity instanceof ShelfBlockEntity shelf && !shelf.isEmpty()) color = stockedShelfColor.get();
        if (interactedBlocks.contains(pos)) {
            if (hideOpened.get()) return;
            if (openedColor.get().a > 0) color = openedColor.get();
        }

        if (clusterCapturing && !clusterSnapshot.contains(pos)) {
            if (clusterSnapshot.size() < CLUSTER_LIMIT) clusterSnapshot.add(pos.immutable());
            else clusterTruncated = true;
        }

        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;
        if (!prepareColors(color, x, y, z)) return;
        if (individualBeams.get() && lineColor.a > 0) {
            Vec3 camera = mc.gameRenderer.mainCamera().position();
            double dx = x - camera.x, dy = y - camera.y, dz = z - camera.z;
            individualBeamCandidates.offer(pos, dx * dx + dy * dy + dz * dz, lineColor.getPacked());
        }
        if (showLiveLabels.get()) {
            Supplier<String> detail = receivedItemDetails.get() && blockEntity instanceof ShelfBlockEntity shelf
                ? () -> StorageItemSummary.shelf(shelf.getItems()) : null;
            if (receivedItemDetails.get() && blockEntity instanceof CampfireBlockEntity campfire) {
                boolean showState = receivedStateDetails.get();
                detail = () -> StorageBlockStateDetails.combine(showState ? StorageBlockStateDetails.describe(state) : null,
                    StorageItemSummary.items(campfire.getItems()));
            }
            if (detail == null && receivedStateDetails.get() && StorageBlockStateDetails.supports(state)) {
                detail = () -> StorageBlockStateDetails.describe(state);
            }
            considerLiveLabel(state.getBlock().getName().getString(), detail, x, pos.getY() + 1.15, z, x, y, z, lineColor);
        }
        drawTracer(event, x, y, z);
        if (receiptRayStart != null) considerReceipt(pos, new AABB(pos));

        if (mode.get() == Mode.Shader && blockEntity != null) {
            int indicesBefore = mesh.getIndicesCount();
            vertexConsumerProvider.setColor(lineColor);
            vertexConsumerProvider.discardIncompleteQuad();
            try {
                SimpleBlockRenderer.renderWithBlockEntity(blockEntity, event.tickDelta, vertexConsumerProvider);
            } finally {
                vertexConsumerProvider.discardIncompleteQuad();
            }
            if (mesh.getIndicesCount() == indicesBefore) {
                int excludeDir = isChest(state) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                    ? Dir.get(ChestBlock.getConnectedDirection(state)) : 0;
                renderShaderBox(storageBox(pos, state, excludeDir));
            }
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

    public float glowStrength() {
        return (float) (glowMultiplier.get() * (softGlow.get() && glowPulse.get() ? ESPPulse.factor(System.nanoTime(), glowPulseSpeed.get()) : 1));
    }

    public enum Mode {
        Box,
        Shader
    }
}
