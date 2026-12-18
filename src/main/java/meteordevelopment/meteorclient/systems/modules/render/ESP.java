/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.entity.EntityDestroyEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.KillAura;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.WireframeEntityRenderer;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabel;
import meteordevelopment.meteorclient.utils.render.WorldMarkerHudSpace;
import meteordevelopment.meteorclient.utils.render.WorldMarkerLabelLayout;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.Mth;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2d;
import org.joml.Vector3d;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;

import java.util.Set;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.UUID;

public class ESP extends Module {
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private final ESPMotionHistory motionHistory = new ESPMotionHistory();
    private final ESPMotionSelection<Entity> motionSelection = new ESPMotionSelection<>(ESPMotionHistory.MAX_ENTITIES);
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgColors = settings.createGroup("Colors");

    private final SettingGroup sgLive = settings.createGroup("Live Browser");
    private final SettingGroup sgFocus = settings.createGroup("Focus");
    private final SettingGroup sgRadar = settings.createGroup("Radar");
    private final SettingGroup sgLimits = settings.createGroup("Display Limits");

    private final SettingGroup sgWatch = settings.createGroup("Proximity Watch");

    private final SettingGroup sgRoster = settings.createGroup("Entity Roster");

    private final Setting<Boolean> rosterEnabled = sgRoster.add(new BoolSetting.Builder()
        .name("entity-roster")
        .description("Track a selected set of loaded entities and remember their last observed positions for this session.")
        .defaultValue(false)
        .build());

    private final Setting<Keybind> rosterAimedKey = sgRoster.add(new KeybindSetting.Builder()
        .name("roster-toggle-aimed")
        .description("Add or remove the entity under the crosshair from the roster.")
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Integer> rosterCapacity = sgRoster.add(new IntSetting.Builder()
        .name("roster-capacity")
        .description("Maximum number of entities in the roster.")
        .defaultValue(16)
        .range(1, 32)
        .sliderRange(1, 32)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Integer> rosterSampleTicks = sgRoster.add(new IntSetting.Builder()
        .name("roster-sample-interval")
        .description("Ticks between position and health samples.")
        .defaultValue(5)
        .range(1, 40)
        .sliderRange(1, 20)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Integer> rosterRememberSeconds = sgRoster.add(new IntSetting.Builder()
        .name("roster-remember-seconds")
        .description("Remove an unavailable entity after this many seconds. Zero keeps it until removed or the world changes.")
        .defaultValue(60)
        .range(0, 3600)
        .sliderRange(0, 300)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<RosterOrder> rosterOrder = sgRoster.add(new EnumSetting.Builder<RosterOrder>()
        .name("roster-order")
        .description("How roster rows and markers are prioritized.")
        .defaultValue(RosterOrder.Nearest)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Integer> rosterPageSize = sgRoster.add(new IntSetting.Builder()
        .name("roster-page-size")
        .description("Number of roster entries to show per page.")
        .defaultValue(5)
        .range(3, 10)
        .sliderRange(3, 10)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Boolean> rosterMarkers = sgRoster.add(new BoolSetting.Builder()
        .name("roster-markers")
        .description("Show named markers for entities in the roster.")
        .defaultValue(true)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Boolean> rosterEdges = sgRoster.add(new BoolSetting.Builder()
        .name("roster-edge-arrows")
        .description("Show a direction arrow for roster entries outside the screen.")
        .defaultValue(true)
        .visible(() -> rosterEnabled.get() && rosterMarkers.get())
        .build());

    private final Setting<Boolean> rosterHistorical = sgRoster.add(new BoolSetting.Builder()
        .name("roster-show-last-observed")
        .description("Show last observed positions for unavailable entities, marked as historical.")
        .defaultValue(false)
        .visible(() -> rosterEnabled.get() && rosterMarkers.get())
        .build());

    private final Setting<Integer> rosterMarkerLimit = sgRoster.add(new IntSetting.Builder()
        .name("roster-marker-limit")
        .description("Maximum number of roster markers in one frame.")
        .defaultValue(8)
        .range(1, 32)
        .sliderRange(1, 32)
        .visible(() -> rosterEnabled.get() && rosterMarkers.get())
        .build());

    private final Setting<Boolean> rosterSpeed = sgRoster.add(new BoolSetting.Builder()
        .name("roster-observed-speed")
        .description("Show approximate speed between valid consecutive position samples.")
        .defaultValue(true)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<Boolean> rosterHealth = sgRoster.add(new BoolSetting.Builder()
        .name("roster-observed-health")
        .description("Show health last observed by the client for living entities.")
        .defaultValue(true)
        .visible(rosterEnabled::get)
        .build());

    private final Setting<SettingColor> rosterLiveColor = sgRoster.add(new ColorSetting.Builder()
        .name("roster-live-color")
        .description("Color of roster markers for loaded entities.")
        .defaultValue(new SettingColor(116, 221, 255, 255))
        .visible(rosterEnabled::get)
        .build());

    private final Setting<SettingColor> rosterHistoricalColor = sgRoster.add(new ColorSetting.Builder()
        .name("roster-historical-color")
        .description("Color of historical roster markers.")
        .defaultValue(new SettingColor(237, 189, 100, 220))
        .visible(() -> rosterEnabled.get() && rosterHistorical.get())
        .build());

    private final SettingGroup sgEntityGroups = settings.createGroup("Entity Groups");

    private final Setting<Boolean> groupsEnabled = sgEntityGroups.add(new BoolSetting.Builder()
        .name("entity-groups")
        .description("Group nearby loaded entities using their observed positions.")
        .defaultValue(false)
        .build());

    private final Setting<WatchKind> groupsKind = sgEntityGroups.add(new EnumSetting.Builder<WatchKind>()
        .name("group-entity-kind")
        .description("Choose which entities participate in groups.")
        .defaultValue(WatchKind.Players)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Boolean> groupsSelectedTypes = sgEntityGroups.add(new BoolSetting.Builder()
        .name("group-selected-types")
        .description("Use only types selected in the main ESP list.")
        .defaultValue(false)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Boolean> groupsIgnoreFriends = sgEntityGroups.add(new BoolSetting.Builder()
        .name("group-ignore-friends")
        .description("Exclude players on your friends list.")
        .defaultValue(true)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Integer> groupsRange = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-search-range")
        .description("Search this many blocks around the player among entities already loaded.")
        .defaultValue(96)
        .range(8, 512)
        .sliderRange(8, 256)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Integer> groupsLink = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-link-distance")
        .description("Maximum three-dimensional distance between linked entities. Links can form chains.")
        .defaultValue(12)
        .range(2, 64)
        .sliderRange(2, 32)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Integer> groupsMinimum = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-minimum-size")
        .description("Smallest group shown in the menu and overlays.")
        .defaultValue(2)
        .range(2, 32)
        .sliderRange(2, 16)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Integer> groupsSampleLimit = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-sample-limit")
        .description("Maximum number of nearest eligible entities used for grouping.")
        .defaultValue(128)
        .range(16, 256)
        .sliderRange(16, 256)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Integer> groupsInterval = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-scan-interval")
        .description("Ticks between group observations.")
        .defaultValue(20)
        .range(5, 200)
        .sliderRange(5, 80)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<GroupOrder> groupsOrder = sgEntityGroups.add(new EnumSetting.Builder<GroupOrder>()
        .name("group-order")
        .description("Prioritize the nearest or largest observed groups.")
        .defaultValue(GroupOrder.Nearest)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Integer> groupsDisplayLimit = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-display-limit")
        .description("Maximum groups drawn at once.")
        .defaultValue(8)
        .range(1, 32)
        .sliderRange(1, 24)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Boolean> groupsBoxes = sgEntityGroups.add(new BoolSetting.Builder()
        .name("group-boxes")
        .description("Draw bounds around each observed group.")
        .defaultValue(true)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Boolean> groupsLabels = sgEntityGroups.add(new BoolSetting.Builder()
        .name("group-labels")
        .description("Show group counts, distance, and observation age.")
        .defaultValue(true)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<Boolean> groupsEdges = sgEntityGroups.add(new BoolSetting.Builder()
        .name("group-edge-arrows")
        .description("Show an arrow for observed group centers outside the screen.")
        .defaultValue(true)
        .visible(() -> groupsEnabled.get() && groupsLabels.get())
        .build());

    private final Setting<Integer> groupsPageSize = sgEntityGroups.add(new IntSetting.Builder()
        .name("group-page-size")
        .description("Number of groups per page in the ESP menu.")
        .defaultValue(5)
        .range(3, 10)
        .sliderRange(3, 10)
        .visible(groupsEnabled::get)
        .build());

    private final Setting<SettingColor> groupsColor = sgEntityGroups.add(new ColorSetting.Builder()
        .name("group-color")
        .description("Color used for group bounds and labels.")
        .defaultValue(new SettingColor(112, 219, 175, 220))
        .visible(groupsEnabled::get)
        .build());

    private final SettingGroup sgDrops = settings.createGroup("Dropped Items");

    private final Setting<Boolean> dropsEnabled = sgDrops.add(new BoolSetting.Builder()
        .name("dropped-item-finder")
        .description("Find dropped item entities the client currently knows about.")
        .defaultValue(false)
        .build());

    private final Setting<List<net.minecraft.world.item.Item>> dropsItems = sgDrops.add(new ItemListSetting.Builder()
        .name("drop-items")
        .description("Only include these items. An empty list includes every dropped item.")
        .visible(dropsEnabled::get)
        .build());

    private final Setting<String> dropsSearch = sgDrops.add(new StringSetting.Builder()
        .name("drop-search")
        .description("Require each search word to appear in the observed item name or item ID.")
        .defaultValue("")
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsRange = sgDrops.add(new IntSetting.Builder()
        .name("drop-range")
        .description("Maximum distance from the player in blocks. Zero includes all tracked items.")
        .defaultValue(96)
        .range(0, 512)
        .sliderRange(0, 256)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsHeight = sgDrops.add(new IntSetting.Builder()
        .name("drop-height")
        .description("Maximum vertical difference from the player. Zero includes all heights.")
        .defaultValue(0)
        .range(0, 384)
        .sliderRange(0, 96)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsMinimumCount = sgDrops.add(new IntSetting.Builder()
        .name("drop-minimum-stack")
        .description("Ignore observed dropped stacks with fewer items than this.")
        .defaultValue(1)
        .range(1, 99)
        .sliderRange(1, 64)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsSampleLimit = sgDrops.add(new IntSetting.Builder()
        .name("drop-sample-limit")
        .description("Maximum nearest matching dropped entities retained per scan.")
        .defaultValue(128)
        .range(16, 256)
        .sliderRange(16, 256)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsInterval = sgDrops.add(new IntSetting.Builder()
        .name("drop-scan-interval")
        .description("Ticks between scans of loaded dropped items.")
        .defaultValue(10)
        .range(1, 100)
        .sliderRange(1, 40)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<DropOrder> dropsOrder = sgDrops.add(new EnumSetting.Builder<DropOrder>()
        .name("drop-order")
        .description("Order stacks and item summaries by distance, item name, or count.")
        .defaultValue(DropOrder.Nearest)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<DropGroupMode> dropsGrouping = sgDrops.add(new EnumSetting.Builder<DropGroupMode>()
        .name("drop-grouping")
        .description("Group item summaries by item ID, or by both item ID and displayed name.")
        .defaultValue(DropGroupMode.Item)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsPageSize = sgDrops.add(new IntSetting.Builder()
        .name("drop-page-size")
        .description("Maximum item rows per page in the ESP menu.")
        .defaultValue(5)
        .range(3, 10)
        .sliderRange(3, 10)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Boolean> dropsBoxes = sgDrops.add(new BoolSetting.Builder()
        .name("drop-boxes")
        .description("Draw a box around matching dropped items that are still loaded.")
        .defaultValue(true)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Boolean> dropsLabels = sgDrops.add(new BoolSetting.Builder()
        .name("drop-labels")
        .description("Show the observed item name, stack count, and distance.")
        .defaultValue(true)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Boolean> dropsEdges = sgDrops.add(new BoolSetting.Builder()
        .name("drop-edge-arrows")
        .description("Show direction arrows for matching drops outside the view.")
        .defaultValue(true)
        .visible(() -> dropsEnabled.get() && dropsLabels.get())
        .build());

    private final Setting<Integer> dropsDisplayLimit = sgDrops.add(new IntSetting.Builder()
        .name("drop-display-limit")
        .description("Maximum sampled drops drawn in the world and on the HUD.")
        .defaultValue(16)
        .range(1, 64)
        .sliderRange(1, 48)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Boolean> dropsHistory = sgDrops.add(new BoolSetting.Builder()
        .name("drop-history")
        .description("Remember positions that leave the nearest sample. This does not prove pickup or despawn.")
        .defaultValue(false)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsHistorySeconds = sgDrops.add(new IntSetting.Builder()
        .name("drop-history-seconds")
        .description("Keep earlier positions for this many seconds after their last observation.")
        .defaultValue(30)
        .range(1, 600)
        .sliderRange(1, 120)
        .visible(() -> dropsEnabled.get() && dropsHistory.get())
        .build());

    private final Setting<Integer> dropsHistoryLimit = sgDrops.add(new IntSetting.Builder()
        .name("drop-history-limit")
        .description("Maximum earlier positions retained in this session.")
        .defaultValue(64)
        .range(1, 256)
        .sliderRange(1, 128)
        .visible(() -> dropsEnabled.get() && dropsHistory.get())
        .build());

    private final Setting<SettingColor> dropsColor = sgDrops.add(new ColorSetting.Builder()
        .name("drop-color")
        .description("Color of markers for sampled dropped items.")
        .defaultValue(new SettingColor(255, 209, 103, 230))
        .visible(dropsEnabled::get)
        .build());

    private final Setting<SettingColor> dropsOldColor = sgDrops.add(new ColorSetting.Builder()
        .name("drop-history-color")
        .description("Color for earlier positions no longer in the nearest sample.")
        .defaultValue(new SettingColor(176, 177, 187, 180))
        .visible(() -> dropsEnabled.get() && dropsHistory.get())
        .build());

    private final Setting<Boolean> dropsArrivalChat = sgDrops.add(new BoolSetting.Builder()
        .name("drop-sample-chat")
        .description("Report items newly entering the nearest sample in client chat.")
        .defaultValue(false)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Boolean> dropsArrivalSound = sgDrops.add(new BoolSetting.Builder()
        .name("drop-sample-sound")
        .description("Play a local chime when items newly enter the sample.")
        .defaultValue(false)
        .visible(dropsEnabled::get)
        .build());

    private final Setting<Integer> dropsArrivalCooldown = sgDrops.add(new IntSetting.Builder()
        .name("drop-sample-cooldown")
        .description("Minimum seconds between sample alerts. The first scan is quiet.")
        .defaultValue(5)
        .range(0, 120)
        .sliderRange(0, 30)
        .visible(() -> dropsEnabled.get() && (dropsArrivalChat.get() || dropsArrivalSound.get()))
        .build());

    private final SettingGroup sgActivity = settings.createGroup("Entity Activity");

    private final Setting<Boolean> activityEnabled = sgActivity.add(new BoolSetting.Builder()
        .name("entity-activity")
        .description("Record observed health and equipment changes for nearby loaded living entities.")
        .defaultValue(false).build());

    private final Setting<WatchKind> activityKind = sgActivity.add(new EnumSetting.Builder<WatchKind>()
        .name("activity-kind").description("Choose the living entities to observe.")
        .defaultValue(WatchKind.Players).visible(activityEnabled::get).build());

    private final Setting<Boolean> activitySelected = sgActivity.add(new BoolSetting.Builder()
        .name("activity-selected-types").description("Only include entity types selected in ESP.")
        .defaultValue(false).visible(activityEnabled::get).build());

    private final Setting<Boolean> activityIgnoreFriends = sgActivity.add(new BoolSetting.Builder()
        .name("activity-ignore-friends").description("Exclude players in your friends list.")
        .defaultValue(true).visible(activityEnabled::get).build());

    private final Setting<Integer> activityRange = sgActivity.add(new IntSetting.Builder()
        .name("activity-range").description("Maximum distance in blocks from the player. Zero means no extra limit.")
        .defaultValue(64).range(0, 512).sliderRange(0, 256).visible(activityEnabled::get).build());

    private final Setting<Integer> activityInterval = sgActivity.add(new IntSetting.Builder()
        .name("activity-sample-interval").description("Ticks between observations; shorter changes can be missed.")
        .defaultValue(5).range(1, 100).sliderRange(1, 40).visible(activityEnabled::get).build());

    private final Setting<Integer> activityLimit = sgActivity.add(new IntSetting.Builder()
        .name("activity-sample-limit").description("Maximum number of nearby entities observed per scan.")
        .defaultValue(64).range(8, 128).sliderRange(8, 128).visible(activityEnabled::get).build());

    private final Setting<Double> activityHealthThreshold = sgActivity.add(new DoubleSetting.Builder()
        .name("activity-health-threshold").description("Minimum health change between samples to record.")
        .defaultValue(1.0).range(0.1, 40).sliderRange(0.1, 20).visible(activityEnabled::get).build());

    private final Setting<Boolean> activityHealth = sgActivity.add(new BoolSetting.Builder()
        .name("activity-health").description("Record changes in health and absorption shown to the client.")
        .defaultValue(true).visible(activityEnabled::get).build());

    private final Setting<Boolean> activityHands = sgActivity.add(new BoolSetting.Builder()
        .name("activity-hands").description("Record changes to held item types.")
        .defaultValue(true).visible(activityEnabled::get).build());

    private final Setting<Boolean> activityArmor = sgActivity.add(new BoolSetting.Builder()
        .name("activity-armor").description("Record changes to equipped armor item types.")
        .defaultValue(true).visible(activityEnabled::get).build());

    private final Setting<Integer> activityHistoryLimit = sgActivity.add(new IntSetting.Builder()
        .name("activity-history-limit").description("Maximum number of observed changes kept in this session.")
        .defaultValue(64).range(8, 256).sliderRange(8, 128).visible(activityEnabled::get).build());

    private final Setting<Integer> activityHistorySeconds = sgActivity.add(new IntSetting.Builder()
        .name("activity-history-seconds").description("Keep observed changes for this many seconds.")
        .defaultValue(120).range(5, 1800).sliderRange(5, 300).visible(activityEnabled::get).build());

    private final Setting<Integer> activityPageSize = sgActivity.add(new IntSetting.Builder()
        .name("activity-page-size").description("Number of activity rows shown per page.")
        .defaultValue(5).range(3, 10).sliderRange(3, 10).visible(activityEnabled::get).build());

    private final Setting<String> activitySearch = sgActivity.add(new StringSetting.Builder()
        .name("activity-search").description("Search observed names, entity types, or event details.")
        .defaultValue("").visible(activityEnabled::get).build());

    private final Setting<Boolean> activityAlerts = sgActivity.add(new BoolSetting.Builder()
        .name("activity-chat").description("Report new observed changes in local chat.")
        .defaultValue(false).visible(activityEnabled::get).build());

    private final Setting<Integer> activityCooldown = sgActivity.add(new IntSetting.Builder()
        .name("activity-alert-cooldown").description("Minimum seconds between local activity messages.")
        .defaultValue(5).range(0, 120).sliderRange(0, 30)
        .visible(() -> activityEnabled.get() && (activityAlerts.get() || this.activitySound.get())).build());

    private final Setting<Boolean> activityMarkers = sgActivity.add(new BoolSetting.Builder()
        .name("activity-markers").description("Show earlier positions associated with recent observed changes.")
        .defaultValue(false).visible(activityEnabled::get).build());

    private final Setting<Integer> activityMarkerLimit = sgActivity.add(new IntSetting.Builder()
        .name("activity-marker-limit").description("Maximum activity markers drawn at once.")
        .defaultValue(6).range(1, 32).sliderRange(1, 24)
        .visible(() -> activityEnabled.get() && activityMarkers.get()).build());

    private final Setting<SettingColor> activityColor = sgActivity.add(new ColorSetting.Builder()
        .name("activity-marker-color").description("Color of observed activity markers.")
        .defaultValue(new SettingColor(255, 160, 115, 220))
        .visible(() -> activityEnabled.get() && activityMarkers.get()).build());

    private final SettingGroup sgFrames = settings.createGroup("Frame Catalog");

    private final Setting<Boolean> framesEnabled = sgFrames.add(new BoolSetting.Builder()
        .name("frame-catalog").description("Browse and mark loaded item frames and their displayed items.")
        .defaultValue(false).build());

    private final Setting<List<net.minecraft.world.item.Item>> framesItems = sgFrames.add(new ItemListSetting.Builder()
        .name("frame-items").description("Only show selected displayed items; an empty list shows all.")
        .visible(framesEnabled::get).build());

    private final Setting<String> framesSearch = sgFrames.add(new StringSetting.Builder()
        .name("frame-search").description("Search displayed item names and item IDs.")
        .defaultValue("").visible(framesEnabled::get).build());

    private final Setting<Boolean> framesEmpty = sgFrames.add(new BoolSetting.Builder()
        .name("frame-include-empty").description("Include empty frames when no item filter or search is active.")
        .defaultValue(false).visible(framesEnabled::get).build());

    private final Setting<Integer> framesRange = sgFrames.add(new IntSetting.Builder()
        .name("frame-range").description("Maximum distance from the player. Zero includes all loaded frames.")
        .defaultValue(96).range(0, 512).sliderRange(0, 256).visible(framesEnabled::get).build());

    private final Setting<Integer> framesHeight = sgFrames.add(new IntSetting.Builder()
        .name("frame-height").description("Maximum vertical difference. Zero includes all heights.")
        .defaultValue(0).range(0, 384).sliderRange(0, 96).visible(framesEnabled::get).build());

    private final Setting<Integer> framesInterval = sgFrames.add(new IntSetting.Builder()
        .name("frame-scan-interval").description("Ticks between scans of loaded frames.")
        .defaultValue(20).range(1, 200).sliderRange(1, 80).visible(framesEnabled::get).build());

    private final Setting<Integer> framesLimit = sgFrames.add(new IntSetting.Builder()
        .name("frame-sample-limit").description("Maximum nearest matching frames retained per scan.")
        .defaultValue(128).range(16, 256).sliderRange(16, 256).visible(framesEnabled::get).build());

    private final Setting<DropOrder> framesOrder = sgFrames.add(new EnumSetting.Builder<DropOrder>()
        .name("frame-order").description("Order frames and summaries by distance, name, or count.")
        .defaultValue(DropOrder.Nearest).visible(framesEnabled::get).build());

    private final Setting<Integer> framesPageSize = sgFrames.add(new IntSetting.Builder()
        .name("frame-page-size").description("Number of frame rows per page.")
        .defaultValue(5).range(3, 10).sliderRange(3, 10).visible(framesEnabled::get).build());

    private final Setting<Boolean> framesBoxes = sgFrames.add(new BoolSetting.Builder()
        .name("frame-boxes").description("Draw boxes around matching loaded frames.")
        .defaultValue(true).visible(framesEnabled::get).build());

    private final Setting<Boolean> framesLabels = sgFrames.add(new BoolSetting.Builder()
        .name("frame-labels").description("Label matching frames with their displayed item.")
        .defaultValue(true).visible(framesEnabled::get).build());

    private final Setting<Boolean> framesEdges = sgFrames.add(new BoolSetting.Builder()
        .name("frame-edge-arrows").description("Show direction arrows for offscreen frames.")
        .defaultValue(true).visible(() -> framesEnabled.get() && framesLabels.get()).build());

    private final Setting<Integer> framesDisplayLimit = sgFrames.add(new IntSetting.Builder()
        .name("frame-display-limit").description("Maximum matching frames drawn at once.")
        .defaultValue(16).range(1, 64).sliderRange(1, 48).visible(framesEnabled::get).build());

    private final Setting<SettingColor> framesColor = sgFrames.add(new ColorSetting.Builder()
        .name("frame-marker-color").description("Color for matching frame boxes and labels.")
        .defaultValue(new SettingColor(247, 195, 105, 230)).visible(framesEnabled::get).build());

    private final Setting<ActivityFilter> activityFilter = sgActivity.add(new EnumSetting.Builder<ActivityFilter>()
        .name("activity-event-filter").description("Filter the changes shown in the browser and markers.")
        .defaultValue(ActivityFilter.All).visible(activityEnabled::get).build());

    private final Setting<Boolean> activityPanel = sgActivity.add(new BoolSetting.Builder()
        .name("activity-panel").description("Show sample coverage and the latest observed change.")
        .defaultValue(false).visible(activityEnabled::get).build());

    private final Setting<Boolean> activitySound = sgActivity.add(new BoolSetting.Builder()
        .name("activity-sound").description("Play a local chime for observed changes.")
        .defaultValue(false).visible(activityEnabled::get).build());


    private final SettingGroup sgProjectiles = settings.createGroup("Projectile Monitor");

    private final Setting<Boolean> projectileMonitor = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-monitor").description("Observe nearby loaded projectiles and their recent movement.")
        .defaultValue(false).build());

    private final Setting<Integer> projectileRange = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-range").description("Maximum distance from the player; zero adds no range limit.")
        .defaultValue(96).range(0, 512).sliderRange(0, 256).visible(projectileMonitor::get).build());

    private final Setting<Integer> projectileHeight = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-height").description("Maximum vertical difference; zero includes all heights.")
        .defaultValue(0).range(0, 384).sliderRange(0, 96).visible(projectileMonitor::get).build());

    private final Setting<String> projectileSearch = sgProjectiles.add(new StringSetting.Builder()
        .name("projectile-search").description("Search observed projectile types or known owner names.")
        .defaultValue("").visible(projectileMonitor::get).build());

    private final Setting<ProjectileOwnerFilter> projectileOwnerFilter = sgProjectiles.add(new EnumSetting.Builder<ProjectileOwnerFilter>()
        .name("projectile-owner").description("Filter by the owner currently known to the client.")
        .defaultValue(ProjectileOwnerFilter.All).visible(projectileMonitor::get).build());

    private final Setting<Integer> projectileInterval = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-sample-interval").description("Ticks between samples; shorter intervals show smoother observed paths.")
        .defaultValue(2).range(1, 40).sliderRange(1, 20).visible(projectileMonitor::get).build());

    private final Setting<Integer> projectileLimit = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-sample-limit").description("Maximum nearest projectiles retained in a scan.")
        .defaultValue(64).range(8, 128).sliderRange(8, 128).visible(projectileMonitor::get).build());

    private final Setting<ProjectileOrder> projectileOrder = sgProjectiles.add(new EnumSetting.Builder<ProjectileOrder>()
        .name("projectile-order").description("Order the list and markers by distance or observed closing speed.")
        .defaultValue(ProjectileOrder.Nearest).visible(projectileMonitor::get).build());

    private final Setting<Boolean> projectileOnlyClosing = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-only-closing").description("Only include projectiles whose current velocity is directed closer to you.")
        .defaultValue(false).visible(projectileMonitor::get).build());

    private final Setting<Integer> projectilePageSize = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-page-size").description("Maximum projectile rows per menu page.")
        .defaultValue(5).range(3, 10).sliderRange(3, 10).visible(projectileMonitor::get).build());

    private final Setting<Boolean> projectileBoxes = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-boxes").description("Draw boxes around sampled projectiles that are still loaded.")
        .defaultValue(true).visible(projectileMonitor::get).build());

    private final Setting<Boolean> projectileLabels = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-labels").description("Show observed projectile type, owner, distance and closing speed.")
        .defaultValue(true).visible(projectileMonitor::get).build());

    private final Setting<Boolean> projectileEdges = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-edge-arrows").description("Show directional arrows for offscreen projectiles.")
        .defaultValue(true).visible(() -> projectileMonitor.get() && projectileLabels.get()).build());

    private final Setting<Integer> projectileDisplayLimit = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-display-limit").description("Maximum projectile markers drawn at once.")
        .defaultValue(12).range(1, 64).sliderRange(1, 48).visible(projectileMonitor::get).build());

    private final Setting<Boolean> projectileTrails = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-observed-trails").description("Draw recent sampled positions; large jumps break the trail.")
        .defaultValue(false).visible(projectileMonitor::get).build());

    private final Setting<Integer> projectileTrailSeconds = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-trail-seconds").description("How long observed trail points remain visible.")
        .defaultValue(3).range(1, 15).sliderRange(1, 10)
        .visible(() -> projectileMonitor.get() && projectileTrails.get()).build());

    private final Setting<Boolean> projectileChat = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-sample-chat").description("Report projectiles entering the nearest sample in local chat.")
        .defaultValue(false).visible(projectileMonitor::get).build());

    private final Setting<Boolean> projectileSound = sgProjectiles.add(new BoolSetting.Builder()
        .name("projectile-sample-sound").description("Play a local chime when projectiles enter the sample.")
        .defaultValue(false).visible(projectileMonitor::get).build());

    private final Setting<Integer> projectileCooldown = sgProjectiles.add(new IntSetting.Builder()
        .name("projectile-alert-cooldown").description("Minimum seconds between projectile sample alerts.")
        .defaultValue(5).range(0, 120).sliderRange(0, 30)
        .visible(() -> projectileMonitor.get() && (projectileChat.get() || projectileSound.get())).build());

    private final Setting<SettingColor> projectileColor = sgProjectiles.add(new ColorSetting.Builder()
        .name("projectile-marker-color").description("Color used for projectile labels, boxes, and observed paths.")
        .defaultValue(new SettingColor(255, 152, 107, 230)).visible(projectileMonitor::get).build());

    private final SettingGroup sgGear = settings.createGroup("Equipment Catalog");

    private final Setting<Boolean> gearEnabled = sgGear.add(new BoolSetting.Builder()
        .name("equipment-catalog").description("Search the equipment displayed by loaded living entities.")
        .defaultValue(false).build());

    private final Setting<WatchKind> gearKind = sgGear.add(new EnumSetting.Builder<WatchKind>()
        .name("equipment-kind").description("Choose which living entities are included.")
        .defaultValue(WatchKind.Players).visible(gearEnabled::get).build());

    private final Setting<Boolean> gearSelected = sgGear.add(new BoolSetting.Builder()
        .name("equipment-selected-types").description("Restrict observations to entity types selected in ESP.")
        .defaultValue(false).visible(gearEnabled::get).build());

    private final Setting<Boolean> gearIgnoreFriends = sgGear.add(new BoolSetting.Builder()
        .name("equipment-ignore-friends").description("Exclude players on your friends list.")
        .defaultValue(false).visible(gearEnabled::get).build());

    private final Setting<List<net.minecraft.world.item.Item>> gearItems = sgGear.add(new ItemListSetting.Builder()
        .name("equipment-items").description("Only match selected equipment items; an empty list matches all.")
        .visible(gearEnabled::get).build());

    private final Setting<GearSlotFilter> gearSlot = sgGear.add(new EnumSetting.Builder<GearSlotFilter>()
        .name("equipment-slot").description("Choose which equipment slots to search.")
        .defaultValue(GearSlotFilter.All).visible(gearEnabled::get).build());

    private final Setting<String> gearSearch = sgGear.add(new StringSetting.Builder()
        .name("equipment-search").description("Search entity names, displayed item names, item IDs, or slots.")
        .defaultValue("").visible(gearEnabled::get).build());

    private final Setting<Integer> gearRange = sgGear.add(new IntSetting.Builder()
        .name("equipment-range").description("Maximum distance from the player; zero adds no range limit.")
        .defaultValue(96).range(0, 512).sliderRange(0, 256).visible(gearEnabled::get).build());

    private final Setting<Integer> gearHeight = sgGear.add(new IntSetting.Builder()
        .name("equipment-height").description("Maximum vertical difference; zero includes all heights.")
        .defaultValue(0).range(0, 384).sliderRange(0, 96).visible(gearEnabled::get).build());

    private final Setting<Integer> gearInterval = sgGear.add(new IntSetting.Builder()
        .name("equipment-sample-interval").description("Ticks between scans of observed equipment.")
        .defaultValue(10).range(1, 100).sliderRange(1, 40).visible(gearEnabled::get).build());

    private final Setting<Integer> gearLimit = sgGear.add(new IntSetting.Builder()
        .name("equipment-entity-limit").description("Maximum nearest matching entities retained per scan.")
        .defaultValue(64).range(8, 128).sliderRange(8, 128).visible(gearEnabled::get).build());

    private final Setting<GearOrder> gearOrder = sgGear.add(new EnumSetting.Builder<GearOrder>()
        .name("equipment-order").description("Order observations by distance, entity name, or item name.")
        .defaultValue(GearOrder.Nearest).visible(gearEnabled::get).build());

    private final Setting<Integer> gearPageSize = sgGear.add(new IntSetting.Builder()
        .name("equipment-page-size").description("Maximum catalog rows per menu page.")
        .defaultValue(5).range(3, 10).sliderRange(3, 10).visible(gearEnabled::get).build());

    private final Setting<Boolean> gearLabels = sgGear.add(new BoolSetting.Builder()
        .name("equipment-labels").description("Show matching equipment for each sampled loaded entity.")
        .defaultValue(true).visible(gearEnabled::get).build());

    private final Setting<Boolean> gearEdges = sgGear.add(new BoolSetting.Builder()
        .name("equipment-edge-arrows").description("Show direction arrows for offscreen equipment observations.")
        .defaultValue(false).visible(() -> gearEnabled.get() && gearLabels.get()).build());

    private final Setting<Integer> gearDisplayLimit = sgGear.add(new IntSetting.Builder()
        .name("equipment-display-limit").description("Maximum equipment labels drawn at once.")
        .defaultValue(8).range(1, 32).sliderRange(1, 24).visible(gearEnabled::get).build());

    private final Setting<SettingColor> gearColor = sgGear.add(new ColorSetting.Builder()
        .name("equipment-label-color").description("Color for equipment catalog labels.")
        .defaultValue(new SettingColor(147, 207, 255, 230)).visible(gearEnabled::get).build());

    private final SettingGroup sgEffectsCatalog = settings.createGroup("Effect Catalog");

    private final Setting<Boolean> effectsCatalogEnabled = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-catalog").description("Browse status effects currently known to the client for loaded living entities.")
        .defaultValue(false).build());

    private final Setting<WatchKind> effectsCatalogKind = sgEffectsCatalog.add(new EnumSetting.Builder<WatchKind>()
        .name("effect-kind").description("Choose which living entities to inspect.")
        .defaultValue(WatchKind.Players).visible(effectsCatalogEnabled::get).build());

    private final Setting<Boolean> effectsCatalogSelected = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-selected-types").description("Only include entity types selected in ESP.")
        .defaultValue(false).visible(effectsCatalogEnabled::get).build());

    private final Setting<Boolean> effectsCatalogIgnoreFriends = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-ignore-friends").description("Exclude players on your friends list.")
        .defaultValue(false).visible(effectsCatalogEnabled::get).build());

    private final Setting<List<net.minecraft.world.effect.MobEffect>> effectsCatalogEffects = sgEffectsCatalog.add(new StatusEffectListSetting.Builder()
        .name("effect-list").description("Only show selected effects; an empty list includes all known effects.")
        .visible(effectsCatalogEnabled::get).build());

    private final Setting<String> effectsCatalogSearch = sgEffectsCatalog.add(new StringSetting.Builder()
        .name("effect-search").description("Search entity names, entity types, and effect IDs.")
        .defaultValue("").visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogRange = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-range").description("Maximum distance from the player; zero adds no range limit.")
        .defaultValue(96).range(0, 512).sliderRange(0, 256).visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogHeight = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-height").description("Maximum vertical difference; zero includes all heights.")
        .defaultValue(0).range(0, 384).sliderRange(0, 96).visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogInterval = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-sample-interval").description("Ticks between observations; short effects can be missed.")
        .defaultValue(10).range(1, 100).sliderRange(1, 40).visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogLimit = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-entity-limit").description("Maximum nearest matching entities retained per scan.")
        .defaultValue(64).range(8, 128).sliderRange(8, 128).visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogPage = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-page-size").description("Maximum catalog rows per menu page.")
        .defaultValue(5).range(3, 10).sliderRange(3, 10).visible(effectsCatalogEnabled::get).build());

    private final Setting<EffectOrder> effectsCatalogOrder = sgEffectsCatalog.add(new EnumSetting.Builder<EffectOrder>()
        .name("effect-order").description("Order by distance, entity name, or effect ID.")
        .defaultValue(EffectOrder.Nearest).visible(effectsCatalogEnabled::get).build());

    private final Setting<Boolean> effectsCatalogLabels = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-labels").description("Show matching observed effects beside their loaded entities.")
        .defaultValue(true).visible(effectsCatalogEnabled::get).build());

    private final Setting<Boolean> effectsCatalogEdges = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-edge-arrows").description("Show directions to offscreen matching entities.")
        .defaultValue(false).visible(() -> effectsCatalogEnabled.get() && effectsCatalogLabels.get()).build());

    private final Setting<Integer> effectsCatalogDisplay = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-display-limit").description("Maximum effect labels drawn at once.")
        .defaultValue(8).range(1, 32).sliderRange(1, 24).visible(effectsCatalogEnabled::get).build());

    private final Setting<Boolean> effectsCatalogChanges = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-change-journal").description("Record changes between consecutive samples.")
        .defaultValue(false).visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogHistory = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-history-limit").description("Maximum recorded effect changes.")
        .defaultValue(64).range(8, 256).sliderRange(8, 128)
        .visible(() -> effectsCatalogEnabled.get() && effectsCatalogChanges.get()).build());

    private final Setting<Integer> effectsCatalogHistoryAge = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-history-seconds").description("Keep effect-change observations for this many seconds.")
        .defaultValue(120).range(5, 1800).sliderRange(5, 300)
        .visible(() -> effectsCatalogEnabled.get() && effectsCatalogChanges.get()).build());

    private final Setting<SettingColor> effectsCatalogColor = sgEffectsCatalog.add(new ColorSetting.Builder()
        .name("effect-label-color").description("Color for effect catalog labels.")
        .defaultValue(new SettingColor(183, 164, 255, 230)).visible(effectsCatalogEnabled::get).build());

    private final SettingGroup sgLinks = settings.createGroup("Relationship Explorer");

    private final Setting<Boolean> linkExplorer = sgLinks.add(new BoolSetting.Builder()
        .name("relationship-explorer").description("Browse observed mount and leash relationships between loaded entities.")
        .defaultValue(false).build());

    private final Setting<LinkKindFilter> linkKind = sgLinks.add(new EnumSetting.Builder<LinkKindFilter>()
        .name("relationship-kind").description("Choose which relationship types to include.")
        .defaultValue(LinkKindFilter.All).visible(linkExplorer::get).build());

    private final Setting<Boolean> linkSelected = sgLinks.add(new BoolSetting.Builder()
        .name("relationship-selected-types").description("Include a link when either endpoint is a selected ESP type.")
        .defaultValue(false).visible(linkExplorer::get).build());

    private final Setting<Boolean> linkIgnoreSelf = sgLinks.add(new BoolSetting.Builder()
        .name("relationship-ignore-self").description("Exclude links involving your own player.")
        .defaultValue(true).visible(linkExplorer::get).build());

    private final Setting<String> linkSearch = sgLinks.add(new StringSetting.Builder()
        .name("relationship-search").description("Search endpoint names, types, and relationship types.")
        .defaultValue("").visible(linkExplorer::get).build());

    private final Setting<Integer> linkRange = sgLinks.add(new IntSetting.Builder()
        .name("relationship-range").description("Maximum distance to the nearer endpoint; zero adds no limit.")
        .defaultValue(96).range(0, 512).sliderRange(0, 256).visible(linkExplorer::get).build());

    private final Setting<Integer> linkInterval = sgLinks.add(new IntSetting.Builder()
        .name("relationship-sample-interval").description("Ticks between relationship observations.")
        .defaultValue(10).range(1, 100).sliderRange(1, 40).visible(linkExplorer::get).build());

    private final Setting<Integer> linkLimit = sgLinks.add(new IntSetting.Builder()
        .name("relationship-sample-limit").description("Maximum nearest matching links retained per scan.")
        .defaultValue(64).range(8, 128).sliderRange(8, 128).visible(linkExplorer::get).build());

    private final Setting<Integer> linkPage = sgLinks.add(new IntSetting.Builder()
        .name("relationship-page-size").description("Maximum relationship rows per menu page.")
        .defaultValue(5).range(3, 10).sliderRange(3, 10).visible(linkExplorer::get).build());

    private final Setting<LinkOrder> linkOrder = sgLinks.add(new EnumSetting.Builder<LinkOrder>()
        .name("relationship-order").description("Order relationships by distance or endpoint name.")
        .defaultValue(LinkOrder.Nearest).visible(linkExplorer::get).build());

    private final Setting<Boolean> linkLines = sgLinks.add(new BoolSetting.Builder()
        .name("relationship-observed-lines").description("Draw lines for observed links while their endpoints remain loaded.")
        .defaultValue(true).visible(linkExplorer::get).build());

    private final Setting<Boolean> linkLabels = sgLinks.add(new BoolSetting.Builder()
        .name("relationship-observed-labels").description("Label the midpoint of each observed link.")
        .defaultValue(true).visible(linkExplorer::get).build());

    private final Setting<Integer> linkDisplayLimit = sgLinks.add(new IntSetting.Builder()
        .name("relationship-display-limit").description("Maximum relationship lines and labels drawn at once.")
        .defaultValue(12).range(1, 64).sliderRange(1, 48).visible(linkExplorer::get).build());

    private final Setting<SettingColor> linkColor = sgLinks.add(new ColorSetting.Builder()
        .name("relationship-marker-color").description("Color for the relationship explorer.")
        .defaultValue(new SettingColor(113, 225, 190, 220)).visible(linkExplorer::get).build());

    private final Setting<EffectBenefitFilter> effectsCatalogBenefit = sgEffectsCatalog.add(new EnumSetting.Builder<EffectBenefitFilter>()
        .name("effect-benefit-filter").description("Filter effects by whether Minecraft marks them beneficial.")
        .defaultValue(EffectBenefitFilter.All).visible(effectsCatalogEnabled::get).build());

    private final Setting<Integer> effectsCatalogMinimumLevel = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-minimum-level").description("Only include effects at or above this observed level.")
        .defaultValue(1).range(1, 16).sliderRange(1, 8).visible(effectsCatalogEnabled::get).build());

    private final Setting<Boolean> effectsCatalogChat = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-change-chat").description("Report newly recorded effect changes in local chat.")
        .defaultValue(false).visible(() -> effectsCatalogEnabled.get() && effectsCatalogChanges.get()).build());

    private final Setting<Boolean> effectsCatalogSound = sgEffectsCatalog.add(new BoolSetting.Builder()
        .name("effect-change-sound").description("Play a local chime for newly recorded effect changes.")
        .defaultValue(false).visible(() -> effectsCatalogEnabled.get() && effectsCatalogChanges.get()).build());

    private final Setting<Integer> effectsCatalogCooldown = sgEffectsCatalog.add(new IntSetting.Builder()
        .name("effect-change-cooldown").description("Minimum seconds between effect-change alerts.")
        .defaultValue(5).range(0, 120).sliderRange(0, 30)
        .visible(() -> effectsCatalogEnabled.get() && effectsCatalogChanges.get()
            && (effectsCatalogChat.get() || effectsCatalogSound.get())).build());

    private final Setting<Boolean> watchEnabled = sgWatch.add(new BoolSetting.Builder()
        .name("proximity-watch")
        .description("Watch loaded entities near your player and keep a local event list.")
        .defaultValue(false)
        .build());

    private final Setting<WatchKind> watchKind = sgWatch.add(new EnumSetting.Builder<WatchKind>()
        .name("watch-kind")
        .description("Choose which loaded entities the watch considers.")
        .defaultValue(WatchKind.Players)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchSelected = sgWatch.add(new BoolSetting.Builder()
        .name("watch-selected-types")
        .description("Restrict watched entities to types selected in the main ESP list.")
        .defaultValue(false)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchIgnoreFriends = sgWatch.add(new BoolSetting.Builder()
        .name("watch-ignore-friends")
        .description("Exclude players on your friends list from proximity events.")
        .defaultValue(true)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchRadius = sgWatch.add(new IntSetting.Builder()
        .name("watch-radius")
        .description("Record an arrival when a loaded entity enters this radius from your player.")
        .defaultValue(48)
        .range(4, 256)
        .sliderRange(4, 128)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchBuffer = sgWatch.add(new IntSetting.Builder()
        .name("watch-exit-buffer")
        .description("Extra blocks before an observed entity is recorded as outside; prevents boundary flicker.")
        .defaultValue(8)
        .range(0, 64)
        .sliderRange(0, 32)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchVertical = sgWatch.add(new IntSetting.Builder()
        .name("watch-vertical-range")
        .description("Maximum height difference, with the exit buffer applied to departures. Zero includes all heights.")
        .defaultValue(0)
        .range(0, 384)
        .sliderRange(0, 96)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchInterval = sgWatch.add(new IntSetting.Builder()
        .name("watch-scan-interval")
        .description("Ticks between proximity samples. Short visits between samples can be missed.")
        .defaultValue(5)
        .range(1, 100)
        .sliderRange(1, 40)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchInitial = sgWatch.add(new BoolSetting.Builder()
        .name("watch-report-existing")
        .description("Record entities already nearby when the watch starts.")
        .defaultValue(false)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchDepartures = sgWatch.add(new BoolSetting.Builder()
        .name("watch-record-departures")
        .description("Record an observed entity crossing the outer boundary.")
        .defaultValue(true)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchChat = sgWatch.add(new BoolSetting.Builder()
        .name("watch-chat")
        .description("Send a short arrival summary in local client chat.")
        .defaultValue(false)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchSound = sgWatch.add(new BoolSetting.Builder()
        .name("watch-sound")
        .description("Play a local chime for new arrivals, subject to the alert cooldown.")
        .defaultValue(false)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchCooldown = sgWatch.add(new IntSetting.Builder()
        .name("watch-alert-cooldown")
        .description("Minimum seconds between arrival sounds and chat messages.")
        .defaultValue(5)
        .range(0, 120)
        .sliderRange(0, 30)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> watchPanel = sgWatch.add(new BoolSetting.Builder()
        .name("watch-panel")
        .description("Show the current count and newest proximity event on the HUD.")
        .defaultValue(true)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchHistorySize = sgWatch.add(new IntSetting.Builder()
        .name("watch-history-size")
        .description("Maximum proximity events retained for this session.")
        .defaultValue(40)
        .range(5, 128)
        .sliderRange(5, 100)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Integer> watchPageSize = sgWatch.add(new IntSetting.Builder()
        .name("watch-page-size")
        .description("Number of proximity events shown per page in the ESP menu.")
        .defaultValue(6)
        .range(3, 12)
        .sliderRange(3, 12)
        .visible(watchEnabled::get)
        .build());

    private final Setting<Boolean> liveBrowser = sgLive.add(new BoolSetting.Builder()
        .name("live-browser")
        .description("Show a searchable list of loaded entities in the ESP menu.")
        .defaultValue(false)
        .build());

    private final Setting<String> liveSearch = sgLive.add(new StringSetting.Builder()
        .name("live-search")
        .description("Search entity names, types, or equipment. Separate words to require every term.")
        .defaultValue("")
        .visible(liveBrowser::get)
        .build());

    private final Setting<LiveKind> liveKind = sgLive.add(new EnumSetting.Builder<LiveKind>()
        .name("live-entity-kind")
        .description("Filter the browser by broad entity category.")
        .defaultValue(LiveKind.All)
        .visible(liveBrowser::get)
        .build());

    private final Setting<LiveOrder> liveOrder = sgLive.add(new EnumSetting.Builder<LiveOrder>()
        .name("live-order")
        .description("Sort the live browser by distance, name, or observed health.")
        .defaultValue(LiveOrder.Nearest)
        .visible(liveBrowser::get)
        .build());

    private final Setting<Integer> livePageSize = sgLive.add(new IntSetting.Builder()
        .name("live-page-size")
        .description("Number of entries to show per page.")
        .defaultValue(5)
        .range(3, 12)
        .sliderRange(3, 12)
        .visible(liveBrowser::get)
        .build());

    private final Setting<Boolean> liveShowDetails = sgLive.add(new BoolSetting.Builder()
        .name("live-show-details")
        .description("Show a second line with observed health, equipment, and height difference.")
        .defaultValue(true)
        .visible(liveBrowser::get)
        .build());

    private final Setting<Boolean> liveSelectedTypes = sgLive.add(new BoolSetting.Builder()
        .name("live-selected-types")
        .description("List only types selected in ESP. Turning this off lists other loaded entities too.")
        .defaultValue(true)
        .visible(liveBrowser::get)
        .build());

    private final Setting<Keybind> pinAimed = sgFocus.add(new KeybindSetting.Builder()
        .name("pin-aimed-entity")
        .description("Pin the entity under the vanilla crosshair. Press again on the same entity to unpin.")
        .build());

    private final Setting<Boolean> focusMarker = sgFocus.add(new BoolSetting.Builder()
        .name("focus-marker")
        .description("Mark the pinned entity on screen in any ESP mode.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> focusEdge = sgFocus.add(new BoolSetting.Builder()
        .name("focus-edge-arrow")
        .description("Show a direction arrow when the pinned entity is outside the view.")
        .defaultValue(true)
        .visible(focusMarker::get)
        .build());

    private final Setting<Boolean> focusCard = sgFocus.add(new BoolSetting.Builder()
        .name("focus-card")
        .description("Show details about the pinned entity using data available to the client.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> focusCoordinates = sgFocus.add(new BoolSetting.Builder()
        .name("focus-coordinates")
        .description("Include current observed block coordinates in the focus card.")
        .defaultValue(false)
        .visible(focusCard::get)
        .build());

    private final Setting<Boolean> focusEquipment = sgFocus.add(new BoolSetting.Builder()
        .name("focus-equipment")
        .description("Include observed held items and number of occupied armor slots.")
        .defaultValue(true)
        .visible(focusCard::get)
        .build());

    private final Setting<SettingColor> focusColor = sgFocus.add(new ColorSetting.Builder()
        .name("focus-color")
        .description("Color of the pinned entity marker.")
        .defaultValue(new SettingColor(104, 238, 209, 255))
        .build());

    private final Setting<Boolean> radar = sgRadar.add(new BoolSetting.Builder()
        .name("entity-radar")
        .description("Show a compact top-down map of loaded entities selected in ESP.")
        .defaultValue(false)
        .build());

    private final Setting<Integer> radarRange = sgRadar.add(new IntSetting.Builder()
        .name("radar-range")
        .description("Radar range in horizontal blocks.")
        .defaultValue(48)
        .range(8, 256)
        .sliderRange(8, 128)
        .visible(radar::get)
        .build());

    private final Setting<Integer> radarHeight = sgRadar.add(new IntSetting.Builder()
        .name("radar-height")
        .description("Only show entities within this vertical distance. Zero includes every height.")
        .defaultValue(24)
        .range(0, 384)
        .sliderRange(0, 96)
        .visible(radar::get)
        .build());

    private final Setting<Integer> radarSize = sgRadar.add(new IntSetting.Builder()
        .name("radar-size")
        .description("Radar diameter in scaled screen pixels.")
        .defaultValue(112)
        .range(64, 220)
        .sliderRange(64, 180)
        .visible(radar::get)
        .build());

    private final Setting<Integer> radarLimit = sgRadar.add(new IntSetting.Builder()
        .name("radar-dot-limit")
        .description("Limit radar dots to the closest entities in crowded areas.")
        .defaultValue(64)
        .range(8, 256)
        .sliderRange(8, 128)
        .visible(radar::get)
        .build());

    private final Setting<RadarOrientation> radarOrientation = sgRadar.add(new EnumSetting.Builder<RadarOrientation>()
        .name("radar-orientation")
        .description("Keep north up or rotate the radar with your view.")
        .defaultValue(RadarOrientation.HeadingUp)
        .visible(radar::get)
        .build());

    private final Setting<PanelCorner> radarCorner = sgRadar.add(new EnumSetting.Builder<PanelCorner>()
        .name("radar-corner")
        .description("Choose a top corner of the screen.")
        .defaultValue(PanelCorner.Right)
        .visible(radar::get)
        .build());

    private final Setting<Boolean> radarHeightMarks = sgRadar.add(new BoolSetting.Builder()
        .name("radar-height-marks")
        .description("Mark dots with an up or down tick when the entity differs by at least four blocks in height.")
        .defaultValue(true)
        .visible(radar::get)
        .build());

    private final Setting<Boolean> radarShowCounts = sgRadar.add(new BoolSetting.Builder()
        .name("radar-counts")
        .description("Show how many entities fit the filters and how many dots are drawn.")
        .defaultValue(true)
        .visible(radar::get)
        .build());

    private final Setting<Integer> liveRenderRange = sgLimits.add(new IntSetting.Builder()
        .name("live-render-range")
        .description("Maximum distance from the camera for live ESP highlights. Zero keeps the normal Minecraft tracking range.")
        .defaultValue(0)
        .range(0, 1024)
        .sliderRange(0, 256)
        .build());

    private final Setting<Integer> labelRenderRange = sgLimits.add(new IntSetting.Builder()
        .name("label-range")
        .description("Hide live ESP labels beyond this distance while retaining highlights. Zero leaves the range unrestricted.")
        .defaultValue(0)
        .range(0, 1024)
        .sliderRange(0, 256)
        .build());

    private final Setting<Integer> labelRenderLimit = sgLimits.add(new IntSetting.Builder()
        .name("live-label-limit")
        .description("Maximum successfully placed live labels per frame. Zero keeps the existing layout limit.")
        .defaultValue(0)
        .range(0, 256)
        .sliderRange(0, 128)
        .build());

    private final Setting<Boolean> compactHealthLabels = sgLimits.add(new BoolSetting.Builder()
        .name("compact-health-labels")
        .description("Try a shorter name and distance label when a full 2D health label does not fit.")
        .defaultValue(true)
        .build());

    // General

    public final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Rendering mode.")
        .defaultValue(Mode.Shader)
        .build()
    );

    private final Setting<Boolean> offscreenIndicators = sgGeneral.add(new BoolSetting.Builder()
        .name("offscreen-indicators")
        .description("Draws arrows toward selected entities outside the view in 2D mode.")
        .visible(() -> mode.get() == Mode._2D)
        .defaultValue(false)
        .build()
    );

    private final Setting<OutlineStyle> outlineStyle = sgGeneral.add(new EnumSetting.Builder<OutlineStyle>()
        .name("2d-outline-style")
        .description("Choose full outlines or less obtrusive corners for 2D ESP.")
        .defaultValue(OutlineStyle.Full).visible(() -> mode.get() == Mode._2D).build());

    private final Setting<Boolean> outlineContrast = sgGeneral.add(new BoolSetting.Builder()
        .name("2d-outline-contrast")
        .description("Adds a subtle dark border to 2D outlines and offscreen arrows.")
        .defaultValue(true).visible(() -> mode.get() == Mode._2D).build());

    private final Setting<Boolean> pulse2d = sgGeneral.add(new BoolSetting.Builder()
        .name("2d-pulse")
        .description("Gently pulses the opacity of 2D highlights and arrows.")
        .defaultValue(false).visible(() -> mode.get() == Mode._2D).build());

    private final Setting<Double> pulseSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("2d-pulse-speed")
        .description("Pulse cycles per second.")
        .defaultValue(0.6).range(0.25, 3).sliderRange(0.25, 3)
        .visible(() -> mode.get() == Mode._2D && pulse2d.get()).build());

    private final Setting<Boolean> entityLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("2d-entity-labels")
        .description("Shows a compact name, distance, and observed health on 2D boxes and offscreen arrows. Crowded labels may be hidden.")
        .defaultValue(false).visible(() -> mode.get() == Mode._2D).build());

    private final Setting<Boolean> shaderEntityLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("shader-entity-labels")
        .description("Show tracked names, distance, and equipment in Shader and Glow modes.")
        .defaultValue(true).visible(() -> mode.get() == Mode.Shader || mode.get() == Mode.Glow).build());

    private final Setting<Boolean> shaderEquipmentDetails = sgGeneral.add(new BoolSetting.Builder()
        .name("shader-equipment-details")
        .description("Include tracked offhand items and equipped armor slots in entity labels.")
        .defaultValue(true).visible(() -> (mode.get() == Mode.Shader || mode.get() == Mode.Glow) && shaderEntityLabels.get()).build());

    private final Setting<Boolean> prioritizePlayerLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("prioritize-player-labels")
        .description("Give player labels first pick of screen space when entities crowd together.")
        .defaultValue(false).visible(() -> (mode.get() == Mode._2D && entityLabels.get())
            || ((mode.get() == Mode.Shader || mode.get() == Mode.Glow) && shaderEntityLabels.get())).build());

    private final Setting<Boolean> avoidHudLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("2d-labels-avoid-hud")
        .description("Keeps entity labels out of visible chat and game notifications.")
        .defaultValue(true).visible(() -> (mode.get() == Mode._2D && entityLabels.get())
            || ((mode.get() == Mode.Shader || mode.get() == Mode.Glow) && shaderEntityLabels.get())).build());

    private final Setting<Boolean> relationshipLines = sgGeneral.add(new BoolSetting.Builder()
        .name("relationship-lines")
        .description("Connects tracked riders to their vehicles and leashed entities to their holders when either endpoint matches ESP.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> motionTrails = sgGeneral.add(new BoolSetting.Builder()
        .name("motion-trails")
        .description("Draw fading trails for up to 128 nearby selected entities using client-observed positions.")
        .defaultValue(false).onChanged(enabled -> { if (!enabled) motionHistory.clear(); }).build());

    private final Setting<Integer> motionTrailSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("motion-trail-seconds")
        .description("How long observed movement remains visible.")
        .defaultValue(3).range(1, 6).sliderRange(1, 6).visible(motionTrails::get).build());

    private final Setting<Boolean> lastSeen = sgGeneral.add(new BoolSetting.Builder()
        .name("last-seen-markers")
        .description("Keeps a labeled box at the last position of selected entities removed by the server. Their current position is unknown.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> lastSeenSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("last-seen-seconds")
        .description("Remove last-seen markers after this many seconds; 0 keeps them until the world changes or ESP is disabled.")
        .defaultValue(0).range(0, 86400).sliderRange(0, 600).visible(lastSeen::get).build()
    );

    private final Setting<Integer> lastSeenRenderLimit = sgGeneral.add(new IntSetting.Builder()
        .name("last-seen-display-limit")
        .description("Draw only this many recent last-seen markers. Zero draws all. The sightings list still shows all observations.")
        .defaultValue(0).range(0, 2048).sliderRange(0, 256).visible(lastSeen::get).build());

    private final Setting<Boolean> lastSeenDistance = sgGeneral.add(new BoolSetting.Builder()
        .name("last-seen-distance")
        .description("Show distance from the camera to the last observed position.")
        .defaultValue(false).visible(lastSeen::get).build()
    );

    private final Setting<ESPLastSeenBrowser.Order> lastSeenBrowserOrder = sgGeneral.add(new EnumSetting.Builder<ESPLastSeenBrowser.Order>()
        .name("last-seen-browser-order").description("Sort historical entity positions in the module menu.")
        .defaultValue(ESPLastSeenBrowser.Order.Nearest).visible(lastSeen::get).build());

    private final Setting<String> lastSeenBrowserSearch = sgGeneral.add(new StringSetting.Builder()
        .name("last-seen-browser-search").description("Filter remembered entity names or types; refresh the list after editing.")
        .defaultValue("").visible(lastSeen::get).build());

    private final Setting<Integer> lastSeenBrowserRange = sgGeneral.add(new IntSetting.Builder()
        .name("last-seen-browser-range").description("Maximum 3D distance for historical entity positions; zero shows all.")
        .defaultValue(0).range(0, 30000).sliderRange(0, 2048).visible(lastSeen::get).build());

    private final Setting<Boolean> lastSeenEdges = sgGeneral.add(new BoolSetting.Builder()
        .name("last-seen-edge-indicators")
        .description("Shows hollow arrows and labels for remembered positions outside the view in every ESP mode.")
        .defaultValue(true).visible(lastSeen::get).build()
    );

    private final Setting<Boolean> avoidHotbar = sgGeneral.add(new BoolSetting.Builder()
        .name("avoid-hotbar")
        .description("Moves offscreen arrows above the hotbar while keeping their direction.")
        .defaultValue(true).visible(() -> offscreenIndicators.get() || lastSeenEdges.get()).build());

    private final Setting<SettingColor> lastSeenColor = sgColors.add(new ColorSetting.Builder()
        .name("last-seen-color").description("Color for last-known positions, which may be stale.")
        .defaultValue(new SettingColor(255, 200, 70, 200)).visible(lastSeen::get).build()
    );

    public final Setting<Boolean> highlightTarget = sgGeneral.add(new BoolSetting.Builder()
        .name("highlight-target")
        .description("highlights the currently targeted entity differently")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> highlightAuraTargets = sgGeneral.add(new BoolSetting.Builder()
        .name("highlight-aura-targets")
        .description("Highlights Kill Aura's selected targets even when their types are not selected in ESP.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> highlightInvisible = sgGeneral.add(new BoolSetting.Builder()
        .name("highlight-invisible")
        .description("Uses a separate color for selected tracked entities with the invisibility flag.")
        .defaultValue(false)
        .build()
    );

    public final Setting<Boolean> targetHitbox = sgGeneral.add(new BoolSetting.Builder()
        .name("target-hitbox")
        .description("draw the hitbox of the target entity")
        .defaultValue(true)
        .visible(highlightTarget::get)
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

    public final Setting<Boolean> distanceFieldOutline = sgGeneral.add(new BoolSetting.Builder()
        .name("distance-field-outline")
        .description("Use a smooth distance field around entity silhouettes in Shader mode.")
        .defaultValue(false).visible(() -> mode.get() == Mode.Shader && !softGlow.get()).build());

    public final Setting<Boolean> cacheWideOutlines = sgGeneral.add(new BoolSetting.Builder()
        .name("cache-wide-outlines")
        .description("Share a row cache across nearby pixels for distance field outlines five pixels or wider.")
        .defaultValue(true).visible(() -> mode.get() == Mode.Shader && !softGlow.get() && distanceFieldOutline.get()).build());

    public final Setting<Integer> outlineWidth = sgGeneral.add(new IntSetting.Builder()
        .name("outline-width")
        .description("The width of the shader outline.")
        .visible(() -> mode.get() == Mode.Shader)
        .defaultValue(2)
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

    public final Setting<Boolean> ignoreSelf = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-self")
        .description("Ignores yourself drawing the shader.")
        .defaultValue(true)
        .build()
    );

    public final Setting<ShapeMode> shapeMode = sgGeneral.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the shapes are rendered.")
        .visible(() -> mode.get() != Mode.Glow)
        .defaultValue(ShapeMode.Both)
        .build()
    );

    public final Setting<Double> fillOpacity = sgGeneral.add(new DoubleSetting.Builder()
        .name("fill-opacity")
        .description("The opacity of the shape fill.")
        .visible(() -> shapeMode.get() != ShapeMode.Lines && mode.get() != Mode.Glow)
        .defaultValue(0.3)
        .range(0, 1)
        .sliderMax(1)
        .build()
    );

    private final Setting<Double> fadeDistance = sgGeneral.add(new DoubleSetting.Builder()
        .name("fade-distance")
        .description("The distance from an entity where the color begins to fade.")
        .defaultValue(3)
        .min(0)
        .sliderMax(12)
        .build()
    );

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Select specific entities.")
        .defaultValue(EntityTypes.PLAYER)
        .build()
    );

    // Colors

    public final Setting<ESPColorMode> colorMode = sgColors.add(new EnumSetting.Builder<ESPColorMode>()
        .name("color-mode")
        .description("Determines the colors used for entities.")
        .defaultValue(ESPColorMode.EntityType)
        .build()
    );

    public final Setting<Boolean> friendOverride = sgColors.add(new BoolSetting.Builder()
        .name("show-friend-colors")
        .description("Whether or not to override the distance/health color of friends with the friend color.")
        .defaultValue(true)
        .visible(() -> colorMode.get() == ESPColorMode.Distance || colorMode.get() == ESPColorMode.Health)
        .build()
    );

    private final Setting<SettingColor> nonLivingEntityColor = sgColors.add(new ColorSetting.Builder()
        .name("non-living-entity-color")
        .description("The color used for non living entities such as dropped items.")
        .defaultValue(new SettingColor(25, 25, 25))
        .visible(() -> colorMode.get() == ESPColorMode.Health)
        .build()
    );

    private final Setting<SettingColor> playersColor = sgColors.add(new ColorSetting.Builder()
        .name("players-color")
        .description("The other player's color.")
        .defaultValue(new SettingColor(255, 255, 255))
        .visible(() -> colorMode.get() == ESPColorMode.EntityType)
        .build()
    );

    private final Setting<SettingColor> invisibleColor = sgColors.add(new ColorSetting.Builder()
        .name("invisible-color")
        .description("The color of tracked invisible entities.")
        .defaultValue(new SettingColor(170, 125, 255, 255))
        .visible(highlightInvisible::get)
        .build()
    );

    private final Setting<SettingColor> animalsColor = sgColors.add(new ColorSetting.Builder()
        .name("animals-color")
        .description("The animal's color.")
        .defaultValue(new SettingColor(25, 255, 25, 255))
        .visible(() -> colorMode.get() == ESPColorMode.EntityType)
        .build()
    );

    private final Setting<SettingColor> waterAnimalsColor = sgColors.add(new ColorSetting.Builder()
        .name("water-animals-color")
        .description("The water animal's color.")
        .defaultValue(new SettingColor(25, 25, 255, 255))
        .visible(() -> colorMode.get() == ESPColorMode.EntityType)
        .build()
    );

    private final Setting<SettingColor> monstersColor = sgColors.add(new ColorSetting.Builder()
        .name("monsters-color")
        .description("The monster's color.")
        .defaultValue(new SettingColor(255, 25, 25, 255))
        .visible(() -> colorMode.get() == ESPColorMode.EntityType)
        .build()
    );

    private final Setting<SettingColor> ambientColor = sgColors.add(new ColorSetting.Builder()
        .name("ambient-color")
        .description("The ambient's color.")
        .defaultValue(new SettingColor(25, 25, 25, 255))
        .visible(() -> colorMode.get() == ESPColorMode.EntityType)
        .build()
    );

    private final Setting<SettingColor> miscColor = sgColors.add(new ColorSetting.Builder()
        .name("misc-color")
        .description("The misc color.")
        .defaultValue(new SettingColor(175, 175, 175, 255))
        .visible(() -> colorMode.get() == ESPColorMode.EntityType)
        .build()
    );

    private final Setting<SettingColor> targetColor = sgColors.add(new ColorSetting.Builder()
        .name("target-color")
        .description("The target color.")
        .defaultValue(new SettingColor(200, 200, 200, 255))
        .visible(highlightTarget::get)
        .build()
    );

    private final Setting<SettingColor> auraPrimaryColor = sgColors.add(new ColorSetting.Builder()
        .name("aura-primary-color")
        .description("Color of Kill Aura's first selected target.")
        .defaultValue(new SettingColor(255, 75, 90, 255))
        .visible(highlightAuraTargets::get)
        .build()
    );

    private final Setting<SettingColor> auraSecondaryColor = sgColors.add(new ColorSetting.Builder()
        .name("aura-secondary-color")
        .description("Color of the remaining Kill Aura targets.")
        .defaultValue(new SettingColor(255, 185, 70, 255))
        .visible(highlightAuraTargets::get)
        .build()
    );

    private final Setting<SettingColor> targetHitboxColor = sgColors.add(new ColorSetting.Builder()
        .name("target-hitbox-color")
        .description("The target hitbox color.")
        .defaultValue(new SettingColor(100, 200, 200, 255))
        .visible(() -> highlightTarget.get() && targetHitbox.get())
        .build()
    );

    private final Setting<SettingColor> rideLinkColor = sgColors.add(new ColorSetting.Builder()
        .name("ride-link-color")
        .description("Color of rider-to-vehicle lines.")
        .defaultValue(new SettingColor(80, 210, 255, 255))
        .visible(relationshipLines::get)
        .build()
    );

    private final Setting<SettingColor> leashLinkColor = sgColors.add(new ColorSetting.Builder()
        .name("leash-link-color")
        .description("Color of leash-to-holder lines.")
        .defaultValue(new SettingColor(255, 185, 65, 255))
        .visible(relationshipLines::get)
        .build()
    );

    private final Color relationshipColor = new Color();
    private final Color trailStartColor = new Color();
    private final Color trailEndColor = new Color();
    private final Color pulseColor = new Color();
    private final Color lineColor = new Color();
    private final Color sideColor = new Color();
    private final ESPOverlay overlay = new ESPOverlay();
    private final List<EntityLabel> entityLabelCandidates = new ArrayList<>();
    private final WorldMarkerLabelLayout entityLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch entityLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d entityLabelPos = new Vector3d();
    private final Color baseColor = new Color();

    private final Vector3d pos1 = new Vector3d();
    private final Vector3d pos2 = new Vector3d();
    private final Vector2d edgeAnchor = new Vector2d();
    private final Vector2d edgeDirection = new Vector2d();

    private int count;
    private final LinkedHashMap<UUID, LastSeen> lastSeenEntities = new LinkedHashMap<>();
    private final Vector3d lastSeenLabelPos = new Vector3d();
    private final WorldMarkerLabelLayout lastSeenLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch lastSeenLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final List<LastSeenEdge> lastSeenEdgeHints = new ArrayList<>();
    private ClientLevel lastSeenLevel;
    private Focus focus;

    private record EntityLabel(Entity entity, double distanceSquared, double x, double y, double z, Color color, boolean screenSpace) {}
    private static final Comparator<EntityLabel> CLOSEST_LABEL_FIRST = Comparator.comparingDouble(EntityLabel::distanceSquared)
        .thenComparingInt(label -> label.entity().getId());
    private static final Comparator<EntityLabel> PLAYER_LABEL_FIRST = Comparator
        .comparing((EntityLabel label) -> !(label.entity() instanceof Player)).thenComparing(CLOSEST_LABEL_FIRST);
    private record LastSeen(EntityType<?> type, String name, AABB box, long seenAt) {}
    private record LastSeenEdge(double x, double y, double dx, double dy) {}

    // Motion review

    private static final int REVIEW_MAX_CLIPS = 8;
    private static final int REVIEW_MAX_SECONDS = 90;
    private static final int REVIEW_MAX_BOOKMARKS = 24;
    private static final int REVIEW_PATH_LINES = 192;
    private static final int REVIEW_TICKS_PER_SECOND = 20;

    private final SettingGroup sgReview = settings.createGroup("Motion Review");

    private final Setting<Boolean> reviewEnabled = sgReview.add(new BoolSetting.Builder()
        .name("motion-review")
        .description("Record and replay an aimed entity's observed movement in the current world.")
        .defaultValue(false)
        .onChanged(enabled -> { if (!enabled) clearMotionReview(); })
        .build());

    private final Setting<Keybind> reviewRecordKey = sgReview.add(new KeybindSetting.Builder()
        .name("record-aimed-entity")
        .description("Start recording the aimed entity, or finish the current recording.")
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Keybind> reviewBookmarkKey = sgReview.add(new KeybindSetting.Builder()
        .name("bookmark-review-frame")
        .description("Mark a moment in the recording or active replay.")
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Keybind> reviewPlayKey = sgReview.add(new KeybindSetting.Builder()
        .name("toggle-review-playback")
        .description("Play or pause the active replay; opens the newest clip if none is selected.")
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Integer> reviewDuration = sgReview.add(new IntSetting.Builder()
        .name("recording-seconds")
        .description("Maximum length of the next recording, measured in client ticks.")
        .defaultValue(30)
        .range(5, REVIEW_MAX_SECONDS)
        .sliderRange(5, REVIEW_MAX_SECONDS)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Integer> reviewInterval = sgReview.add(new IntSetting.Builder()
        .name("sample-every-ticks")
        .description("Ticks between samples in the next recording. Smaller values capture finer motion.")
        .defaultValue(4)
        .range(1, 20)
        .sliderRange(1, 20)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Integer> reviewRange = sgReview.add(new IntSetting.Builder()
        .name("recording-range")
        .description("Finish a recording if the observed entity moves farther than this distance from you.")
        .defaultValue(96)
        .range(8, 256)
        .sliderRange(8, 160)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Double> reviewSpeed = sgReview.add(new DoubleSetting.Builder()
        .name("playback-speed")
        .description("Playback speed relative to the original client ticks.")
        .defaultValue(1)
        .range(0.25, 4)
        .sliderRange(0.25, 4)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Boolean> reviewLoop = sgReview.add(new BoolSetting.Builder()
        .name("loop-selection")
        .description("Replay the selected interval repeatedly.")
        .defaultValue(false)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Boolean> reviewPath = sgReview.add(new BoolSetting.Builder()
        .name("show-recorded-path")
        .description("Draw the selected historical interval in the world during replay.")
        .defaultValue(true)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<Boolean> reviewGroundColors = sgReview.add(new BoolSetting.Builder()
        .name("color-airborne-motion")
        .description("Use a separate color for observed airborne samples.")
        .defaultValue(true)
        .visible(() -> reviewEnabled.get() && reviewPath.get())
        .build());

    private final Setting<Boolean> reviewOcclusion = sgReview.add(new BoolSetting.Builder()
        .name("occlude-replay")
        .description("Hide the historical path and marker behind terrain.")
        .defaultValue(true)
        .visible(reviewEnabled::get)
        .build());

    private final Setting<SettingColor> reviewPathColor = sgReview.add(new ColorSetting.Builder()
        .name("review-path-color")
        .description("Color of the historical motion path.")
        .defaultValue(new SettingColor(68, 192, 235, 170))
        .visible(() -> reviewEnabled.get() && reviewPath.get())
        .build());

    private final Setting<SettingColor> reviewAirColor = sgReview.add(new ColorSetting.Builder()
        .name("review-air-color")
        .description("Color of historical airborne motion.")
        .defaultValue(new SettingColor(235, 173, 83, 180))
        .visible(() -> reviewEnabled.get() && reviewPath.get() && reviewGroundColors.get())
        .build());

    private final Setting<SettingColor> reviewCursorColor = sgReview.add(new ColorSetting.Builder()
        .name("review-cursor-color")
        .description("Color of the historical position at the replay cursor.")
        .defaultValue(new SettingColor(245, 231, 155, 240))
        .visible(reviewEnabled::get)
        .build());

    private ClientLevel reviewLevel;
    private long reviewTick;
    private long reviewSequence;
    private ReviewRecording reviewRecording;
    private final List<ReviewClip> reviewClips = new ArrayList<>(REVIEW_MAX_CLIPS);
    private ReviewPlayback reviewPlayback;
    private final Color reviewLineColor = new Color();

    enum ReviewEnd {
        Manual("stopped"),
        Limit("time limit"),
        Lost("entity no longer loaded"),
        Range("out of recording range"),
        Invalid("invalid position");

        private final String title;

        ReviewEnd(String title) {
            this.title = title;
        }
    }

    record ReviewSample(int tick, double x, double y, double z, float width, float height,
                        boolean grounded, float health, boolean beginsSegment) {
        boolean valid() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Float.isFinite(width) && width > 0 && Float.isFinite(height) && height > 0;
        }

        ReviewSample withBreak(boolean separated) {
            return new ReviewSample(tick, x, y, z, width, height, grounded, health, separated);
        }

        double distanceSquared(ReviewSample previous) {
            double dx = x - previous.x;
            double dy = y - previous.y;
            double dz = z - previous.z;
            return dx * dx + dy * dy + dz * dz;
        }

        BlockPos block() {
            return BlockPos.containing(x, y, z);
        }
    }

    private record ReviewSubject(int id, UUID uuid, String name, String type) {}

    record ReviewPathLine(int start, int end, boolean airborne) {}

    record ReviewStats(int duration, int coveredTicks, int gaps, double horizontal,
                               double distance, double ascent, double descent, double peakSpeed,
                               int airborneTicks, int takeoffs, int landings, float healthStart,
                               float healthEnd, float healthMin, float healthMax) {
        double meanSpeed() {
            return coveredTicks == 0 ? 0 : distance * REVIEW_TICKS_PER_SECOND / coveredTicks;
        }

        double airbornePercent() {
            return coveredTicks == 0 ? 0 : airborneTicks * 100.0 / coveredTicks;
        }
    }

    static final class ReviewAnalyzer {
        private ReviewAnalyzer() {}

        static boolean discontinuity(ReviewSample previous, ReviewSample current, int interval) {
            int elapsed = current.tick() - previous.tick();
            // Give fast legitimate movement room, but never bridge a missed sample or a large correction.
            double limit = Math.max(8, elapsed * 3.0);
            return elapsed <= 0 || elapsed > interval || current.distanceSquared(previous) > limit * limit;
        }

        static ReviewStats summarize(List<ReviewSample> samples, int first, int last) {
            int gaps = 0;
            int coveredTicks = 0;
            int airborneTicks = 0;
            int takeoffs = 0;
            int landings = 0;
            double horizontal = 0;
            double distance = 0;
            double ascent = 0;
            double descent = 0;
            double peak = 0;
            float min = Float.NaN;
            float max = Float.NaN;
            for (int i = first; i <= last; i++) {
                var current = samples.get(i);
                if (Float.isFinite(current.health())) {
                    min = Float.isNaN(min) ? current.health() : Math.min(min, current.health());
                    max = Float.isNaN(max) ? current.health() : Math.max(max, current.health());
                }
                if (i == first) continue;
                if (current.beginsSegment()) {
                    gaps++;
                    continue;
                }
                var previous = samples.get(i - 1);
                int elapsed = current.tick() - previous.tick();
                if (elapsed <= 0) continue;
                coveredTicks += elapsed;
                double dy = current.y() - previous.y();
                double span = Math.sqrt(current.distanceSquared(previous));
                distance += span;
                horizontal += Math.hypot(current.x() - previous.x(), current.z() - previous.z());
                ascent += Math.max(0, dy);
                descent += Math.max(0, -dy);
                peak = Math.max(peak, span * REVIEW_TICKS_PER_SECOND / elapsed);
                if (!previous.grounded()) airborneTicks += elapsed;
                if (previous.grounded() && !current.grounded()) takeoffs++;
                if (!previous.grounded() && current.grounded()) landings++;
            }
            var start = samples.get(first);
            var end = samples.get(last);
            return new ReviewStats(end.tick() - start.tick(), coveredTicks, gaps, horizontal, distance,
                ascent, descent, peak, airborneTicks, takeoffs, landings, start.health(), end.health(), min, max);
        }

        static int floorIndex(List<ReviewSample> samples, double tick, int low, int high) {
            while (low < high) {
                int middle = (low + high + 1) >>> 1;
                if (samples.get(middle).tick() <= tick) low = middle;
                else high = middle - 1;
            }
            return low;
        }

        static ReviewSample interpolated(List<ReviewSample> samples, double tick, int first, int last) {
            int index = floorIndex(samples, tick, first, last);
            var start = samples.get(index);
            if (index == last || tick <= start.tick()) return start;
            var end = samples.get(index + 1);
            if (end.beginsSegment()) return null;
            double delta = (tick - start.tick()) / (end.tick() - start.tick());
            return new ReviewSample(start.tick(), Mth.lerp(delta, start.x(), end.x()),
                Mth.lerp(delta, start.y(), end.y()), Mth.lerp(delta, start.z(), end.z()),
                start.width(), start.height(), start.grounded(), start.health(), false);
        }

        static List<ReviewPathLine> path(List<ReviewSample> samples, int first, int last, int lineBudget) {
            if (first >= last || lineBudget <= 0) return List.of();
            // Split by continuity and ground state before applying the shared rendering budget.
            List<ReviewPathLine> runs = new ArrayList<>();
            int start = first;
            int end = first;
            boolean airborne = !samples.get(first).grounded();
            for (int i = first + 1; i <= last; i++) {
                if (samples.get(i).beginsSegment()) {
                    if (start < end) runs.add(new ReviewPathLine(start, end, airborne));
                    start = end = i;
                    airborne = !samples.get(i).grounded();
                    continue;
                }
                boolean nextAirborne = !samples.get(i - 1).grounded();
                if (nextAirborne != airborne) {
                    if (start < end) runs.add(new ReviewPathLine(start, end, airborne));
                    start = end;
                    airborne = nextAirborne;
                }
                end = i;
            }
            if (start < end) runs.add(new ReviewPathLine(start, end, airborne));
            return simplifyPath(samples, runs, lineBudget);
        }

        private record ReviewPathSplit(ReviewPathLine line, int pivot, double error) {}

        private static List<ReviewPathLine> simplifyPath(List<ReviewSample> samples, List<ReviewPathLine> runs, int budget) {
            if (runs.size() > budget) {
                // When even one line per run exceeds the budget, prefer longer observed runs.
                runs.sort(Comparator.comparingInt((ReviewPathLine line) -> line.end() - line.start())
                    .reversed().thenComparingInt(ReviewPathLine::start));
                runs.subList(budget, runs.size()).clear();
            }
            PriorityQueue<ReviewPathSplit> candidates = new PriorityQueue<>(
                Comparator.comparingDouble(ReviewPathSplit::error).reversed()
                    .thenComparingInt(split -> split.line().start()));
            for (var run : runs) candidates.add(split(samples, run));
            while (candidates.size() < budget && !candidates.isEmpty() && candidates.peek().error() > 0.04) {
                var candidate = candidates.remove();
                var line = candidate.line();
                candidates.add(split(samples, new ReviewPathLine(line.start(), candidate.pivot(), line.airborne())));
                candidates.add(split(samples, new ReviewPathLine(candidate.pivot(), line.end(), line.airborne())));
            }
            return candidates.stream().map(ReviewPathSplit::line)
                .sorted(Comparator.comparingInt(ReviewPathLine::start)).toList();
        }

        private static ReviewPathSplit split(List<ReviewSample> samples, ReviewPathLine line) {
            var start = samples.get(line.start());
            var end = samples.get(line.end());
            double dx = end.x() - start.x();
            double dy = end.y() - start.y();
            double dz = end.z() - start.z();
            double length = dx * dx + dy * dy + dz * dz;
            int pivot = -1;
            double error = 0;
            for (int i = line.start() + 1; i < line.end(); i++) {
                var point = samples.get(i);
                double x = point.x() - start.x();
                double y = point.y() - start.y();
                double z = point.z() - start.z();
                double along = length == 0 ? 0 : Math.clamp((x * dx + y * dy + z * dz) / length, 0, 1);
                x -= dx * along;
                y -= dy * along;
                z -= dz * along;
                double deviation = x * x + y * y + z * z;
                if (deviation > error) {
                    pivot = i;
                    error = deviation;
                }
            }
            return new ReviewPathSplit(line, pivot, error);
        }
    }

    private static final class ReviewRecording {
        private final ReviewSubject subject;
        private final long started;
        private final int duration;
        private final int interval;
        private final double rangeSquared;
        private final List<ReviewSample> samples = new ArrayList<>();
        private final List<Integer> bookmarks = new ArrayList<>();

        ReviewRecording(ReviewSubject subject, long started, int duration, int interval, double rangeSquared) {
            this.subject = subject;
            this.started = started;
            this.duration = duration;
            this.interval = interval;
            this.rangeSquared = rangeSquared;
        }

        void append(ReviewSample sample) {
            var previous = samples.isEmpty() ? null : samples.getLast();
            if (previous != null && sample.tick() <= previous.tick()) return;
            samples.add(sample.withBreak(previous == null || ReviewAnalyzer.discontinuity(previous, sample, interval)));
        }

        boolean due(int elapsed) {
            return elapsed >= duration || elapsed - samples.getLast().tick() >= interval;
        }

        boolean bookmark() {
            int index = samples.size() - 1;
            if (bookmarks.size() >= REVIEW_MAX_BOOKMARKS || bookmarks.contains(index)) return false;
            bookmarks.add(index);
            return true;
        }
    }

    private record ReviewClip(long number, ReviewSubject subject, ReviewEnd end, List<ReviewSample> samples,
                              List<Integer> bookmarks) {}

    private static final class ReviewPlayback {
        private final ReviewClip clip;
        private final List<Integer> bookmarks;
        private int first;
        private int last;
        private double cursor;
        private boolean playing;
        private List<ReviewPathLine> path;
        private ReviewStats stats;

        ReviewPlayback(ReviewClip clip) {
            this.clip = clip;
            this.bookmarks = clip.bookmarks();
            resetRange();
        }

        void resetRange() {
            first = 0;
            last = clip.samples().size() - 1;
            rebuild();
        }

        private void rebuild() {
            path = ReviewAnalyzer.path(clip.samples(), first, last, REVIEW_PATH_LINES);
            stats = ReviewAnalyzer.summarize(clip.samples(), first, last);
            seek(cursor);
        }

        void setStart() {
            first = frame();
            rebuild();
        }

        void setEnd() {
            last = frame();
            rebuild();
        }

        int frame() {
            return ReviewAnalyzer.floorIndex(clip.samples(), cursor, first, last);
        }

        void seek(double tick) {
            cursor = Math.clamp(tick, startTick(), endTick());
        }

        void seekFrame(int index) {
            seek(clip.samples().get(Math.clamp(index, first, last)).tick());
        }

        int startTick() {
            return clip.samples().get(first).tick();
        }

        int endTick() {
            return clip.samples().get(last).tick();
        }

        boolean toggle() {
            if (startTick() == endTick()) return false;
            if (!playing && cursor >= endTick()) seek(startTick());
            playing = !playing;
            return true;
        }

        void advance(double speed, boolean loop) {
            if (!playing) return;
            int duration = endTick() - startTick();
            if (duration <= 0) {
                playing = false;
                return;
            }
            double tick = cursor + speed;
            if (tick > endTick() && loop) tick = startTick() + (tick - startTick()) % duration;
            seek(tick);
            if (!loop && cursor >= endTick()) playing = false;
        }

        boolean bookmark() {
            int index = frame();
            if (bookmarks.size() >= REVIEW_MAX_BOOKMARKS || bookmarks.contains(index)) return false;
            bookmarks.add(index);
            bookmarks.sort(Integer::compareTo);
            return true;
        }

        ReviewSample position() {
            return ReviewAnalyzer.interpolated(clip.samples(), cursor, first, last);
        }
    }

    private void clearMotionReview() {
        reviewLevel = null;
        reviewTick = 0;
        reviewSequence = 0;
        reviewRecording = null;
        reviewClips.clear();
        reviewPlayback = null;
    }

    private boolean reviewInWorld() {
        return isActive() && reviewEnabled.get() && mc.level != null && mc.player != null;
    }

    private boolean currentReview(ClientLevel level) {
        return reviewInWorld() && reviewLevel == level && mc.level == level;
    }

    private void syncMotionReviewLevel() {
        if (reviewLevel == mc.level) return;
        clearMotionReview();
        reviewLevel = mc.level;
    }

    private void updateMotionReview() {
        if (!reviewInWorld()) return;
        syncMotionReviewLevel();
        reviewTick++;
        if (reviewPlayback != null) reviewPlayback.advance(reviewSpeed.get(), reviewLoop.get());
        var recording = reviewRecording;
        if (recording == null) return;
        Entity entity = reviewLevel.getEntity(recording.subject.id());
        if (entity == null || entity.isRemoved() || !entity.getUUID().equals(recording.subject.uuid())) {
            finishMotionReview(ReviewEnd.Lost);
            return;
        }
        int elapsed = (int) (reviewTick - recording.started);
        var sample = sampleMotionReview(entity, elapsed);
        if (!sample.valid()) {
            finishMotionReview(ReviewEnd.Invalid);
            return;
        }
        if (entity.distanceToSqr(mc.player) > recording.rangeSquared) {
            finishMotionReview(ReviewEnd.Range);
            return;
        }
        if (recording.due(elapsed)) recording.append(sample);
        if (elapsed >= recording.duration) finishMotionReview(ReviewEnd.Limit);
    }

    private static ReviewSample sampleMotionReview(Entity entity, int elapsed) {
        var bounds = entity.getBoundingBox();
        float width = (float) Math.max(bounds.getXsize(), bounds.getZsize());
        float health = entity instanceof LivingEntity living ? living.getHealth() : Float.NaN;
        return new ReviewSample(elapsed, entity.getX(), entity.getY(), entity.getZ(),
            width, (float) bounds.getYsize(), entity.onGround(), health, false);
    }

    private void finishMotionReview(ReviewEnd reason) {
        var recording = reviewRecording;
        reviewRecording = null;
        if (recording == null) return;
        if (recording.samples.size() < 2) {
            warning("No clip saved: recording ended before a second valid sample.");
            return;
        }
        var clip = new ReviewClip(++reviewSequence, recording.subject, reason,
            List.copyOf(recording.samples), new ArrayList<>(recording.bookmarks));
        reviewClips.addFirst(clip);
        if (reviewClips.size() > REVIEW_MAX_CLIPS) {
            var removed = reviewClips.removeLast();
            if (reviewPlayback != null && reviewPlayback.clip == removed) reviewPlayback = null;
        }
        info("Saved motion clip #%d (%s).", clip.number(), reason.title);
    }

    private void toggleMotionRecording() {
        if (reviewRecording != null) {
            finishMotionReview(ReviewEnd.Manual);
            return;
        }
        if (!(mc.hitResult instanceof EntityHitResult hit)) {
            warning("Aim at an entity to start a motion recording.");
            return;
        }
        Entity entity = hit.getEntity();
        if (entity.isRemoved() || entity == mc.player || entity.level() != mc.level) return;
        double limit = reviewRange.get();
        if (entity.distanceToSqr(mc.player) > limit * limit) {
            warning("The selected entity is outside the recording range.");
            return;
        }
        var sample = sampleMotionReview(entity, 0);
        if (!sample.valid()) {
            warning("The selected entity does not have usable bounds.");
            return;
        }
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        var subject = new ReviewSubject(entity.getId(), entity.getUUID(),
            watchSafeText(entity.getName().getString()), key == null ? "entity" : key.toString());
        reviewRecording = new ReviewRecording(subject, reviewTick, reviewDuration.get() * REVIEW_TICKS_PER_SECOND,
            reviewInterval.get(), limit * limit);
        reviewRecording.append(sample);
        info("Recording %s. Press the key again to finish.", subject.name());
    }

    @EventHandler
    private void onMotionReviewKey(KeyInputEvent event) {
        if (event.action == KeyAction.Press) handleMotionReviewKey(reviewRecordKey.get().matches(event.input),
            reviewBookmarkKey.get().matches(event.input), reviewPlayKey.get().matches(event.input));
    }

    @EventHandler
    private void onMotionReviewMouse(MouseClickEvent event) {
        if (event.action == KeyAction.Press) handleMotionReviewKey(reviewRecordKey.get().matches(event.input),
            reviewBookmarkKey.get().matches(event.input), reviewPlayKey.get().matches(event.input));
    }

    private void handleMotionReviewKey(boolean record, boolean bookmark, boolean play) {
        if (!(record || bookmark || play) || !reviewInWorld() || mc.gui.screen() != null || mc.gui.hud.isHidden()) return;
        syncMotionReviewLevel();
        if (record) {
            toggleMotionRecording();
        } else if (bookmark) {
            boolean added;
            if (reviewRecording != null) added = reviewRecording.bookmark();
            else if (reviewPlayback != null) added = reviewPlayback.bookmark();
            else {
                warning("Start a recording or open a motion clip first.");
                return;
            }
            if (added) info("Bookmarked the observed frame.");
            else warning("This frame is already bookmarked or the bookmark limit was reached.");
        } else {
            if (reviewPlayback == null && !reviewClips.isEmpty()) reviewPlayback = new ReviewPlayback(reviewClips.getFirst());
            if (reviewPlayback == null) warning("Record a motion clip first.");
            else if (!reviewPlayback.toggle()) warning("Select at least two frames to play this interval.");
        }
    }

    private void renderMotionReview(Render3DEvent event) {
        var playback = reviewPlayback;
        if (!currentReview(reviewLevel) || playback == null || mc.gui.hud.isHidden()) return;
        var renderer = reviewOcclusion.get() ? event.depthRenderer : event.renderer;
        if (renderer == null) return;
        if (reviewPath.get()) drawMotionReviewPath(renderer, playback);
        var point = playback.position();
        if (point != null) {
            double radius = point.width() * 0.5;
            var color = reviewCursorColor.get();
            renderer.box(point.x() - radius, point.y(), point.z() - radius,
                point.x() + radius, point.y() + point.height(), point.z() + radius,
                color, color, ShapeMode.Lines, 0);
        }
    }

    private void drawMotionReviewPath(Renderer3D renderer, ReviewPlayback playback) {
        for (var line : playback.path) {
            var start = playback.clip.samples().get(line.start());
            var end = playback.clip.samples().get(line.end());
            var color = line.airborne() && reviewGroundColors.get() ? reviewAirColor.get() : reviewPathColor.get();
            if (end.tick() > playback.cursor) reviewLineColor.set(color).a(color.a / 3);
            else reviewLineColor.set(color);
            renderer.line(start.x(), start.y() + 0.08, start.z(), end.x(), end.y() + 0.08, end.z(), reviewLineColor);
        }
    }

    private enum ReviewEventKind {
        Bookmark("Bookmark"),
        Gap("Gap before sample"),
        Takeoff("Ground contact lost"),
        Landing("Ground contact restored"),
        Health("Observed health changed");

        private final String title;

        ReviewEventKind(String title) {
            this.title = title;
        }
    }

    private record ReviewEvent(int frame, ReviewEventKind kind, String detail) {}

    private static List<ReviewEvent> reviewEvents(ReviewPlayback playback, boolean bookmarksOnly) {
        List<ReviewEvent> result = new ArrayList<>();
        var samples = playback.clip.samples();
        int bookmark = 0;
        for (int i = playback.first; i <= playback.last; i++) {
            while (bookmark < playback.bookmarks.size() && playback.bookmarks.get(bookmark) < i) bookmark++;
            if (bookmark < playback.bookmarks.size() && playback.bookmarks.get(bookmark) == i) {
                result.add(new ReviewEvent(i, ReviewEventKind.Bookmark, ""));
            }
            if (bookmarksOnly || i == playback.first) continue;
            var point = samples.get(i);
            if (point.beginsSegment()) {
                result.add(new ReviewEvent(i, ReviewEventKind.Gap, "Path is unknown"));
                continue;
            }
            var previous = samples.get(i - 1);
            if (previous.grounded() != point.grounded()) {
                result.add(new ReviewEvent(i, point.grounded() ? ReviewEventKind.Landing : ReviewEventKind.Takeoff, ""));
            }
            if (Float.isFinite(previous.health()) && Float.isFinite(point.health())
                && Math.abs(point.health() - previous.health()) >= 0.5f) {
                result.add(new ReviewEvent(i, ReviewEventKind.Health,
                    reviewDecimal(previous.health()) + " → " + reviewDecimal(point.health()) + " HP"));
            }
        }
        return result;
    }

    private static final class ReviewMenu {
        private int eventsPage;
        private boolean bookmarksOnly;
        private ReviewComparison comparison;
    }

    private record ReviewComparison(long clip, int firstTick, int lastTick, ReviewStats stats) {}

    private void addMotionReviewBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Motion Review"));
        WTable table = list.add(theme.table()).expandX().widget();
        var menu = new ReviewMenu();
        var level = mc.level;
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Refresh review")).widget().action = () -> fillMotionReviewBrowser(theme, table, menu, level);
        controls.add(theme.button("Finish recording")).widget().action = () -> {
            if (currentReview(level)) finishMotionReview(ReviewEnd.Manual);
            fillMotionReviewBrowser(theme, table, menu, level);
        };
        controls.add(theme.button("Hide replay")).widget().action = () -> {
            if (currentReview(level)) reviewPlayback = null;
            fillMotionReviewBrowser(theme, table, menu, level);
        };
        fillMotionReviewBrowser(theme, table, menu, level);
    }

    private void fillMotionReviewBrowser(GuiTheme theme, WTable table, ReviewMenu menu, ClientLevel level) {
        table.clear();
        if (!currentReview(level)) {
            table.add(theme.label("Open the ESP menu while Motion Review is active in a world."));
            return;
        }
        if (reviewRecording != null) {
            var recording = reviewRecording;
            table.add(theme.label("Recording " + recording.subject.name() + " · "
                + reviewTime(reviewTick - recording.started) + " · " + recording.samples.size() + " samples"));
            table.row();
        }
        if (reviewClips.isEmpty()) {
            table.add(theme.label("Bind Record Aimed Entity, point at an entity, and press the key."));
            return;
        }
        table.add(theme.label("Saved clips · this world session only"));
        table.row();
        Runnable refresh = () -> fillMotionReviewBrowser(theme, table, menu, level);
        for (ReviewClip clip : reviewClips) {
            var row = table.add(theme.horizontalList()).widget();
            String duration = reviewTime(clip.samples().getLast().tick());
            row.add(theme.label("#" + clip.number() + " · " + clip.subject().name() + " · " + duration));
            row.add(theme.button("Open")).widget().action = () -> {
                if (!currentReview(level) || !reviewClips.contains(clip)) return;
                if (reviewPlayback == null || reviewPlayback.clip != clip) reviewPlayback = new ReviewPlayback(clip);
                menu.eventsPage = 0;
                refresh.run();
            };
            table.row();
        }
        var playback = reviewPlayback;
        if (playback == null) return;
        addReviewPlaybackControls(theme, table, menu, level, playback, refresh);
    }

    private boolean currentPlayback(ClientLevel level, ReviewPlayback playback) {
        return currentReview(level) && playback == reviewPlayback;
    }

    private void addReviewPlaybackControls(GuiTheme theme, WTable table, ReviewMenu menu, ClientLevel level,
                                           ReviewPlayback playback, Runnable refresh) {
        var clip = playback.clip;
        table.add(theme.label("Historical replay #" + clip.number() + " · " + clip.end().title));
        table.row();
        table.add(theme.label(clip.subject().type() + " · " + clip.samples().size() + " samples"));
        table.row();
        var readout = table.add(theme.label(reviewFrameText(playback))).widget();
        table.row();

        if (playback.startTick() < playback.endTick()) {
            var slider = table.add(theme.slider(playback.cursor, playback.startTick(), playback.endTick())).expandX().widget();
            slider.action = () -> {
                if (!currentPlayback(level, playback)) return;
                playback.playing = false;
                playback.seekFrame(ReviewAnalyzer.floorIndex(clip.samples(), slider.get(), playback.first, playback.last));
                readout.set(reviewFrameText(playback));
            };
            table.row();
        }

        var transport = table.add(theme.horizontalList()).widget();
        transport.add(theme.button(playback.playing ? "Pause" : "Play")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            if (!playback.toggle()) warning("Select at least two frames to play this interval.");
            refresh.run();
        };
        transport.add(theme.button("Previous frame")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            playback.playing = false;
            playback.seekFrame(playback.frame() - 1);
            refresh.run();
        };
        transport.add(theme.button("Next frame")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            playback.playing = false;
            playback.seekFrame(playback.frame() + 1);
            refresh.run();
        };
        transport.add(theme.button("Bookmark frame")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            if (!playback.bookmark()) warning("This frame is already bookmarked or the bookmark limit was reached.");
            refresh.run();
        };
        table.row();

        var trim = table.add(theme.horizontalList()).widget();
        trim.add(theme.button("Start here")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            playback.playing = false;
            playback.setStart();
            menu.eventsPage = 0;
            refresh.run();
        };
        trim.add(theme.button("End here")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            playback.playing = false;
            playback.setEnd();
            menu.eventsPage = 0;
            refresh.run();
        };
        trim.add(theme.button("Reset interval")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            playback.resetRange();
            menu.eventsPage = 0;
            refresh.run();
        };
        trim.add(theme.button("Copy interval CSV")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            copyObservationReport(buildReviewReport(level, playback), "motion");
        };
        table.row();

        addReviewStats(theme, table, playback);
        addReviewComparison(theme, table, menu, level, playback, refresh);
        addReviewEvents(theme, table, menu, level, playback, refresh);
        var management = table.add(theme.horizontalList()).widget();
        management.add(theme.button("Copy frame coordinates")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            BlockPos pos = clip.samples().get(playback.frame()).block();
            mc.keyboardHandler.setClipboard(pos.toShortString() + " (" + level.dimension().identifier() + ") · historical motion sample");
            info("Copied historical frame coordinates.");
        };
        management.add(theme.button("Remove this clip")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            reviewClips.remove(clip);
            reviewPlayback = null;
            if (menu.comparison != null && menu.comparison.clip() == clip.number()) menu.comparison = null;
            menu.eventsPage = 0;
            refresh.run();
        };
        table.row();
    }

    private static void addReviewStats(GuiTheme theme, WTable table, ReviewPlayback playback) {
        var stats = playback.stats;
        table.add(theme.label("Interval " + reviewTime(playback.startTick()) + " → " + reviewTime(playback.endTick())
            + " · observed " + reviewTime(stats.coveredTicks()) + " of " + reviewTime(stats.duration())));
        table.row();
        table.add(theme.label("Path " + reviewDecimal(stats.distance()) + " b · horizontal "
            + reviewDecimal(stats.horizontal()) + " b · " + stats.gaps() + " gaps"));
        table.row();
        table.add(theme.label("Climbed " + reviewDecimal(stats.ascent()) + " b · descended " + reviewDecimal(stats.descent()) + " b"));
        table.row();
        table.add(theme.label("Mean " + reviewDecimal(stats.meanSpeed()) + " b/s · peak sampled "
            + reviewDecimal(stats.peakSpeed()) + " b/s"));
        table.row();
        table.add(theme.label("Airborne at samples: " + reviewDecimal(stats.airbornePercent())
            + "% of observed time · takeoffs " + stats.takeoffs() + " · landings " + stats.landings()));
        table.row();
        if (Float.isFinite(stats.healthMin())) {
            table.add(theme.label("Sampled health: " + reviewHealth(stats.healthStart()) + " → "
                + reviewHealth(stats.healthEnd()) + " · range " + reviewHealth(stats.healthMin()) + "–" + reviewHealth(stats.healthMax())));
            table.row();
        }
    }

    private void addReviewComparison(GuiTheme theme, WTable table, ReviewMenu menu, ClientLevel level,
                                     ReviewPlayback playback, Runnable refresh) {
        var controls = table.add(theme.horizontalList()).widget();
        controls.add(theme.button("Use interval as baseline")).widget().action = () -> {
            if (!currentPlayback(level, playback)) return;
            menu.comparison = new ReviewComparison(playback.clip.number(), playback.startTick(), playback.endTick(), playback.stats);
            refresh.run();
        };
        if (menu.comparison != null) {
            controls.add(theme.button("Clear baseline")).widget().action = () -> {
                menu.comparison = null;
                refresh.run();
            };
        }
        table.row();
        var comparison = menu.comparison;
        if (comparison == null) return;
        var reference = comparison.stats();
        var actual = playback.stats;
        table.add(theme.label("Baseline: clip #" + comparison.clip() + " · " + reviewTime(comparison.firstTick())
            + " → " + reviewTime(comparison.lastTick())));
        table.row();
        table.add(theme.label("Path " + reviewSigned(actual.distance() - reference.distance())
            + " b · observed time " + reviewSigned((actual.coveredTicks() - reference.coveredTicks()) / 20.0) + " s"));
        table.row();
        if (actual.coveredTicks() > 0 && reference.coveredTicks() > 0) {
            table.add(theme.label("Mean speed " + reviewSigned(actual.meanSpeed() - reference.meanSpeed())
                + " b/s · airborne " + reviewSigned(actual.airbornePercent() - reference.airbornePercent()) + " percentage points"));
            table.row();
        }
    }

    private void addReviewEvents(GuiTheme theme, WTable table, ReviewMenu menu, ClientLevel level,
                                 ReviewPlayback playback, Runnable refresh) {
        var events = reviewEvents(playback, menu.bookmarksOnly);
        var page = StorageSightingBrowser.page(events, menu.eventsPage, 5);
        menu.eventsPage = page.index();
        table.add(theme.label((menu.bookmarksOnly ? "Bookmarks" : "Notable samples") + " · "
            + page.total() + " · page " + (page.index() + 1) + "/" + page.pages()));
        table.row();
        for (ReviewEvent event : page.entries()) {
            var row = table.add(theme.horizontalList()).widget();
            var point = playback.clip.samples().get(event.frame());
            row.add(theme.label(reviewTime(point.tick()) + " · " + event.kind().title
                + (event.detail().isEmpty() ? "" : " · " + event.detail())));
            row.add(theme.button("Jump")).widget().action = () -> {
                if (!currentPlayback(level, playback)) return;
                playback.playing = false;
                playback.seekFrame(event.frame());
                refresh.run();
            };
            if (event.kind() == ReviewEventKind.Bookmark) {
                row.add(theme.button("Remove bookmark")).widget().action = () -> {
                    if (!currentPlayback(level, playback)) return;
                    playback.bookmarks.remove(Integer.valueOf(event.frame()));
                    refresh.run();
                };
            }
            table.row();
        }
        var paging = table.add(theme.horizontalList()).widget();
        paging.add(theme.button("Earlier events")).widget().action = () -> {
            menu.eventsPage = Math.max(0, menu.eventsPage - 1);
            refresh.run();
        };
        paging.add(theme.button("Later events")).widget().action = () -> {
            menu.eventsPage++;
            refresh.run();
        };
        paging.add(theme.button(menu.bookmarksOnly ? "All events" : "Bookmarks only")).widget().action = () -> {
            menu.bookmarksOnly = !menu.bookmarksOnly;
            menu.eventsPage = 0;
            refresh.run();
        };
        table.row();
    }

    private static ObservationCsv buildReviewReport(ClientLevel level, ReviewPlayback playback) {
        var report = new ObservationCsv("clip", "dimension", "entity_type", "name", "client_tick", "x", "y", "z",
            "grounded", "health", "gap_before", "bookmark");
        var clip = playback.clip;
        // Keep both endpoint frames when the selected range exceeds the clipboard row cap.
        int count = playback.last - playback.first + 1;
        int rows = Math.min(ObservationCsv.MAX_ROWS, count);
        int priorIndex = playback.first - 1;
        for (int i = 0; i < rows; i++) {
            int index = rows == 1 ? playback.first : playback.first + i * (count - 1) / (rows - 1);
            var sample = clip.samples().get(index);
            boolean gapBefore = false;
            for (int frame = priorIndex + 1; frame <= index; frame++) {
                gapBefore |= clip.samples().get(frame).beginsSegment();
            }
            priorIndex = index;
            report.add(clip.number(), level.dimension().identifier(), clip.subject().type(), clip.subject().name(),
                sample.tick(), sample.x(), sample.y(), sample.z(), sample.grounded(),
                Float.isFinite(sample.health()) ? sample.health() : null,
                gapBefore, playback.bookmarks.contains(index));
        }
        report.omitted += count - rows;
        return report;
    }

    private static String reviewFrameText(ReviewPlayback playback) {
        var sample = playback.clip.samples().get(playback.frame());
        return "Observed " + reviewTime(sample.tick()) + " · " + sample.block().toShortString()
            + " · " + (sample.grounded() ? "grounded" : "airborne")
            + (Float.isFinite(sample.health()) ? " · " + reviewHealth(sample.health()) : "");
    }

    private static String reviewTime(double ticks) {
        return String.format(Locale.ROOT, "%.2f s", ticks / REVIEW_TICKS_PER_SECOND);
    }

    private static String reviewDecimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String reviewSigned(double value) {
        return String.format(Locale.ROOT, "%+.1f", value);
    }

    private static String reviewHealth(float health) {
        return Float.isFinite(health) ? reviewDecimal(health) + " HP" : "unknown";
    }

    private HudPanel motionReviewPanel(Render2DEvent event, HudPanel radarPanel, HudPanel focusPanel,
                                       HudPanel watchPanel, HudPanel activityPanel) {
        if (!currentReview(reviewLevel) || reviewRecording == null && reviewPlayback == null) return null;
        int width = Math.min(184, event.screenWidth - PANEL_MARGIN * 2);
        if (width < 100) return null;
        int y = PANEL_MARGIN;
        if (radarPanel != null) y = Math.max(y, radarPanel.bottom() + PANEL_MARGIN);
        if (focusPanel != null) y = Math.max(y, focusPanel.bottom() + PANEL_MARGIN);
        if (watchPanel != null) y = Math.max(y, watchPanel.bottom() + PANEL_MARGIN);
        if (activityPanel != null) y = Math.max(y, activityPanel.bottom() + PANEL_MARGIN);
        return y + 26 <= event.screenHeight - 42
            ? new HudPanel((event.screenWidth - width) / 2, y, width, 26) : null;
    }

    private void drawMotionReviewPanel(Render2DEvent event, HudPanel panel) {
        String title;
        String subtitle;
        int accent;
        if (reviewRecording != null) {
            var recording = reviewRecording;
            title = "Recording motion";
            long elapsed = (reviewTick - recording.started) / REVIEW_TICKS_PER_SECOND;
            subtitle = elapsed + " s · " + recording.subject.name();
            accent = 0xFFEF805D;
        } else {
            var playback = reviewPlayback;
            title = "Historical replay #" + playback.clip.number() + (playback.playing ? "" : " · paused");
            subtitle = (int) (playback.cursor / REVIEW_TICKS_PER_SECOND) + " s · " + playback.clip.subject().name();
            accent = withAlpha(reviewCursorColor.get(), 255);
        }
        drawPanel(event, panel, accent);
        drawHudText(event, title, panel.x() + 5, panel.y() + 4, panel.width() - 10, PANEL_FG);
        drawHudText(event, subtitle, panel.x() + 5, panel.y() + 14, panel.width() - 10, PANEL_MUTED);
    }

    public ESP() {
        super(Categories.Render, "esp", "Renders entities through walls.");
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        if (liveBrowser.get()) addLiveBrowser(theme, list);
        if (watchEnabled.get()) addWatchBrowser(theme, list);
        if (rosterEnabled.get()) addRosterBrowser(theme, list);
        if (groupsEnabled.get()) addEntityGroupsBrowser(theme, list);
        if (dropsEnabled.get()) addDroppedItemsBrowser(theme, list);
        if (activityEnabled.get()) addActivityBrowser(theme, list);
        if (framesEnabled.get()) addFrameBrowser(theme, list);
        if (projectileMonitor.get()) addProjectileBrowser(theme, list);
        if (gearEnabled.get()) addGearBrowser(theme, list);
        if (effectsCatalogEnabled.get()) addEffectCatalogBrowser(theme, list);
        if (linkExplorer.get()) addLinkBrowser(theme, list);
        if (reviewEnabled.get()) addMotionReviewBrowser(theme, list);
        list.add(theme.label("Historical entity locations; current positions are unknown."));
        WTable table = list.add(theme.table()).widget();
        int[] page = {0};
        fillLastSeenBrowser(theme, table, page);
        var controls = list.add(theme.horizontalList()).widget();
        var previous = controls.add(theme.button("Previous")).widget();
        previous.action = () -> { page[0] = Math.max(0, page[0] - 1); fillLastSeenBrowser(theme, table, page); };
        var next = controls.add(theme.button("Next")).widget();
        next.action = () -> { page[0]++; fillLastSeenBrowser(theme, table, page); };
        var refresh = controls.add(theme.button("Refresh sightings")).widget();
        refresh.action = () -> fillLastSeenBrowser(theme, table, page);
        var clear = list.add(theme.button("Clear last-seen markers")).widget();
        clear.action = () -> {
            lastSeenEntities.clear();
            lastSeenEdgeHints.clear();
            page[0] = 0;
            fillLastSeenBrowser(theme, table, page);
            info("Cleared last-seen markers.");
        };
        return list;
    }

    public enum LiveKind { All, Players, Living, Other }
    public enum LiveOrder { Nearest, Farthest, Name, LowestHealth }
    public enum RadarOrientation { HeadingUp, NorthUp }
    public enum PanelCorner { Left, Right }

    private record LiveRow(int entityId, UUID uuid, String name, String type, BlockPos pos, double distanceSquared,
                           double deltaY, float health, float maximumHealth, float absorption,
                           String mainHand, String offHand, int armor) {
        String equipment() {
            StringBuilder items = new StringBuilder();
            if (mainHand != null) items.append(mainHand);
            if (offHand != null) {
                if (!items.isEmpty()) items.append(" / ");
                items.append(offHand).append(" (offhand)");
            }
            if (armor > 0) {
                if (!items.isEmpty()) items.append(" · ");
                items.append("Armor ").append(armor).append("/4");
            }
            return items.toString();
        }

        String vitality() {
            if (!Float.isFinite(health) || !Float.isFinite(maximumHealth) || maximumHealth <= 0) return "";
            String text = Math.round(health) + "/" + Math.round(maximumHealth) + " HP";
            if (Float.isFinite(absorption) && absorption > 0) text += " +" + Math.round(absorption) + " absorption";
            return text;
        }
    }

    private static final Comparator<LiveRow> LIVE_NEAREST = Comparator.comparingDouble(LiveRow::distanceSquared)
        .thenComparing(LiveRow::uuid);
    private static final Comparator<LiveRow> LIVE_FARTHEST = Comparator.comparingDouble(LiveRow::distanceSquared)
        .reversed().thenComparing(LiveRow::uuid);
    private static final Comparator<LiveRow> LIVE_NAME = Comparator.comparing(LiveRow::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(LIVE_NEAREST);
    private static final Comparator<LiveRow> LIVE_HEALTH = Comparator
        .comparingDouble((LiveRow row) -> Float.isFinite(row.health()) ? row.health() : Double.POSITIVE_INFINITY)
        .thenComparing(LIVE_NEAREST);

    private static final class LiveMenu {
        int page;
    }

    private void addLiveBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Live Entities"));
        WTable table = list.add(theme.table()).widget();
        LiveMenu menu = new LiveMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page--;
            fillLiveBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillLiveBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh live")).widget().action = () -> fillLiveBrowser(theme, table, menu);
        controls.add(theme.button("Unpin")).widget().action = () -> {
            clearFocus();
            fillLiveBrowser(theme, table, menu);
        };
        fillLiveBrowser(theme, table, menu);
    }

    private void fillLiveBrowser(GuiTheme theme, WTable table, LiveMenu menu) {
        table.clear();
        if (!isActive() || mc.level == null || mc.player == null) {
            table.add(theme.label("Enable ESP while in a world to browse loaded entities."));
            return;
        }

        ClientLevel level = mc.level;
        List<LiveRow> rows = collectLiveRows(level, mc.player.position());
        int perPage = livePageSize.get();
        int totalPages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, totalPages - 1);
        int start = menu.page * perPage;
        int end = Math.min(start + perPage, rows.size());
        table.add(theme.label("Matches: " + rows.size() + " · page " + (menu.page + 1) + "/" + totalPages));
        table.row();
        if (rows.isEmpty()) {
            table.add(theme.label("No loaded entities match these filters."));
            return;
        }
        for (int i = start; i < end; i++) {
            addLiveRow(theme, table, menu, level, rows.get(i));
        }
    }

    private List<LiveRow> collectLiveRows(ClientLevel level, Vec3 origin) {
        List<LiveRow> rows = new ArrayList<>();
        String[] terms = searchTerms(liveSearch.get());
        boolean selectedOnly = liveSelectedTypes.get();
        LiveKind kind = liveKind.get();
        for (Entity entity : level.entitiesForRendering()) {
            if (!isInspectable(entity) || !matchesKind(entity, kind)) continue;
            if (selectedOnly && !entities.get().contains(entity.getType())) continue;
            if (!inLiveRange(entity)) continue;

            LiveRow row = readLiveRow(entity, origin, liveShowDetails.get() || terms.length != 0);
            if (matchesLiveTerms(row, terms)) rows.add(row);
        }
        rows.sort(switch (liveOrder.get()) {
            case Nearest -> LIVE_NEAREST;
            case Farthest -> LIVE_FARTHEST;
            case Name -> LIVE_NAME;
            case LowestHealth -> LIVE_HEALTH;
        });
        return rows;
    }

    private static String[] searchTerms(String input) {
        if (input == null || input.isBlank()) return new String[0];
        return input.strip().toLowerCase(Locale.ROOT).split("\\s+");
    }

    private static boolean matchesKind(Entity entity, LiveKind kind) {
        return switch (kind) {
            case All -> true;
            case Players -> entity instanceof Player;
            case Living -> entity instanceof LivingEntity && !(entity instanceof Player);
            case Other -> !(entity instanceof LivingEntity);
        };
    }

    private static boolean matchesLiveTerms(LiveRow row, String[] terms) {
        if (terms.length == 0) return true;
        String searchable = (row.name() + " " + row.type() + " " + row.equipment() + " " + row.pos().toShortString())
            .toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (!searchable.contains(term)) return false;
        }
        return true;
    }

    private static LiveRow readLiveRow(Entity entity, Vec3 origin, boolean equipment) {
        String name = entity.getName().getString();
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        String type = key == null ? "entity" : key.getPath().replace('_', ' ');
        LivingEntity living = entity instanceof LivingEntity value ? value : null;
        return new LiveRow(entity.getId(), entity.getUUID(), name, type, entity.blockPosition(),
            entity.distanceToSqr(origin), entity.getY() - origin.y,
            living == null ? Float.NaN : living.getHealth(),
            living == null ? Float.NaN : living.getMaxHealth(),
            living == null ? Float.NaN : living.getAbsorptionAmount(),
            living == null || !equipment ? null : itemName(living.getMainHandItem()),
            living == null || !equipment ? null : itemName(living.getOffhandItem()),
            living == null || !equipment ? 0 : armorSlots(living));
    }

    private void addLiveRow(GuiTheme theme, WTable table, LiveMenu menu, ClientLevel level, LiveRow row) {
        boolean pinned = focus != null && focus.level() == level && focus.uuid().equals(row.uuid());
        String title = (pinned ? "Pinned: " : "") + row.name() + " · " + row.type()
            + " · " + HistoricalLocationText.distance(row.distanceSquared());
        table.add(theme.label(title));
        table.row();
        if (liveShowDetails.get()) {
            String details = heightText(row.deltaY());
            if (!row.vitality().isEmpty()) details += " · " + row.vitality();
            if (!row.equipment().isEmpty()) details += " · " + row.equipment();
            table.add(theme.label(details));
            table.row();
        }
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button(pinned ? "Unpin" : "Pin")).widget().action = () -> {
            Entity current = resolveLiveRow(level, row);
            if (current == null) warning("That entity is no longer available. Refresh the list.");
            else toggleFocus(current);
            fillLiveBrowser(theme, table, menu);
        };
        if (rosterEnabled.get()) {
            boolean tracked = rosterLevel == level && rosterEntries.containsKey(row.uuid());
            actions.add(theme.button(tracked ? "Untrack" : "Track")).widget().action = () -> {
                Entity current = resolveLiveRow(level, row);
                if (current == null) warning("That entity is no longer available. Refresh the list.");
                else toggleRosterEntity(current);
                fillLiveBrowser(theme, table, menu);
            };
        }
        actions.add(theme.button("Copy live XYZ")).widget().action = () -> copyLiveCoordinates(level, row);
        table.row();
    }

    private Entity resolveLiveRow(ClientLevel level, LiveRow row) {
        if (!isActive() || level != mc.level || mc.player == null) return null;
        Entity entity = level.getEntity(row.entityId());
        if (!isInspectable(entity) || !row.uuid().equals(entity.getUUID())) return null;
        return entity;
    }

    private void copyLiveCoordinates(ClientLevel level, LiveRow row) {
        Entity current = resolveLiveRow(level, row);
        if (current == null) {
            warning("That entity is no longer available. Refresh the list.");
            return;
        }
        BlockPos pos = current.blockPosition();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ")");
        info("Copied observed location.");
    }

    static String heightText(double deltaY) {
        if (!Double.isFinite(deltaY)) return "Height unknown";
        long blocks = Math.round(Math.abs(deltaY));
        if (blocks == 0) return "Same height";
        return blocks + (blocks == 1 ? " block " : " blocks ") + (deltaY > 0 ? "above" : "below");
    }

    private void fillLastSeenBrowser(GuiTheme theme, WTable table, int[] page) {
        table.clear();
        if (!isActive() || !lastSeen.get() || mc.level == null || mc.player == null || lastSeenLevel != mc.level) {
            page[0] = 0;
            table.add(theme.label("Enable ESP and Last Seen Markers in a world."));
            return;
        }
        ClientLevel menuLevel = mc.level;
        var player = mc.player.position();
        List<ESPLastSeenBrowser.Observation> observations = new ArrayList<>();
        for (var item : lastSeenEntities.entrySet()) {
            LastSeen sighting = item.getValue();
            if (!entities.get().contains(sighting.type())) continue;
            AABB box = sighting.box();
            var kind = BuiltInRegistries.ENTITY_TYPE.getKey(sighting.type());
            observations.add(new ESPLastSeenBrowser.Observation(item.getKey(), sighting.name(),
                kind == null ? "entity" : kind.getPath().replace('_', ' '),
                (box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2, (box.minZ + box.maxZ) / 2, sighting.seenAt()));
        }
        long lifetime = lastSeenSeconds.get() * 1_000_000_000L;
        var filtered = ESPLastSeenBrowser.filter(observations, player.x, player.y, player.z, System.nanoTime(), lifetime,
            lastSeenBrowserOrder.get(), lastSeenBrowserSearch.get(), lastSeenBrowserRange.get());
        var current = ESPLastSeenBrowser.page(filtered, page[0], 5);
        page[0] = current.index();
        table.add(theme.label("Historical locations: " + current.total() + " | page " + (current.index() + 1) + "/" + current.pages()));
        table.row();
        for (var entry : current.entries()) {
            var observation = entry.observation();
            LastSeen expected = lastSeenEntities.get(observation.id());
            BlockPos pos = BlockPos.containing(observation.x(), observation.y(), observation.z());
            table.add(theme.label(observation.name() + " | " + observation.kind() + " | " + pos.toShortString() + " | "
                + HistoricalLocationText.age(entry.ageNanos()) + " ago | " + HistoricalLocationText.distance(entry.distanceSquared())));
            table.row();
            var actions = table.add(theme.horizontalList()).widget();
            var save = actions.add(theme.button("Save waypoint")).widget();
            save.action = () -> saveLastSeen(observation.id(), expected, pos, menuLevel);
            var copy = actions.add(theme.button("Copy XYZ")).widget();
            copy.action = () -> copyLastSeen(observation.id(), expected, pos, menuLevel);
            var forget = actions.add(theme.button("Forget")).widget();
            forget.action = () -> {
                if (currentLastSeen(observation.id(), expected, menuLevel)) lastSeenEntities.remove(observation.id());
                else warning("That observation changed; refresh the browser.");
                fillLastSeenBrowser(theme, table, page);
            };
            table.row();
        }
    }

    private boolean currentLastSeen(UUID id, LastSeen expected, ClientLevel menuLevel) {
        if (!isActive() || !lastSeen.get() || menuLevel == null || menuLevel != mc.level || menuLevel != lastSeenLevel
            || mc.player == null || expected == null || lastSeenEntities.get(id) != expected || !entities.get().contains(expected.type())) return false;
        long lifetime = lastSeenSeconds.get() * 1_000_000_000L;
        return lifetime == 0 || Math.max(0, System.nanoTime() - expected.seenAt()) < lifetime;
    }

    private void saveLastSeen(UUID id, LastSeen expected, BlockPos pos, ClientLevel menuLevel) {
        if (!currentLastSeen(id, expected, menuLevel)) {
            warning("That observation changed or expired; refresh the browser.");
            return;
        }
        if (menuLevel.dimension() != Level.OVERWORLD && menuLevel.dimension() != Level.NETHER && menuLevel.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals("Last seen entity")) {
                info("This historical location is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().name("Last seen entity").pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved a historical location at %s; the entity may have moved.", pos.toShortString());
    }

    private void copyLastSeen(UUID id, LastSeen expected, BlockPos pos, ClientLevel menuLevel) {
        if (!currentLastSeen(id, expected, menuLevel)) {
            warning("That observation changed or expired; refresh the browser.");
            return;
        }
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + menuLevel.dimension().identifier() + ") - last seen entity; current position unknown");
        info("Copied historical entity coordinates.");
    }

    private void clearEntityState() {
        clearMotionReview();
        clearEffectCatalog();
        clearLinkExplorer();
        clearProjectileMonitor();
        clearGearCatalog();
        clearActivity();
        clearFrameCatalog();
        clearDropFinder();
        clearEntityGroups();
        clearRoster();
        clearWatch();
        clearFocus();
        clearRadar();
        lastSeenEntities.clear();
        lastSeenEdgeHints.clear();
        motionHistory.clear();
    }

    @Override
    public void onActivate() {
        clearEntityState();
        lastSeenLevel = mc.level;
    }

    @Override
    public void onDeactivate() {
        clearEntityState();
        overlay.clear();
        entityLabelCandidates.clear();
        lastSeenLevel = null;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        clearEntityState();
        overlay.clear();
        entityLabelCandidates.clear();
        lastSeenLevel = null;
    }

    @EventHandler
    private void onEntityAdded(EntityAddedEvent event) {
        if (event.entity != null && event.entity.level() == mc.level) {
            lastSeenEntities.remove(event.entity.getUUID());
            motionHistory.remove(event.entity.getUUID());
        }
    }

    @EventHandler
    private void onEntityDestroyed(EntityDestroyEvent event) {
        Entity entity = event.entity;
        if (entity != null && entity.level() == mc.level) {
            motionHistory.remove(entity.getUUID());
            if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) clearFocus();
        }
        if (!lastSeen.get() || entity == null || entity == mc.player || entity.level() != mc.level || !entities.get().contains(entity.getType())) return;
        if (lastSeenLevel != mc.level) {
            lastSeenEntities.clear();
            motionHistory.clear();
            lastSeenLevel = mc.level;
        }
        lastSeenEntities.putLast(entity.getUUID(), new LastSeen(entity.getType(), entity.getName().getString(), entity.getBoundingBox(), System.nanoTime()));
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        updateMotionReview();
        if (focus != null && focusedEntity() == null) clearFocus();
        refreshRadar();
        updateWatch();
        updateRoster();
        updateEntityGroups();
        updateDropFinder();
        updateActivity();
        updateFrameCatalog();
        updateProjectileMonitor();
        updateLivingCatalogs();
        updateLinkExplorer();
        if (lastSeenLevel != mc.level) {
            lastSeenEntities.clear();
            motionHistory.clear();
            lastSeenLevel = mc.level;
        }
        if (!lastSeen.get()) lastSeenEntities.clear();
        else if (lastSeenSeconds.get() > 0) {
            long cutoff = System.nanoTime() - lastSeenSeconds.get() * 1_000_000_000L;
            lastSeenEntities.values().removeIf(entry -> entry.seenAt() < cutoff);
        }
        if (!motionTrails.get() || mc.level == null || mc.player == null) {
            motionHistory.clear();
            return;
        }
        motionHistory.beginUpdate(System.nanoTime(), motionTrailSeconds.get() * 1_000_000_000L);
        motionSelection.clear();
        var camera = mc.gameRenderer.mainCamera().position();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (shouldSkip(entity) || entity.isRemoved()) continue;
            Color color = getColor(entity);
            if (color == null || color.a == 0) continue;
            UUID id = entity.getUUID();
            motionSelection.offer(id, entity, entity.distanceToSqr(camera), motionHistory.contains(id));
        }
        // Free stale slots before observing newcomers, including when the old set was full.
        motionHistory.retain(motionSelection.ids());
        for (var selection : motionSelection.entries()) {
            Entity entity = selection.value();
            var target = entity.getPositionCodec().getBase();
            motionHistory.observe(selection.id(), entity.getX(), entity.getY() + 0.08, entity.getZ(),
                target.x, target.y + 0.08, target.z, entity.isInterpolating());
        }
        motionHistory.endUpdate();
        motionSelection.clear();
    }

    public enum WatchKind { Players, Hostile, Living, All }
    enum WatchTransition { Arrived, Departed }

    /**
     * Every sample represents a loaded entity observed at one instant. Coordinates in
     * the journal are snapshots, not a prediction of its present or future position.
     */
    record WatchObservation(UUID uuid, int entityId, String name, String type, int x, int y, int z,
                            double distanceSquared, double heightDifference) {
        boolean valid() {
            return uuid != null && name != null && type != null && Double.isFinite(distanceSquared)
                && distanceSquared >= 0 && Double.isFinite(heightDifference);
        }
    }

    record WatchEvent(WatchTransition transition, WatchObservation observation, long tick) {}

    record WatchConfig(WatchKind kind, boolean selectedOnly, boolean ignoreFriends, int selectedHash, int radius,
                       int buffer, int vertical, boolean reportExisting, boolean departures) {}

    static final class WatchTrack {
        WatchObservation last;
        long generation;

        WatchTrack(WatchObservation observation, long generation) {
            last = observation;
            this.generation = generation;
        }
    }

    /**
     * Stateful proximity transitions over snapshots supplied by the client thread.
     * Missing entities are forgotten silently: chunk unload, despawn, a filter change
     * and crossing a boundary are not interchangeable observations.
     */
    static final class WatchTracker {
        static final int MAX_TRACKED = 256;
        private final java.util.Map<UUID, WatchTrack> tracked = new java.util.HashMap<>();
        private final Set<UUID> removedDuringSample = new java.util.HashSet<>();
        private final java.util.ArrayDeque<WatchEvent> history = new java.util.ArrayDeque<>();
        private long generation;
        private boolean primed;
        private boolean reportExisting;
        private boolean departures;
        private int radius;
        private int buffer;
        private int vertical;
        private int historyLimit;
        private long tick;
        private int arrivals;
        private int overflow;

        void begin(int radius, int buffer, int vertical, boolean reportExisting, boolean departures,
                   int historyLimit, long tick) {
            this.radius = Math.max(1, radius);
            this.buffer = Math.max(0, buffer);
            this.vertical = Math.max(0, vertical);
            this.reportExisting = reportExisting;
            this.departures = departures;
            this.historyLimit = Math.clamp(historyLimit, 1, 128);
            this.tick = tick;
            generation++;
            removedDuringSample.clear();
            arrivals = 0;
            overflow = 0;
            trimHistory();
        }

        void observe(WatchObservation observation) {
            if (observation == null || !observation.valid() || removedDuringSample.contains(observation.uuid())) return;
            WatchTrack existing = tracked.get(observation.uuid());
            if (existing != null) {
                if (existing.generation == generation) return;
                // A new runtime ID can indicate an unload/reload between samples.
                // Rebaseline it without inferring a crossing from the old instance.
                if (existing.last.entityId() != observation.entityId()) {
                    if (inside(observation, radius, vertical)) {
                        existing.generation = generation;
                        existing.last = observation;
                    } else {
                        tracked.remove(observation.uuid());
                        removedDuringSample.add(observation.uuid());
                    }
                    return;
                }
                existing.generation = generation;
                existing.last = observation;
                if (!inside(observation, radius + buffer, expandedHeight())) {
                    tracked.remove(observation.uuid());
                    removedDuringSample.add(observation.uuid());
                    if (departures) record(WatchTransition.Departed, observation);
                }
                return;
            }
            if (!inside(observation, radius, vertical)) return;
            if (tracked.size() >= MAX_TRACKED) {
                overflow++;
                return;
            }
            tracked.put(observation.uuid(), new WatchTrack(observation, generation));
            if (primed || reportExisting) {
                record(WatchTransition.Arrived, observation);
                arrivals++;
            }
        }

        void end() {
            tracked.values().removeIf(track -> track.generation != generation);
            primed = true;
        }

        private int expandedHeight() {
            return vertical == 0 ? 0 : vertical + buffer;
        }

        private static boolean inside(WatchObservation observation, int radius, int height) {
            return withinDistance(observation.distanceSquared(), radius)
                && (height == 0 || Math.abs(observation.heightDifference()) <= height);
        }

        private void record(WatchTransition transition, WatchObservation observation) {
            history.addLast(new WatchEvent(transition, observation, tick));
            trimHistory();
        }

        private void trimHistory() {
            while (history.size() > historyLimit) history.removeFirst();
        }

        void clear() {
            tracked.clear();
            removedDuringSample.clear();
            history.clear();
            generation = 0;
            primed = false;
            arrivals = 0;
            overflow = 0;
        }

        void clearHistory() {
            history.clear();
        }

        void forget(UUID uuid) {
            tracked.remove(uuid);
        }

        boolean needsObservation(UUID uuid, double distanceSquared, double heightDifference) {
            return tracked.containsKey(uuid) || (withinDistance(distanceSquared, radius)
                && (vertical == 0 || Math.abs(heightDifference) <= vertical));
        }

        int count() {
            return tracked.size();
        }

        int arrivals() {
            return arrivals;
        }

        int overflow() {
            return overflow;
        }

        int historySize() {
            return history.size();
        }

        WatchEvent latest() {
            return history.peekLast();
        }

        List<WatchEvent> recent() {
            return new ArrayList<>(history.reversed());
        }
    }

    private final WatchTracker watcher = new WatchTracker();
    private ClientLevel watchLevel;
    private WatchConfig watchConfig;
    private int watchTicksUntilScan;
    private long watchTick;
    private long watchLastAlertTick = Long.MIN_VALUE;
    private boolean watchNotified;

    private void clearWatch() {
        watcher.clear();
        watchLevel = null;
        watchConfig = null;
        watchTicksUntilScan = 0;
        watchTick = 0;
        watchNotified = false;
        watchLastAlertTick = Long.MIN_VALUE;
    }

    private WatchConfig currentWatchConfig() {
        return new WatchConfig(watchKind.get(), watchSelected.get(), watchIgnoreFriends.get(),
            watchSelected.get() ? entities.get().hashCode() : 0, watchRadius.get(), watchBuffer.get(),
            watchVertical.get(), watchInitial.get(), watchDepartures.get());
    }

    private void updateWatch() {
        if (!watchEnabled.get() || mc.level == null || mc.player == null) {
            if (watchLevel != null) clearWatch();
            return;
        }

        WatchConfig config = currentWatchConfig();
        if (watchLevel != mc.level || !config.equals(watchConfig)) {
            clearWatch();
            watchLevel = mc.level;
            watchConfig = config;
        }

        watchTick++;
        if (--watchTicksUntilScan > 0) return;
        watchTicksUntilScan = Math.max(1, watchInterval.get());
        watcher.begin(config.radius(), config.buffer(), config.vertical(), config.reportExisting(),
            config.departures(), watchHistorySize.get(), watchTick);
        Vec3 origin = mc.player.position();
        for (Entity entity : watchLevel.entitiesForRendering()) {
            if (!watchEligible(entity, config)) continue;
            double dx = entity.getX() - origin.x;
            double dy = entity.getY() - origin.y;
            double dz = entity.getZ() - origin.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (!Double.isFinite(distance) || !Double.isFinite(dy)
                || !watcher.needsObservation(entity.getUUID(), distance, dy)) continue;
            BlockPos pos = entity.blockPosition();
            var type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            watcher.observe(new WatchObservation(entity.getUUID(), entity.getId(),
                watchSafeText(entity.getName().getString()),
                type == null ? "entity" : watchSafeText(type.getPath().replace('_', ' ')),
                pos.getX(), pos.getY(), pos.getZ(), distance, dy));
        }
        watcher.end();
        notifyWatchArrivals();
    }

    private boolean watchEligible(Entity entity, WatchConfig config) {
        if (!isInspectable(entity)) return false;
        if (config.selectedOnly() && !entities.get().contains(entity.getType())) return false;
        if (config.ignoreFriends() && entity instanceof Player player && Friends.get().isFriend(player)) return false;
        return switch (config.kind()) {
            case Players -> entity instanceof Player;
            case Hostile -> entity.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER;
            case Living -> entity instanceof LivingEntity;
            case All -> true;
        };
    }

    static String watchSafeText(String value) {
        if (value == null || value.isBlank()) return "Unknown";
        StringBuilder result = new StringBuilder(Math.min(value.length(), 96));
        value.codePoints().limit(96).forEach(codePoint -> {
            if (Character.isISOControl(codePoint)) result.append(' ');
            else result.appendCodePoint(codePoint);
        });
        return result.toString();
    }

    private void notifyWatchArrivals() {
        int arrivals = watcher.arrivals();
        if (arrivals == 0 || (!watchChat.get() && !watchSound.get())) return;
        if (watchNotified && watchTick - watchLastAlertTick < watchCooldown.get() * 20L) return;
        watchNotified = true;
        watchLastAlertTick = watchTick;
        if (watchChat.get()) {
            info("%d watched %s entered range. Open Proximity Events for details.",
                arrivals, arrivals == 1 ? "entity" : "entities");
        }
        if (watchSound.get()) {
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME, 0.8f, 0.65f));
        }
    }

    private static final class WatchMenu {
        int page;
    }

    private void addWatchBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Proximity Events (observed positions)"));
        WTable table = list.add(theme.table()).widget();
        WatchMenu menu = new WatchMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillWatchBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillWatchBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh events")).widget().action = () -> fillWatchBrowser(theme, table, menu);
        controls.add(theme.button("Clear events")).widget().action = () -> {
            watcher.clearHistory();
            menu.page = 0;
            fillWatchBrowser(theme, table, menu);
        };
        fillWatchBrowser(theme, table, menu);
    }

    private void fillWatchBrowser(GuiTheme theme, WTable table, WatchMenu menu) {
        table.clear();
        if (!isActive() || !watchEnabled.get() || watchLevel != mc.level || mc.player == null) {
            table.add(theme.label("Enable Proximity Watch while in a world."));
            return;
        }
        ClientLevel level = watchLevel;
        List<WatchEvent> events = watcher.recent();
        int size = watchPageSize.get();
        int pages = Math.max(1, (events.size() + size - 1) / size);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(watcher.count() + " currently within the watch · " + events.size()
            + " events · page " + (menu.page + 1) + "/" + pages));
        table.row();
        if (watcher.overflow() > 0) {
            table.add(theme.label("Watch capacity reached; some nearby entities were omitted."));
            table.row();
        }
        if (events.isEmpty()) {
            table.add(theme.label("No recorded transitions. The first scan can be used as a quiet baseline."));
            return;
        }
        int start = menu.page * size;
        int end = Math.min(events.size(), start + size);
        for (int i = start; i < end; i++) addWatchRow(theme, table, level, events.get(i));
    }

    private void addWatchRow(GuiTheme theme, WTable table, ClientLevel level, WatchEvent event) {
        WatchObservation observation = event.observation();
        table.add(theme.label(event.transition() + " · " + observation.name() + " · " + observation.type()));
        table.row();
        String age = watchAge(watchTick, event.tick());
        String position = observation.x() + ", " + observation.y() + ", " + observation.z();
        table.add(theme.label(age + " · observed at " + position + " · " + distanceText(observation.distanceSquared())));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Copy observation")).widget().action = () -> copyWatchObservation(level, event);
        actions.add(theme.button("Pin if loaded")).widget().action = () -> pinWatchObservation(level, event);
        if (rosterEnabled.get()) {
            actions.add(theme.button("Track if loaded")).widget().action = () -> trackWatchObservation(level, event);
        }
        table.row();
    }

    private boolean currentWatchWorld(ClientLevel level) {
        return isActive() && watchEnabled.get() && level != null && level == mc.level && level == watchLevel;
    }

    private void copyWatchObservation(ClientLevel level, WatchEvent event) {
        if (!currentWatchWorld(level)) {
            warning("The watch belongs to a different world. Refresh the list.");
            return;
        }
        WatchObservation observation = event.observation();
        mc.keyboardHandler.setClipboard("X " + observation.x() + " Y " + observation.y() + " Z " + observation.z()
            + " (" + level.dimension().identifier() + ") - observed " + event.transition().name().toLowerCase(Locale.ROOT)
            + "; position may have changed");
        info("Copied the observed coordinates.");
    }

    private void pinWatchObservation(ClientLevel level, WatchEvent event) {
        if (!currentWatchWorld(level)) {
            warning("The watch belongs to a different world. Refresh the list.");
            return;
        }
        WatchObservation observation = event.observation();
        Entity entity = level.getEntity(observation.entityId());
        if (!isInspectable(entity) || !observation.uuid().equals(entity.getUUID())) {
            warning("That entity is no longer loaded.");
            return;
        }
        toggleFocus(entity);
    }

    private void trackWatchObservation(ClientLevel level, WatchEvent event) {
        if (!currentWatchWorld(level) || !rosterEnabled.get()) {
            warning("The watch belongs to a different world. Refresh the list.");
            return;
        }
        WatchObservation observation = event.observation();
        Entity entity = level.getEntity(observation.entityId());
        if (!isInspectable(entity) || !observation.uuid().equals(entity.getUUID())) {
            warning("That entity is no longer loaded.");
            return;
        }
        if (rosterLevel == level && rosterEntries.containsKey(observation.uuid())) {
            info("That entity is already in the roster.");
            return;
        }
        toggleRosterEntity(entity);
    }

    static String watchAge(long now, long then) {
        long ticks = Math.max(0, now - then);
        long seconds = ticks / 20;
        if (seconds < 60) return seconds + "s ago";
        if (seconds < 3600) return (seconds / 60) + "m ago";
        return (seconds / 3600) + "h ago";
    }

    private HudPanel watchPanel(Render2DEvent event, HudPanel radarPanel, HudPanel focusPanel) {
        if (!watchEnabled.get() || !watchPanel.get() || watchLevel != mc.level || !showUtilityHud()) return null;
        int width = Math.min(190, event.screenWidth - 2 * PANEL_MARGIN);
        if (width < 84) return null;
        int height = watcher.latest() == null ? 24 : 34;
        HudPanel panel = new HudPanel(PANEL_MARGIN, PANEL_MARGIN, width, height);
        if (panel.intersects(radarPanel)) panel = new HudPanel(panel.x(), radarPanel.bottom() + PANEL_MARGIN, width, height);
        if (panel.intersects(focusPanel)) panel = new HudPanel(panel.x(), focusPanel.bottom() + PANEL_MARGIN, width, height);
        return panel.bottom() <= event.screenHeight - 42 ? panel : null;
    }

    private void drawWatchPanel(Render2DEvent event, HudPanel panel) {
        int accent = 0xFFE6C575;
        drawPanel(event, panel, accent);
        int x = panel.x() + 6;
        int width = panel.width() - 12;
        drawHudText(event, "WATCH · " + watcher.count() + " nearby" + (watcher.overflow() > 0 ? " +" : ""),
            x, panel.y() + 5, width, accent);
        WatchEvent latest = watcher.latest();
        if (latest == null) {
            drawHudText(event, "No recorded events", x, panel.y() + 15, width, PANEL_MUTED);
        } else {
            drawHudText(event, latest.transition() + " · " + latest.observation().name(), x, panel.y() + 15, width, PANEL_FG);
            drawHudText(event, watchAge(watchTick, latest.tick()) + " · "
                + distanceText(latest.observation().distanceSquared()) + " when observed",
                x, panel.y() + 25, width, PANEL_MUTED);
        }
    }


    public enum RosterOrder { Nearest, Name, Recent }

    /**
     * A roster stores identities and observations, never live entity references.
     * The world identity is held separately so a UUID from another dimension or
     * server cannot be mistaken for the same observation.
     */
    static final class RosterEntry {
        final UUID uuid;
        int entityId;
        String name;
        String type;
        double x;
        double y;
        double z;
        double topY;
        float health = Float.NaN;
        float maximumHealth = Float.NaN;
        double speed = Double.NaN;
        long observedTick;
        boolean observed;
        boolean loaded;
        boolean seenThisSample;

        RosterEntry(UUID uuid) {
            this.uuid = uuid;
        }

        void sample(int entityId, String name, String type, double x, double y, double z, double topY,
                    float health, float maximumHealth, long tick) {
            if (!validRosterPosition(x, y, z, topY)) return;
            speed = rosterSampleSpeed(observed && loaded && this.entityId == entityId, this.x, this.y, this.z, observedTick, x, y, z, tick);
            this.entityId = entityId;
            this.name = watchSafeText(name);
            this.type = watchSafeText(type);
            this.x = x;
            this.y = y;
            this.z = z;
            this.topY = topY;
            this.health = health;
            this.maximumHealth = maximumHealth;
            observedTick = tick;
            observed = true;
            loaded = true;
            seenThisSample = true;
        }

        void missing() {
            loaded = false;
            speed = Double.NaN;
        }
    }

    /**
     * Speed is deliberately a measurement between samples, not a prediction.
     * Large movements and long gaps are discarded as possible corrections or
     * teleports so they do not create misleading readings.
     */
    static double rosterSampleSpeed(boolean previousUsable, double px, double py, double pz, long previousTick,
                                    double x, double y, double z, long tick) {
        long elapsed = tick - previousTick;
        if (!previousUsable || elapsed <= 0 || elapsed > 40) return Double.NaN;
        double dx = x - px;
        double dy = y - py;
        double dz = z - pz;
        double squared = dx * dx + dy * dy + dz * dz;
        if (!Double.isFinite(squared) || squared > 64) return Double.NaN;
        return Math.sqrt(squared) * 20.0 / elapsed;
    }

    static boolean validRosterPosition(double x, double y, double z, double topY) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
            && Double.isFinite(topY) && topY >= y;
    }

    static boolean rosterExpired(long now, long lastObserved, int seconds) {
        if (seconds <= 0) return false;
        long age = Math.max(0, now - lastObserved);
        return age >= seconds * 20L;
    }

    private static final int ROSTER_MAX_ENTRIES = 32;
    private final LinkedHashMap<UUID, RosterEntry> rosterEntries = new LinkedHashMap<>();
    private ClientLevel rosterLevel;
    private long rosterTick;
    private int rosterTicksUntilSample;
    private record RosterEdge(double x, double y, double dx, double dy, boolean historical) {}
    private final List<RosterEdge> rosterEdgeHints = new ArrayList<>();
    private final WorldMarkerLabelLayout rosterLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch rosterLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d rosterLabelPosition = new Vector3d();
    private final Vector3d rosterScreenPosition = new Vector3d();
    private final Vector2d rosterEdgeAnchor = new Vector2d();
    private final Vector2d rosterEdgeDirection = new Vector2d();

    private void clearRoster() {
        rosterEntries.clear();
        rosterEdgeHints.clear();
        rosterLevel = null;
        rosterTick = 0;
        rosterTicksUntilSample = 0;
    }

    private boolean rosterAvailable() {
        return isActive() && rosterEnabled.get() && mc.level != null && mc.player != null && rosterLevel == mc.level;
    }

    private void updateRoster() {
        if (!rosterEnabled.get() || mc.level == null || mc.player == null) {
            if (rosterLevel != null) clearRoster();
            return;
        }
        if (rosterLevel != mc.level) {
            clearRoster();
            rosterLevel = mc.level;
        }
        rosterTick++;
        if (rosterEntries.isEmpty()) return;
        if (--rosterTicksUntilSample > 0) return;
        rosterTicksUntilSample = Math.max(1, rosterSampleTicks.get());

        boolean needsSearch = false;
        for (RosterEntry entry : rosterEntries.values()) {
            entry.seenThisSample = false;
            Entity entity = resolveRosterEntity(entry);
            if (entity == null) needsSearch = true;
            else sampleRosterEntry(entry, entity);
        }
        if (needsSearch) {
            // Only search the loaded entity list when an ID disappeared or changed.
            for (Entity entity : rosterLevel.entitiesForRendering()) {
                RosterEntry entry = rosterEntries.get(entity.getUUID());
                if (entry != null && !entry.seenThisSample && isInspectable(entity)) sampleRosterEntry(entry, entity);
            }
        }

        int seconds = rosterRememberSeconds.get();
        var iterator = rosterEntries.values().iterator();
        while (iterator.hasNext()) {
            RosterEntry entry = iterator.next();
            if (entry.seenThisSample) continue;
            entry.missing();
            if (rosterExpired(rosterTick, entry.observedTick, seconds)) iterator.remove();
        }
    }

    private Entity resolveRosterEntity(RosterEntry entry) {
        if (rosterLevel == null || rosterLevel != mc.level || entry == null) return null;
        Entity entity = rosterLevel.getEntity(entry.entityId);
        return isInspectable(entity) && entry.uuid.equals(entity.getUUID()) ? entity : null;
    }

    private void sampleRosterEntry(RosterEntry entry, Entity entity) {
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        LivingEntity living = entity instanceof LivingEntity value ? value : null;
        entry.sample(entity.getId(), entity.getName().getString(),
            key == null ? "entity" : key.getPath().replace('_', ' '),
            entity.getX(), entity.getY(), entity.getZ(), entity.getBoundingBox().maxY,
            living == null ? Float.NaN : living.getHealth(),
            living == null ? Float.NaN : living.getMaxHealth(), rosterTick);
    }

    private void toggleRosterEntity(Entity entity) {
        if (!rosterEnabled.get() || !isInspectable(entity) || mc.level == null || mc.player == null) return;
        if (rosterLevel != mc.level) {
            clearRoster();
            rosterLevel = mc.level;
        }
        UUID id = entity.getUUID();
        if (rosterEntries.remove(id) != null) {
            info("Removed %s from the entity roster.", watchSafeText(entity.getName().getString()));
            return;
        }
        if (rosterEntries.size() >= Math.min(ROSTER_MAX_ENTRIES, rosterCapacity.get())) {
            warning("Entity roster is full. Remove an entry before adding another.");
            return;
        }
        RosterEntry entry = new RosterEntry(id);
        sampleRosterEntry(entry, entity);
        if (!entry.observed) {
            warning("This entity has no valid position to track.");
            return;
        }
        rosterEntries.put(id, entry);
        rosterTicksUntilSample = 0;
        info("Added %s to the entity roster.", entry.name);
    }

    @EventHandler
    private void onRosterKey(KeyInputEvent event) {
        if (event.action == KeyAction.Press && rosterAimedKey.get().matches(event.input)) toggleAimedRosterEntity();
    }

    @EventHandler
    private void onRosterMouse(MouseClickEvent event) {
        if (event.action == KeyAction.Press && rosterAimedKey.get().matches(event.input)) toggleAimedRosterEntity();
    }

    private void toggleAimedRosterEntity() {
        if (!rosterEnabled.get() || mc.gui.screen() != null || mc.gui.hud.isHidden()
            || mc.level == null || mc.player == null) return;
        if (mc.hitResult instanceof EntityHitResult hit) toggleRosterEntity(hit.getEntity());
    }

    private record RosterView(RosterEntry entry, boolean live, double distanceSquared, long ageTicks) {}

    private List<RosterView> rosterViews(Vec3 origin) {
        List<RosterView> views = new ArrayList<>(rosterEntries.size());
        for (RosterEntry entry : rosterEntries.values()) {
            if (!entry.observed) continue;
            Entity current = resolveRosterEntity(entry);
            double x = current == null ? entry.x : current.getX();
            double y = current == null ? entry.y : current.getY();
            double z = current == null ? entry.z : current.getZ();
            double dx = x - origin.x;
            double dy = y - origin.y;
            double dz = z - origin.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (!Double.isFinite(distance)) continue;
            views.add(new RosterView(entry, current != null, distance, Math.max(0, rosterTick - entry.observedTick)));
        }
        Comparator<RosterView> tie = Comparator.comparing(view -> view.entry().uuid);
        views.sort(switch (rosterOrder.get()) {
            case Nearest -> Comparator.comparingDouble(RosterView::distanceSquared).thenComparing(tie);
            case Name -> Comparator.comparing((RosterView view) -> view.entry().name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(tie);
            case Recent -> Comparator.comparingLong(RosterView::ageTicks).thenComparing(tie);
        });
        return views;
    }

    private static String rosterStatus(RosterView view) {
        return view.live() ? "Loaded" : "Last observed " + rosterAge(view.ageTicks()) + " ago";
    }

    static String rosterAge(long ticks) {
        long seconds = Math.max(0, ticks) / 20;
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return seconds / 60 + "m";
        return seconds / 3600 + "h";
    }

    static String rosterSpeedText(double speed) {
        if (!Double.isFinite(speed) || speed < 0) return "speed unavailable";
        return String.format(Locale.ROOT, "%.1f blocks/s", speed);
    }

    private String rosterDetails(RosterView view) {
        RosterEntry entry = view.entry();
        StringBuilder text = new StringBuilder(rosterStatus(view));
        text.append(" · ").append(entry.type);
        if (rosterHealth.get() && Float.isFinite(entry.health) && Float.isFinite(entry.maximumHealth)
            && entry.maximumHealth > 0) {
            text.append(" · ").append(Math.round(entry.health)).append("/").append(Math.round(entry.maximumHealth)).append(" HP");
            if (!view.live()) text.append(" at observation");
        }
        if (rosterSpeed.get() && view.live()) text.append(" · ").append(rosterSpeedText(entry.speed));
        return text.toString();
    }

    private static final class RosterMenu {
        int page;
    }

    private void addRosterBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Entity Roster"));
        WTable table = list.add(theme.table()).widget();
        RosterMenu menu = new RosterMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillRosterBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillRosterBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh roster")).widget().action = () -> fillRosterBrowser(theme, table, menu);
        controls.add(theme.button("Add focus")).widget().action = () -> {
            Entity entity = focusedEntity();
            if (entity == null) warning("Pin an entity before adding it to the roster.");
            else if (rosterEntries.containsKey(entity.getUUID())) info("The pinned entity is already in the roster.");
            else toggleRosterEntity(entity);
            fillRosterBrowser(theme, table, menu);
        };
        controls.add(theme.button("Clear roster")).widget().action = () -> {
            rosterEntries.clear();
            menu.page = 0;
            fillRosterBrowser(theme, table, menu);
        };
        fillRosterBrowser(theme, table, menu);
    }

    private void fillRosterBrowser(GuiTheme theme, WTable table, RosterMenu menu) {
        table.clear();
        if (!rosterAvailable()) {
            table.add(theme.label("Enable the entity roster in a world."));
            return;
        }
        ClientLevel level = rosterLevel;
        List<RosterView> rows = rosterViews(mc.player.position());
        int size = rosterPageSize.get();
        int pages = Math.max(1, (rows.size() + size - 1) / size);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(rows.size() + " tracked · page " + (menu.page + 1) + "/" + pages));
        table.row();
        if (rows.isEmpty()) {
            table.add(theme.label("Use Add focus, the live browser, or the roster key to track an entity."));
            return;
        }
        int start = menu.page * size;
        int end = Math.min(rows.size(), start + size);
        for (int i = start; i < end; i++) addRosterRow(theme, table, menu, level, rows.get(i));
    }

    private void addRosterRow(GuiTheme theme, WTable table, RosterMenu menu, ClientLevel level, RosterView view) {
        RosterEntry entry = view.entry();
        table.add(theme.label(entry.name + " · " + distanceText(view.distanceSquared())));
        table.row();
        table.add(theme.label(rosterDetails(view)));
        table.row();
        table.add(theme.label(rosterCoordinates(entry, view.live()) + " · " + rosterStatus(view)));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus")).widget().action = () -> {
            focusRosterEntry(level, entry);
            fillRosterBrowser(theme, table, menu);
        };
        actions.add(theme.button("Copy XYZ")).widget().action = () -> copyRosterEntry(level, entry);
        actions.add(theme.button("Save waypoint")).widget().action = () -> saveRosterWaypoint(level, entry);
        actions.add(theme.button("Remove")).widget().action = () -> {
            if (currentRosterEntry(level, entry)) rosterEntries.remove(entry.uuid);
            else warning("That roster entry changed. Refresh the list.");
            fillRosterBrowser(theme, table, menu);
        };
        table.row();
    }

    private boolean currentRosterEntry(ClientLevel level, RosterEntry entry) {
        return rosterAvailable() && level == rosterLevel && entry != null && rosterEntries.get(entry.uuid) == entry;
    }

    private void focusRosterEntry(ClientLevel level, RosterEntry entry) {
        if (!currentRosterEntry(level, entry)) {
            warning("That roster entry changed. Refresh the list.");
            return;
        }
        Entity entity = resolveRosterEntity(entry);
        if (entity == null) {
            warning("That entity is no longer loaded.");
            return;
        }
        if (focus != null && focus.level() == level && focus.uuid().equals(entry.uuid)) {
            info("That entity is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private static BlockPos rosterPosition(RosterEntry entry, Entity entity) {
        return entity == null ? BlockPos.containing(entry.x, entry.y, entry.z) : entity.blockPosition();
    }

    private String rosterCoordinates(RosterEntry entry, boolean live) {
        Entity entity = live ? resolveRosterEntity(entry) : null;
        BlockPos pos = rosterPosition(entry, entity);
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private void copyRosterEntry(ClientLevel level, RosterEntry entry) {
        if (!currentRosterEntry(level, entry)) {
            warning("That roster entry changed. Refresh the list.");
            return;
        }
        Entity entity = resolveRosterEntity(entry);
        BlockPos pos = rosterPosition(entry, entity);
        String state = entity == null ? "last observed; current position unknown" : "current observed position";
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ") - " + state);
        info("Copied roster coordinates.");
    }

    private void saveRosterWaypoint(ClientLevel level, RosterEntry entry) {
        if (!currentRosterEntry(level, entry)) {
            warning("That roster entry changed. Refresh the list.");
            return;
        }
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        Entity entity = resolveRosterEntity(entry);
        BlockPos pos = rosterPosition(entry, entity);
        String name = entity == null ? "Roster last observed" : "Roster observation";
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals(name)) {
                info("This roster position is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved an observed position at %s.", pos.toShortString());
    }

    private String rosterMarkerText(RosterView view) {
        RosterEntry entry = view.entry();
        String prefix = view.live() ? "" : "Last observed · ";
        String text = prefix + entry.name + " · " + distanceText(view.distanceSquared());
        if (!view.live()) return text + " · " + rosterAge(view.ageTicks()) + " ago";
        if (rosterHealth.get() && Float.isFinite(entry.health) && Float.isFinite(entry.maximumHealth)
            && entry.maximumHealth > 0) {
            text += " · " + Math.round(entry.health) + "/" + Math.round(entry.maximumHealth) + " HP";
        }
        if (rosterSpeed.get() && Double.isFinite(entry.speed)) text += " · " + rosterSpeedText(entry.speed);
        return text;
    }

    @EventHandler
    private void onRosterMarkers(Render2DEvent event) {
        if (!rosterAvailable() || !rosterMarkers.get() || !showUtilityHud() || rosterEntries.isEmpty()) return;
        rosterEdgeHints.clear();
        rosterLabelLayout.clear();
        WorldMarkerHudSpace.reserve(rosterLabelLayout, event.graphics);
        reserveUtilityHud(rosterLabelLayout, event);
        List<RosterView> views = rosterViews(mc.player.position());
        HotbarBounds hotbar = rosterEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int eligible = 0;

        rosterLabelBatch.begin(event.graphics);
        for (RosterView view : views) {
            if (eligible >= rosterMarkerLimit.get()) break;
            RosterEntry entry = view.entry();
            Entity entity = resolveRosterEntity(entry);
            if (entity == null && !rosterHistorical.get()) continue;
            if (entity != null && entity == mc.getCameraEntity()) continue;
            double x = entity == null ? entry.x : Mth.lerp(event.tickDelta, entity.xOld, entity.getX());
            double y = entity == null ? entry.topY : Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) + entity.getBbHeight();
            double z = entity == null ? entry.z : Mth.lerp(event.tickDelta, entity.zOld, entity.getZ());
            boolean projected = NametagUtils.projectHudPoint(x, y + 0.3, z, rosterScreenPosition);
            boolean edge = rosterEdges.get() && NametagUtils.to2DPointEdge(projected, rosterScreenPosition,
                x, y + 0.3, z, 12, rosterEdgeAnchor, rosterEdgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(rosterEdgeAnchor, rosterEdgeDirection);
                rosterEdgeHints.add(new RosterEdge(rosterEdgeAnchor.x, rosterEdgeAnchor.y,
                    rosterEdgeDirection.x, rosterEdgeDirection.y, entity == null));
                rosterLabelPosition.set((rosterEdgeAnchor.x - rosterEdgeDirection.x * 16) * scale,
                    (rosterEdgeAnchor.y - rosterEdgeDirection.y * 16) * scale, 0);
            } else {
                if (!projected) continue;
                rosterLabelPosition.set(x, y + 0.3, z);
            }
            Color color = entity == null ? rosterHistoricalColor.get() : rosterLiveColor.get();
            rosterLabelBatch.add(rosterLabelPosition, rosterMarkerText(view), color, rosterLabelLayout, edge);
            eligible++;
        }
        rosterLabelBatch.end(event.graphics);

        if (rosterEdgeHints.isEmpty()) return;
        // Each arrow corresponds to a marker selected in the same iteration.
        Renderer2D.COLOR.begin();
        for (RosterEdge hint : rosterEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(),
                hint.historical() ? rosterHistoricalColor.get() : rosterLiveColor.get());
        }
        Renderer2D.COLOR.render();
    }

    public enum GroupOrder { Nearest, Largest }

    record GroupPoint(UUID uuid, int entityId, String name, double x, double y, double z,
                      double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                      boolean player, boolean hostile, double distanceSquared) {
        boolean valid() {
            return uuid != null && name != null && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
                && Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ)
                && minX <= maxX && minY <= maxY && minZ <= maxZ
                && Double.isFinite(distanceSquared) && distanceSquared >= 0;
        }
    }

    record GroupCell(long x, long y, long z) {}

    record EntityGroup(List<GroupPoint> members, double x, double y, double z,
                       double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                       int players, int hostiles) {
        int size() {
            return members.size();
        }

        double distanceSquared(double x, double y, double z) {
            double dx = this.x - x;
            double dy = this.y - y;
            double dz = this.z - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /**
     * Connected components of observed points. A spatial index limits comparisons
     * to neighboring cells; exact three-dimensional distance decides each link.
     * The caller caps the input, so dense single-cell cases remain bounded.
     */
    static final class EntityGroupBuilder {
        static final int MAX_POINTS = 256;
        private final List<GroupPoint> points = new ArrayList<>();
        private final java.util.Map<GroupCell, List<Integer>> cells = new java.util.HashMap<>();
        private final java.util.Set<UUID> ids = new java.util.HashSet<>();
        private final int[] parents = new int[MAX_POINTS];
        private final int[] ranks = new int[MAX_POINTS];
        private final int link;
        private final double linkSquared;

        EntityGroupBuilder(int link) {
            this.link = Math.clamp(link, 1, 64);
            linkSquared = (double) this.link * this.link;
        }

        void add(GroupPoint point) {
            if (point == null || !point.valid() || points.size() >= MAX_POINTS || !ids.add(point.uuid())) return;
            int index = points.size();
            points.add(point);
            parents[index] = index;
            GroupCell cell = cell(point.x(), point.y(), point.z());
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        List<Integer> neighbors = cells.get(new GroupCell(cell.x() + dx, cell.y() + dy, cell.z() + dz));
                        if (neighbors == null) continue;
                        for (int neighbor : neighbors) {
                            if (linked(point, points.get(neighbor))) union(index, neighbor);
                        }
                    }
                }
            }
            cells.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(index);
        }

        private GroupCell cell(double x, double y, double z) {
            return new GroupCell((long) Math.floor(x / link), (long) Math.floor(y / link), (long) Math.floor(z / link));
        }

        private boolean linked(GroupPoint first, GroupPoint second) {
            double dx = first.x() - second.x();
            double dy = first.y() - second.y();
            double dz = first.z() - second.z();
            return dx * dx + dy * dy + dz * dz <= linkSquared;
        }

        private int root(int index) {
            while (parents[index] != index) {
                parents[index] = parents[parents[index]];
                index = parents[index];
            }
            return index;
        }

        private void union(int a, int b) {
            int first = root(a);
            int second = root(b);
            if (first == second) return;
            if (ranks[first] < ranks[second]) parents[first] = second;
            else {
                parents[second] = first;
                if (ranks[first] == ranks[second]) ranks[first]++;
            }
        }

        List<EntityGroup> finish(int minimum) {
            java.util.Map<Integer, List<GroupPoint>> components = new java.util.LinkedHashMap<>();
            for (int i = 0; i < points.size(); i++) {
                components.computeIfAbsent(root(i), ignored -> new ArrayList<>()).add(points.get(i));
            }
            List<EntityGroup> groups = new ArrayList<>();
            for (List<GroupPoint> members : components.values()) {
                if (members.size() >= Math.max(2, minimum)) groups.add(summarize(members));
            }
            return groups;
        }

        private static EntityGroup summarize(List<GroupPoint> members) {
            double x = 0, y = 0, z = 0;
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            int players = 0, hostiles = 0;
            for (GroupPoint point : members) {
                x += point.x();
                y += point.y();
                z += point.z();
                minX = Math.min(minX, point.minX());
                minY = Math.min(minY, point.minY());
                minZ = Math.min(minZ, point.minZ());
                maxX = Math.max(maxX, point.maxX());
                maxY = Math.max(maxY, point.maxY());
                maxZ = Math.max(maxZ, point.maxZ());
                if (point.player()) players++;
                if (point.hostile()) hostiles++;
            }
            int count = members.size();
            return new EntityGroup(List.copyOf(members), x / count, y / count, z / count,
                minX, minY, minZ, maxX, maxY, maxZ, players, hostiles);
        }
    }

    record GroupConfig(WatchKind kind, boolean selectedOnly, boolean ignoreFriends, int selectedHash,
                       int range, int link, int minimum, int sampleLimit) {}

    record GroupObservation(ClientLevel level, List<EntityGroup> groups, long tick,
                            int eligible, int sampled, GroupConfig config) {
        boolean truncated() {
            return eligible > sampled;
        }
    }

    private static final Comparator<GroupPoint> GROUP_NEAREST = Comparator.comparingDouble(GroupPoint::distanceSquared)
        .thenComparing(GroupPoint::uuid);
    private final PriorityQueue<GroupPoint> groupCandidates = new PriorityQueue<>(GROUP_NEAREST.reversed());
    private final WorldMarkerLabelLayout groupLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch groupLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final List<LastSeenEdge> groupEdgeHints = new ArrayList<>();
    private final Vector3d groupLabelPosition = new Vector3d();
    private final Vector3d groupProjection = new Vector3d();
    private final Vector2d groupEdgeAnchor = new Vector2d();
    private final Vector2d groupEdgeDirection = new Vector2d();
    private ClientLevel groupsLevel;
    private GroupObservation groupObservation;
    private long groupsTick;
    private int groupsTicksUntilSample;

    private void clearEntityGroups() {
        groupCandidates.clear();
        groupEdgeHints.clear();
        groupObservation = null;
        groupsLevel = null;
        groupsTick = 0;
        groupsTicksUntilSample = 0;
    }

    private GroupConfig currentGroupConfig() {
        return new GroupConfig(groupsKind.get(), groupsSelectedTypes.get(), groupsIgnoreFriends.get(),
            groupsSelectedTypes.get() ? entities.get().hashCode() : 0, groupsRange.get(), groupsLink.get(),
            groupsMinimum.get(), groupsSampleLimit.get());
    }

    private void updateEntityGroups() {
        if (!groupsEnabled.get() || mc.level == null || mc.player == null) {
            if (groupsLevel != null) clearEntityGroups();
            return;
        }
        if (groupsLevel != mc.level) {
            clearEntityGroups();
            groupsLevel = mc.level;
        }
        groupsTick++;
        GroupConfig config = currentGroupConfig();
        if (groupObservation != null && !groupObservation.config().equals(config)) groupsTicksUntilSample = 0;
        if (--groupsTicksUntilSample > 0) return;
        groupsTicksUntilSample = Math.max(1, groupsInterval.get());
        sampleEntityGroups(config);
    }

    private void sampleEntityGroups(GroupConfig config) {
        groupCandidates.clear();
        Vec3 origin = mc.player.position();
        int eligible = 0;
        int limit = Math.clamp(config.sampleLimit(), 1, EntityGroupBuilder.MAX_POINTS);
        for (Entity entity : groupsLevel.entitiesForRendering()) {
            if (!eligibleForGroup(entity, config)) continue;
            double distance = entity.distanceToSqr(origin);
            if (!withinDistance(distance, config.range())) continue;
            eligible++;
            UUID id = entity.getUUID();
            if (groupCandidates.size() >= limit) {
                GroupPoint last = groupCandidates.element();
                int cmp = Double.compare(distance, last.distanceSquared());
                if (cmp > 0 || cmp == 0 && id.compareTo(last.uuid()) >= 0) continue;
            }
            GroupPoint point = observeGroupPoint(entity, distance);
            if (!point.valid()) continue;
            if (groupCandidates.size() >= limit) groupCandidates.remove();
            groupCandidates.add(point);
        }
        List<GroupPoint> points = new ArrayList<>(groupCandidates);
        points.sort(GROUP_NEAREST);
        groupCandidates.clear();
        EntityGroupBuilder builder = new EntityGroupBuilder(config.link());
        for (GroupPoint point : points) builder.add(point);
        groupObservation = new GroupObservation(groupsLevel, List.copyOf(builder.finish(config.minimum())),
            groupsTick, eligible, points.size(), config);
    }

    private boolean eligibleForGroup(Entity entity, GroupConfig config) {
        if (!isInspectable(entity)) return false;
        if (config.selectedOnly() && !entities.get().contains(entity.getType())) return false;
        if (config.ignoreFriends() && entity instanceof Player player && Friends.get().isFriend(player)) return false;
        return switch (config.kind()) {
            case Players -> entity instanceof Player;
            case Hostile -> entity.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER;
            case Living -> entity instanceof LivingEntity;
            case All -> true;
        };
    }

    private static GroupPoint observeGroupPoint(Entity entity, double distanceSquared) {
        AABB box = entity.getBoundingBox();
        return new GroupPoint(entity.getUUID(), entity.getId(), watchSafeText(entity.getName().getString()),
            entity.getX(), entity.getY(), entity.getZ(), box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
            entity instanceof Player, entity.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER,
            distanceSquared);
    }

    private boolean groupSnapshotCurrent(GroupObservation snapshot) {
        return isActive() && groupsEnabled.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == groupsLevel
            && snapshot.config().equals(currentGroupConfig())
            && Math.max(0, groupsTick - snapshot.tick()) <= Math.max(40L, groupsInterval.get() * 2L);
    }

    private List<EntityGroup> orderedEntityGroups(GroupObservation snapshot, Vec3 origin) {
        List<EntityGroup> groups = new ArrayList<>(snapshot.groups());
        Comparator<EntityGroup> nearest = Comparator
            .comparingDouble((EntityGroup group) -> group.distanceSquared(origin.x, origin.y, origin.z))
            .thenComparing(group -> group.members().getFirst().uuid());
        groups.sort(groupsOrder.get() == GroupOrder.Largest
            ? Comparator.comparingInt(EntityGroup::size).reversed().thenComparing(nearest) : nearest);
        return groups;
    }

    private static String groupCounts(EntityGroup group) {
        StringBuilder text = new StringBuilder().append(group.size()).append(group.size() == 1 ? " entity" : " entities");
        if (group.players() > 0) text.append(" · ").append(group.players()).append(group.players() == 1 ? " player" : " players");
        if (group.hostiles() > 0) text.append(" · ").append(group.hostiles()).append(" hostile");
        return text.toString();
    }

    private String groupAge(GroupObservation snapshot) {
        return rosterAge(Math.max(0, groupsTick - snapshot.tick()));
    }

    private static final class GroupsMenu {
        int page;
    }

    private void addEntityGroupsBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Observed Entity Groups"));
        WTable table = list.add(theme.table()).widget();
        GroupsMenu menu = new GroupsMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillEntityGroupsBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillEntityGroupsBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh groups")).widget().action = () -> fillEntityGroupsBrowser(theme, table, menu);
        fillEntityGroupsBrowser(theme, table, menu);
    }

    private void fillEntityGroupsBrowser(GuiTheme theme, WTable table, GroupsMenu menu) {
        table.clear();
        GroupObservation snapshot = groupObservation;
        if (!groupSnapshotCurrent(snapshot)) {
            table.add(theme.label("Enable Entity Groups in a world and wait for a scan."));
            return;
        }
        List<EntityGroup> rows = orderedEntityGroups(snapshot, mc.player.position());
        int perPage = groupsPageSize.get();
        int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(rows.size() + " groups · " + snapshot.sampled() + "/" + snapshot.eligible()
            + " entities sampled · page " + (menu.page + 1) + "/" + pages));
        table.row();
        if (snapshot.truncated()) {
            table.add(theme.label("Sample limit reached; groups may be incomplete."));
            table.row();
        }
        if (rows.isEmpty()) {
            table.add(theme.label("No groups meet the current filters."));
            return;
        }
        int start = menu.page * perPage;
        int end = Math.min(rows.size(), start + perPage);
        for (int i = start; i < end; i++) addEntityGroupRow(theme, table, snapshot, rows.get(i));
    }

    private void addEntityGroupRow(GuiTheme theme, WTable table, GroupObservation snapshot, EntityGroup group) {
        table.add(theme.label(groupCounts(group) + " · " + groupDistanceText(group)));
        table.row();
        BlockPos pos = BlockPos.containing(group.x(), group.y(), group.z());
        table.add(theme.label("Observed " + groupAge(snapshot) + " ago · center " + pos.toShortString()));
        table.row();
        table.add(theme.label(groupMemberNames(group, 3)));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus nearest")).widget().action = () -> focusNearestGroupMember(snapshot, group);
        actions.add(theme.button("Copy center")).widget().action = () -> copyGroupCenter(snapshot, group);
        actions.add(theme.button("Save waypoint")).widget().action = () -> saveGroupWaypoint(snapshot, group);
        table.row();
    }

    private static String groupMemberNames(EntityGroup group, int maximum) {
        StringBuilder text = new StringBuilder("Observed: ");
        int count = Math.min(group.size(), Math.max(0, maximum));
        for (int i = 0; i < count; i++) {
            if (i > 0) text.append(", ");
            text.append(group.members().get(i).name());
        }
        if (group.size() > count) text.append(" +").append(group.size() - count);
        return text.toString();
    }

    private String groupDistanceText(EntityGroup group) {
        Vec3 position = mc.player.position();
        return distanceText(group.distanceSquared(position.x, position.y, position.z));
    }

    private void focusNearestGroupMember(GroupObservation snapshot, EntityGroup group) {
        if (!groupSnapshotCurrent(snapshot)) {
            warning("The group observation expired. Refresh the list.");
            return;
        }
        Entity closest = null;
        double best = Double.POSITIVE_INFINITY;
        for (GroupPoint point : group.members()) {
            Entity entity = snapshot.level().getEntity(point.entityId());
            if (!isInspectable(entity) || !point.uuid().equals(entity.getUUID())) continue;
            double distance = entity.distanceToSqr(mc.player.position());
            if (distance < best) {
                best = distance;
                closest = entity;
            }
        }
        if (closest == null) {
            warning("No members of this group are currently loaded.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(closest.getUUID())) {
            info("The nearest member is already focused.");
            return;
        }
        toggleFocus(closest);
    }

    private void copyGroupCenter(GroupObservation snapshot, EntityGroup group) {
        if (!groupSnapshotCurrent(snapshot)) {
            warning("The group observation expired. Refresh the list.");
            return;
        }
        BlockPos pos = BlockPos.containing(group.x(), group.y(), group.z());
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + snapshot.level().dimension().identifier() + ") - observed entity group center; members can move");
        info("Copied the observed group center.");
    }

    private void saveGroupWaypoint(GroupObservation snapshot, EntityGroup group) {
        if (!groupSnapshotCurrent(snapshot)) {
            warning("The group observation expired. Refresh the list.");
            return;
        }
        ClientLevel level = snapshot.level();
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        BlockPos pos = BlockPos.containing(group.x(), group.y(), group.z());
        String name = "Observed entity group";
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals(name)) {
                info("This group location is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the observed group center at %s.", pos.toShortString());
    }

    private void drawEntityGroupBoxes(Render3DEvent event) {
        GroupObservation snapshot = groupObservation;
        if (!groupsBoxes.get() || !groupSnapshotCurrent(snapshot)) return;
        Color color = groupsColor.get();
        if (color.a == 0) return;
        List<EntityGroup> groups = orderedEntityGroups(snapshot, mc.player.position());
        int count = Math.min(groups.size(), groupsDisplayLimit.get());
        for (int i = 0; i < count; i++) {
            EntityGroup group = groups.get(i);
            event.renderer.box(group.minX() - 0.15, group.minY(), group.minZ() - 0.15,
                group.maxX() + 0.15, group.maxY() + 0.15, group.maxZ() + 0.15,
                color, color, ShapeMode.Lines, 0);
        }
    }

    @EventHandler
    private void onEntityGroupLabels(Render2DEvent event) {
        GroupObservation snapshot = groupObservation;
        if (!groupsLabels.get() || !showUtilityHud() || !groupSnapshotCurrent(snapshot)) return;
        Color color = groupsColor.get();
        if (color.a == 0) return;
        groupEdgeHints.clear();
        groupLabelLayout.clear();
        WorldMarkerHudSpace.reserve(groupLabelLayout, event.graphics);
        reserveUtilityHud(groupLabelLayout, event);
        List<EntityGroup> groups = orderedEntityGroups(snapshot, mc.player.position());
        int count = Math.min(groups.size(), groupsDisplayLimit.get());
        HotbarBounds hotbar = groupsEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);

        groupLabelBatch.begin(event.graphics);
        for (int i = 0; i < count; i++) {
            EntityGroup group = groups.get(i);
            double x = group.x(), y = group.maxY() + 0.4, z = group.z();
            boolean projected = NametagUtils.projectHudPoint(x, y, z, groupProjection);
            boolean edge = groupsEdges.get() && NametagUtils.to2DPointEdge(projected, groupProjection,
                x, y, z, 12, groupEdgeAnchor, groupEdgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(groupEdgeAnchor, groupEdgeDirection);
                groupEdgeHints.add(new LastSeenEdge(groupEdgeAnchor.x, groupEdgeAnchor.y,
                    groupEdgeDirection.x, groupEdgeDirection.y));
                groupLabelPosition.set((groupEdgeAnchor.x - groupEdgeDirection.x * 16) * scale,
                    (groupEdgeAnchor.y - groupEdgeDirection.y * 16) * scale, 0);
            } else {
                if (!projected) continue;
                groupLabelPosition.set(x, y, z);
            }
            String label = groupCounts(group) + " · " + groupDistanceText(group) + " · observed " + groupAge(snapshot) + " ago";
            groupLabelBatch.add(groupLabelPosition, label, color, groupLabelLayout, edge);
        }
        groupLabelBatch.end(event.graphics);
        if (groupEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (LastSeenEdge hint : groupEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(), color);
        }
        Renderer2D.COLOR.render();
    }


    public enum DropOrder { Nearest, Name, Count }
    public enum DropGroupMode { Item, ItemAndName }

    record DropPoint(UUID uuid, int entityId, String itemId, String name, int count,
                     double x, double y, double z, double minX, double minY, double minZ,
                     double maxX, double maxY, double maxZ, double distanceSquared) {
        boolean valid() {
            return uuid != null && itemId != null && !itemId.isBlank() && name != null && count > 0
                && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
                && Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ)
                && minX <= maxX && minY <= maxY && minZ <= maxZ
                && Double.isFinite(distanceSquared) && distanceSquared >= 0;
        }

        double distanceSquared(double x, double y, double z) {
            double dx = this.x - x;
            double dy = this.y - y;
            double dz = this.z - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    record DropKey(String itemId, String displayName) {}

    record DropGroup(DropKey key, String displayName, long count, List<DropPoint> stacks) {}

    private static final Comparator<DropPoint> DROP_NEAREST = Comparator.comparingDouble((DropPoint point) -> point.distanceSquared())
        .thenComparing(DropPoint::uuid);

    static boolean matchesDropTerms(String name, String itemId, String[] terms) {
        if (name == null || itemId == null || terms == null) return false;
        String searchable = (name + " " + itemId).toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (term != null && !term.isEmpty() && !searchable.contains(term.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    static boolean dropInRange(double distanceSquared, double height, int range, int vertical) {
        return Double.isFinite(height) && withinDistance(distanceSquared, range)
            && (vertical == 0 || Math.abs(height) <= vertical);
    }

    /**
     * Group only by data received for the sampled entities. The count is a long
     * because several stacks may contribute to a single summary.
     */
    static List<DropGroup> groupDrops(List<DropPoint> points, DropGroupMode mode) {
        java.util.Map<DropKey, List<DropPoint>> grouped = new LinkedHashMap<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (DropPoint point : points) {
            if (point == null || !point.valid() || !seen.add(point.uuid())) continue;
            DropKey key = new DropKey(point.itemId(), mode == DropGroupMode.ItemAndName ? point.name() : "");
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(point);
        }
        List<DropGroup> result = new ArrayList<>(grouped.size());
        for (var entry : grouped.entrySet()) {
            List<DropPoint> stacks = entry.getValue();
            stacks.sort(DROP_NEAREST);
            long count = 0;
            for (DropPoint stack : stacks) count += stack.count();
            String displayName = mode == DropGroupMode.ItemAndName ? entry.getKey().displayName()
                : entry.getKey().itemId();
            result.add(new DropGroup(entry.getKey(), displayName, count, List.copyOf(stacks)));
        }
        return result;
    }

    record DropEarlier(DropPoint point, long observedTick) {}

    /**
     * Historical entries mean only that a prior observation is no longer in
     * the nearest sample. An omitted entity can still be loaded or can merge.
     */
    static final class DropHistory {
        private final LinkedHashMap<UUID, DropEarlier> previous = new LinkedHashMap<>();
        private final LinkedHashMap<UUID, DropEarlier> earlier = new LinkedHashMap<>();

        void update(List<DropPoint> points, long tick, boolean enabled, int maxEntries, long lifetimeTicks) {
            if (!enabled) {
                clear();
                return;
            }
            java.util.Set<UUID> current = new java.util.HashSet<>();
            for (DropPoint point : points) {
                if (point == null || !point.valid() || !current.add(point.uuid())) continue;
                earlier.remove(point.uuid());
            }
            for (var entry : previous.entrySet()) {
                if (!current.contains(entry.getKey())) {
                    earlier.remove(entry.getKey());
                    earlier.put(entry.getKey(), entry.getValue());
                }
            }
            previous.clear();
            for (DropPoint point : points) {
                if (point != null && point.valid() && current.remove(point.uuid())) {
                    previous.put(point.uuid(), new DropEarlier(point, tick));
                }
            }
            prune(tick, maxEntries, lifetimeTicks);
        }

        void prune(long tick, int maxEntries, long lifetimeTicks) {
            long lifetime = Math.max(1, lifetimeTicks);
            earlier.values().removeIf(entry -> Math.max(0, tick - entry.observedTick()) >= lifetime);
            int limit = Math.clamp(maxEntries, 1, 256);
            while (earlier.size() > limit) earlier.pollFirstEntry();
        }

        List<DropEarlier> recent() {
            return new ArrayList<>(earlier.reversed().values());
        }

        boolean contains(DropEarlier entry) {
            return entry != null && earlier.get(entry.point().uuid()) == entry;
        }

        void forget(UUID id) {
            earlier.remove(id);
        }

        void clearEarlier() {
            earlier.clear();
        }

        void clear() {
            previous.clear();
            earlier.clear();
        }
    }

    record DropConfig(List<net.minecraft.world.item.Item> items, String search, int range, int height,
                      int minimumCount, int sampleLimit) {}

    record DropSnapshot(ClientLevel level, DropConfig config, List<DropPoint> points,
                        int eligible, long tick) {
        boolean truncated() {
            return eligible > points.size();
        }
    }

    private final PriorityQueue<DropPoint> dropCandidates = new PriorityQueue<>(DROP_NEAREST.reversed());
    private final DropHistory dropHistory = new DropHistory();
    private final WorldMarkerLabelLayout dropLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch dropLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d dropLabelPosition = new Vector3d();
    private final Vector3d dropProjection = new Vector3d();
    private final Vector2d dropEdgeAnchor = new Vector2d();
    private final Vector2d dropEdgeDirection = new Vector2d();
    private record DropEdge(double x, double y, double dx, double dy, boolean earlier) {}
    private final List<DropEdge> dropEdgeHints = new ArrayList<>();
    private ClientLevel dropLevel;
    private DropSnapshot dropSnapshot;
    private long dropTick;
    private int dropTicksUntilSample;

    private void clearDropFinder() {
        dropCandidates.clear();
        dropHistory.clear();
        dropArrivals.clear();
        dropAlertSent = false;
        dropLastAlertTick = 0;
        dropEdgeHints.clear();
        dropLevel = null;
        dropSnapshot = null;
        dropTick = 0;
        dropTicksUntilSample = 0;
    }

    private DropConfig currentDropConfig() {
        return new DropConfig(List.copyOf(dropsItems.get()), dropsSearch.get(), dropsRange.get(),
            dropsHeight.get(), dropsMinimumCount.get(), dropsSampleLimit.get());
    }

    private void updateDropFinder() {
        if (!dropsEnabled.get() || mc.level == null || mc.player == null) {
            if (dropLevel != null) clearDropFinder();
            return;
        }
        if (dropLevel != mc.level) {
            clearDropFinder();
            dropLevel = mc.level;
        }
        dropTick++;
        DropConfig config = currentDropConfig();
        if (dropSnapshot != null && !dropSnapshot.config().equals(config)) {
            dropHistory.clear();
            dropArrivals.clear();
            dropAlertSent = false;
            dropSnapshot = null;
            dropTicksUntilSample = 0;
        }
        if (!dropsHistory.get()) dropHistory.clear();
        else dropHistory.prune(dropTick, dropsHistoryLimit.get(), dropsHistorySeconds.get() * 20L);
        if (--dropTicksUntilSample > 0) return;
        dropTicksUntilSample = Math.max(1, dropsInterval.get());
        sampleDroppedItems(config);
    }

    private void sampleDroppedItems(DropConfig config) {
        dropCandidates.clear();
        Vec3 origin = mc.player.position();
        String[] terms = searchTerms(config.search());
        java.util.Set<net.minecraft.world.item.Item> selected = new java.util.HashSet<>(config.items());
        int limit = Math.clamp(config.sampleLimit(), 1, 256);
        int eligible = 0;
        for (Entity entity : dropLevel.entitiesForRendering()) {
            if (!(entity instanceof net.minecraft.world.entity.item.ItemEntity itemEntity) || !isInspectable(entity)) continue;
            ItemStack stack = itemEntity.getItem();
            if (stack.isEmpty() || stack.getCount() < config.minimumCount()) continue;
            if (!selected.isEmpty() && !selected.contains(stack.getItem())) continue;
            double distance = entity.distanceToSqr(origin);
            double height = entity.getY() - origin.y;
            if (!dropInRange(distance, height, config.range(), config.height())) continue;
            var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (key == null) continue;
            String itemId = key.toString();
            String name = watchSafeText(stack.getHoverName().getString());
            if (!matchesDropTerms(name, itemId, terms)) continue;
            eligible++;
            if (dropCandidates.size() >= limit) {
                DropPoint last = dropCandidates.element();
                int cmp = Double.compare(distance, last.distanceSquared());
                if (cmp > 0 || cmp == 0 && entity.getUUID().compareTo(last.uuid()) >= 0) continue;
            }
            DropPoint point = observeDrop(itemEntity, stack, itemId, name, distance);
            if (!point.valid()) continue;
            if (dropCandidates.size() >= limit) dropCandidates.remove();
            dropCandidates.add(point);
        }
        List<DropPoint> points = new ArrayList<>(dropCandidates);
        points.sort(DROP_NEAREST);
        dropCandidates.clear();
        dropHistory.update(points, dropTick, dropsHistory.get(), dropsHistoryLimit.get(), dropsHistorySeconds.get() * 20L);
        notifyDropSampleArrivals(dropArrivals.observe(points));
        dropSnapshot = new DropSnapshot(dropLevel, config, List.copyOf(points), eligible, dropTick);
    }

    private static DropPoint observeDrop(net.minecraft.world.entity.item.ItemEntity entity, ItemStack stack,
                                         String itemId, String name, double distanceSquared) {
        AABB box = entity.getBoundingBox();
        return new DropPoint(entity.getUUID(), entity.getId(), itemId, name, stack.getCount(),
            entity.getX(), entity.getY(), entity.getZ(), box.minX, box.minY, box.minZ,
            box.maxX, box.maxY, box.maxZ, distanceSquared);
    }

    private boolean dropSnapshotCurrent(DropSnapshot snapshot) {
        return isActive() && dropsEnabled.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == dropLevel
            && snapshot.config().equals(currentDropConfig())
            && Math.max(0, dropTick - snapshot.tick()) <= Math.max(40L, dropsInterval.get() * 2L);
    }

    private net.minecraft.world.entity.item.ItemEntity resolveDrop(ClientLevel level, DropPoint point) {
        if (level == null || level != mc.level || level != dropLevel || point == null) return null;
        Entity entity = level.getEntity(point.entityId());
        if (!(entity instanceof net.minecraft.world.entity.item.ItemEntity item) || !isInspectable(entity)
            || !point.uuid().equals(entity.getUUID())) return null;
        ItemStack stack = item.getItem();
        if (stack.isEmpty()) return null;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key != null && point.itemId().equals(key.toString()) ? item : null;
    }

    private List<DropPoint> orderedDropPoints(List<DropPoint> source, Vec3 origin) {
        List<DropPoint> points = new ArrayList<>(source);
        Comparator<DropPoint> nearest = Comparator
            .comparingDouble((DropPoint point) -> point.distanceSquared(origin.x, origin.y, origin.z))
            .thenComparing(DropPoint::uuid);
        points.sort(switch (dropsOrder.get()) {
            case Nearest -> nearest;
            case Name -> Comparator.comparing(DropPoint::name, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
            case Count -> Comparator.comparingInt(DropPoint::count).reversed().thenComparing(nearest);
        });
        return points;
    }

    private List<DropGroup> orderedDropGroups(List<DropPoint> points, Vec3 origin) {
        List<DropGroup> groups = groupDrops(points, dropsGrouping.get());
        Comparator<DropGroup> nearest = Comparator
            .comparingDouble((DropGroup group) -> group.stacks().stream()
                .mapToDouble(point -> point.distanceSquared(origin.x, origin.y, origin.z)).min().orElse(Double.POSITIVE_INFINITY))
            .thenComparing(group -> group.key().itemId())
            .thenComparing(group -> group.key().displayName());
        groups.sort(switch (dropsOrder.get()) {
            case Nearest -> nearest;
            case Name -> Comparator.comparing(DropGroup::displayName, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
            case Count -> Comparator.comparingLong(DropGroup::count).reversed().thenComparing(nearest);
        });
        return groups;
    }

    private static String dropCountText(long count, int stacks) {
        return count + (count == 1 ? " item" : " items") + " · " + stacks + (stacks == 1 ? " stack" : " stacks");
    }

    /**
     * Sample arrivals indicate changes to the nearest bounded set. They do not
     * assert that an item spawned, because entering range has the same effect.
     */
    static final class DropArrivals {
        private final java.util.Set<UUID> previous = new java.util.HashSet<>();
        private boolean primed;

        int observe(List<DropPoint> points) {
            java.util.Set<UUID> current = new java.util.HashSet<>();
            for (DropPoint point : points) if (point != null && point.valid()) current.add(point.uuid());
            int arrivals = 0;
            if (primed) for (UUID id : current) if (!previous.contains(id)) arrivals++;
            previous.clear();
            previous.addAll(current);
            primed = true;
            return arrivals;
        }

        void clear() {
            previous.clear();
            primed = false;
        }
    }

    private final DropArrivals dropArrivals = new DropArrivals();
    private long dropLastAlertTick;
    private boolean dropAlertSent;

    private void notifyDropSampleArrivals(int arrivals) {
        if (arrivals == 0 || (!dropsArrivalChat.get() && !dropsArrivalSound.get())) return;
        if (dropAlertSent && dropTick - dropLastAlertTick < dropsArrivalCooldown.get() * 20L) return;
        dropAlertSent = true;
        dropLastAlertTick = dropTick;
        if (dropsArrivalChat.get()) {
            info("%d dropped %s entered the item sample.", arrivals, arrivals == 1 ? "stack" : "stacks");
        }
        if (dropsArrivalSound.get()) {
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME, 1.0f, 0.5f));
        }
    }

    private enum DropViewMode { Stacks, Summary, Earlier }

    private static final class DropMenu {
        int page;
        DropViewMode mode = DropViewMode.Stacks;
    }

    private void addDroppedItemsBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Dropped Items (client observations)"));
        WTable table = list.add(theme.table()).widget();
        DropMenu menu = new DropMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillDroppedItemsBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillDroppedItemsBrowser(theme, table, menu);
        };
        controls.add(theme.button("Stacks / Summary / Earlier")).widget().action = () -> {
            menu.mode = switch (menu.mode) {
                case Stacks -> DropViewMode.Summary;
                case Summary -> DropViewMode.Earlier;
                case Earlier -> DropViewMode.Stacks;
            };
            menu.page = 0;
            fillDroppedItemsBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh drops")).widget().action = () -> fillDroppedItemsBrowser(theme, table, menu);
        controls.add(theme.button("Clear earlier")).widget().action = () -> {
            dropHistory.clearEarlier();
            menu.page = 0;
            fillDroppedItemsBrowser(theme, table, menu);
        };
        fillDroppedItemsBrowser(theme, table, menu);
    }

    private void fillDroppedItemsBrowser(GuiTheme theme, WTable table, DropMenu menu) {
        table.clear();
        DropSnapshot snapshot = dropSnapshot;
        if (!dropSnapshotCurrent(snapshot)) {
            table.add(theme.label("Enable Dropped Item Finder in a world and wait for a scan."));
            return;
        }
        Vec3 origin = mc.player.position();
        List<DropPoint> points = orderedDropPoints(snapshot.points(), origin);
        List<DropGroup> groups = menu.mode == DropViewMode.Summary ? orderedDropGroups(points, origin) : List.of();
        List<DropEarlier> earlier = menu.mode == DropViewMode.Earlier ? dropHistory.recent() : List.of();
        int total = switch (menu.mode) {
            case Stacks -> points.size();
            case Summary -> groups.size();
            case Earlier -> earlier.size();
        };
        int perPage = dropsPageSize.get();
        int pages = Math.max(1, (total + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(menu.mode + " · " + total + " rows · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label(snapshot.points().size() + "/" + snapshot.eligible() + " matching drops sampled"
            + " · " + rosterAge(Math.max(0, dropTick - snapshot.tick())) + " ago"));
        table.row();
        if (snapshot.truncated()) {
            table.add(theme.label("Sample limit reached; counts and results are incomplete."));
            table.row();
        }
        if (menu.mode == DropViewMode.Earlier) {
            table.add(theme.label(dropsHistory.get()
                ? "Earlier positions may have moved, merged, or left the sample."
                : "Enable Drop History to retain earlier positions."));
            table.row();
        }
        if (total == 0) {
            table.add(theme.label("No observations match this view."));
            return;
        }
        int start = menu.page * perPage;
        int end = Math.min(total, start + perPage);
        for (int i = start; i < end; i++) {
            switch (menu.mode) {
                case Stacks -> addDropStackRow(theme, table, snapshot, points.get(i));
                case Summary -> addDropGroupRow(theme, table, snapshot, groups.get(i));
                case Earlier -> addDropEarlierRow(theme, table, menu, snapshot.level(), earlier.get(i));
            }
        }
    }

    private void addDropStackRow(GuiTheme theme, WTable table, DropSnapshot snapshot, DropPoint point) {
        table.add(theme.label(point.name() + " × " + point.count() + " · " + dropDistance(point)));
        table.row();
        table.add(theme.label(point.itemId() + " · sampled " + rosterAge(Math.max(0, dropTick - snapshot.tick())) + " ago"));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusDrop(snapshot, point);
        actions.add(theme.button("Copy XYZ")).widget().action = () -> copyDrop(snapshot, point, null);
        actions.add(theme.button("Save waypoint")).widget().action = () -> saveDropWaypoint(snapshot, point, null);
        table.row();
    }

    private void addDropGroupRow(GuiTheme theme, WTable table, DropSnapshot snapshot, DropGroup group) {
        table.add(theme.label(group.displayName() + " · " + dropCountText(group.count(), group.stacks().size())));
        table.row();
        table.add(theme.label("Sampled item ID: " + group.key().itemId()));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus nearest")).widget().action = () -> focusNearestDrop(snapshot, group);
        actions.add(theme.button("Copy nearest XYZ")).widget().action = () -> copyNearestDrop(snapshot, group);
        actions.add(theme.button("Save nearest")).widget().action = () -> saveNearestDrop(snapshot, group);
        table.row();
    }

    private void addDropEarlierRow(GuiTheme theme, WTable table, DropMenu menu, ClientLevel level, DropEarlier earlier) {
        DropPoint point = earlier.point();
        table.add(theme.label(point.name() + " × " + point.count() + " · earlier position"));
        table.row();
        table.add(theme.label("Observed " + rosterAge(Math.max(0, dropTick - earlier.observedTick()))
            + " ago · " + dropCoordinates(point)));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Copy observation")).widget().action = () -> copyDrop(null, point, earlier);
        actions.add(theme.button("Save observation")).widget().action = () -> saveDropWaypoint(null, point, earlier);
        actions.add(theme.button("Forget")).widget().action = () -> {
            if (dropEarlierCurrent(level, earlier)) dropHistory.forget(point.uuid());
            else warning("That observation changed or expired. Refresh the list.");
            fillDroppedItemsBrowser(theme, table, menu);
        };
        table.row();
    }

    private String dropDistance(DropPoint point) {
        Vec3 origin = mc.player.position();
        return distanceText(point.distanceSquared(origin.x, origin.y, origin.z));
    }

    private static String dropCoordinates(DropPoint point) {
        BlockPos pos = BlockPos.containing(point.x(), point.y(), point.z());
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private boolean dropEarlierCurrent(ClientLevel level, DropEarlier earlier) {
        return isActive() && dropsEnabled.get() && dropsHistory.get() && mc.player != null
            && level != null && level == mc.level && level == dropLevel && dropHistory.contains(earlier)
            && Math.max(0, dropTick - earlier.observedTick()) < dropsHistorySeconds.get() * 20L;
    }

    private boolean dropActionCurrent(DropSnapshot snapshot, DropPoint point, DropEarlier earlier) {
        if (earlier != null) return earlier.point() == point && dropEarlierCurrent(dropLevel, earlier);
        return dropSnapshotCurrent(snapshot) && snapshot.points().contains(point);
    }

    private void focusDrop(DropSnapshot snapshot, DropPoint point) {
        if (!dropActionCurrent(snapshot, point, null)) {
            warning("That item observation expired. Refresh the list.");
            return;
        }
        Entity entity = resolveDrop(snapshot.level(), point);
        if (entity == null) {
            warning("That item is no longer loaded.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) {
            info("That item is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private DropPoint nearestLoadedDrop(DropSnapshot snapshot, DropGroup group) {
        if (!dropSnapshotCurrent(snapshot)) return null;
        DropPoint nearest = null;
        double best = Double.POSITIVE_INFINITY;
        Vec3 origin = mc.player.position();
        for (DropPoint point : group.stacks()) {
            Entity entity = resolveDrop(snapshot.level(), point);
            if (entity == null) continue;
            double distance = entity.distanceToSqr(origin);
            if (distance < best) {
                best = distance;
                nearest = point;
            }
        }
        return nearest;
    }

    private void focusNearestDrop(DropSnapshot snapshot, DropGroup group) {
        DropPoint point = nearestLoadedDrop(snapshot, group);
        if (point == null) warning("No item in that summary is currently loaded. Refresh the list.");
        else focusDrop(snapshot, point);
    }

    private void copyNearestDrop(DropSnapshot snapshot, DropGroup group) {
        DropPoint point = nearestLoadedDrop(snapshot, group);
        if (point == null) warning("No item in that summary is currently loaded. Refresh the list.");
        else copyDrop(snapshot, point, null);
    }

    private void saveNearestDrop(DropSnapshot snapshot, DropGroup group) {
        DropPoint point = nearestLoadedDrop(snapshot, group);
        if (point == null) warning("No item in that summary is currently loaded. Refresh the list.");
        else saveDropWaypoint(snapshot, point, null);
    }

    private BlockPos dropActionPosition(DropPoint point, DropEarlier earlier) {
        if (earlier != null) return BlockPos.containing(point.x(), point.y(), point.z());
        Entity current = resolveDrop(dropLevel, point);
        return current == null ? null : current.blockPosition();
    }

    private void copyDrop(DropSnapshot snapshot, DropPoint point, DropEarlier earlier) {
        if (!dropActionCurrent(snapshot, point, earlier)) {
            warning("That item observation expired. Refresh the list.");
            return;
        }
        BlockPos pos = dropActionPosition(point, earlier);
        if (pos == null) {
            warning("That item is no longer loaded.");
            return;
        }
        String state = earlier == null ? "current observation" : "earlier observation; current position unknown";
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + dropLevel.dimension().identifier() + ") - " + state);
        info("Copied item observation coordinates.");
    }

    private void saveDropWaypoint(DropSnapshot snapshot, DropPoint point, DropEarlier earlier) {
        if (!dropActionCurrent(snapshot, point, earlier)) {
            warning("That item observation expired. Refresh the list.");
            return;
        }
        if (dropLevel.dimension() != Level.OVERWORLD && dropLevel.dimension() != Level.NETHER
            && dropLevel.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        BlockPos pos = dropActionPosition(point, earlier);
        if (pos == null) {
            warning("That item is no longer loaded.");
            return;
        }
        String name = earlier == null ? "Observed drop" : "Earlier drop observation";
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals(name)) {
                info("This observed item position is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the observed item position at %s.", pos.toShortString());
    }

    private void drawDroppedItemBoxes(Render3DEvent event) {
        DropSnapshot snapshot = dropSnapshot;
        if (!dropsBoxes.get() || !dropSnapshotCurrent(snapshot)) return;
        Color color = dropsColor.get();
        if (color.a == 0) return;
        List<DropPoint> points = orderedDropPoints(snapshot.points(), mc.player.position());
        int drawn = 0;
        for (DropPoint point : points) {
            if (drawn >= dropsDisplayLimit.get()) break;
            Entity entity = resolveDrop(snapshot.level(), point);
            if (entity == null) continue;
            double dx = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
            double dy = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
            double dz = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();
            AABB box = entity.getBoundingBox().inflate(0.08);
            event.renderer.box(box.minX + dx, box.minY + dy, box.minZ + dz,
                box.maxX + dx, box.maxY + dy, box.maxZ + dz, color, color, ShapeMode.Lines, 0);
            drawn++;
        }
    }

    @EventHandler
    private void onDroppedItemLabels(Render2DEvent event) {
        DropSnapshot snapshot = dropSnapshot;
        if (!dropsLabels.get() || !showUtilityHud() || !dropSnapshotCurrent(snapshot)) return;
        dropEdgeHints.clear();
        dropLabelLayout.clear();
        WorldMarkerHudSpace.reserve(dropLabelLayout, event.graphics);
        reserveUtilityHud(dropLabelLayout, event);
        List<DropPoint> points = orderedDropPoints(snapshot.points(), mc.player.position());
        HotbarBounds hotbar = dropsEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int drawn = 0;
        dropLabelBatch.begin(event.graphics);
        for (DropPoint point : points) {
            if (drawn >= dropsDisplayLimit.get()) break;
            var entity = resolveDrop(snapshot.level(), point);
            if (entity == null) continue;
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX());
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) + entity.getBbHeight() + 0.2;
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ());
            ItemStack stack = entity.getItem();
            String label = watchSafeText(stack.getHoverName().getString()) + " × " + stack.getCount()
                + " · " + distanceText(entity.distanceToSqr(mc.player.position()));
            addDropLabel(x, y, z, label, false, scale, hotbar);
            drawn++;
        }
        if (dropsHistory.get()) {
            for (DropEarlier earlier : dropHistory.recent()) {
                if (drawn >= dropsDisplayLimit.get()) break;
                DropPoint point = earlier.point();
                String label = "Earlier · " + point.name() + " × " + point.count() + " · "
                    + rosterAge(Math.max(0, dropTick - earlier.observedTick())) + " ago";
                addDropLabel(point.x(), point.maxY() + 0.2, point.z(), label, true, scale, hotbar);
                drawn++;
            }
        }
        dropLabelBatch.end(event.graphics);
        if (dropEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (DropEdge hint : dropEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(),
                hint.earlier() ? dropsOldColor.get() : dropsColor.get());
        }
        Renderer2D.COLOR.render();
    }

    private void addDropLabel(double x, double y, double z, String label, boolean earlier, double scale,
                              HotbarBounds hotbar) {
        boolean projected = NametagUtils.projectHudPoint(x, y, z, dropProjection);
        boolean edge = dropsEdges.get() && NametagUtils.to2DPointEdge(projected, dropProjection,
            x, y, z, 12, dropEdgeAnchor, dropEdgeDirection);
        if (edge) {
            if (hotbar != null) hotbar.move(dropEdgeAnchor, dropEdgeDirection);
            dropEdgeHints.add(new DropEdge(dropEdgeAnchor.x, dropEdgeAnchor.y,
                dropEdgeDirection.x, dropEdgeDirection.y, earlier));
            dropLabelPosition.set((dropEdgeAnchor.x - dropEdgeDirection.x * 16) * scale,
                (dropEdgeAnchor.y - dropEdgeDirection.y * 16) * scale, 0);
        } else {
            if (!projected) return;
            dropLabelPosition.set(x, y, z);
        }
        dropLabelBatch.add(dropLabelPosition, label, earlier ? dropsOldColor.get() : dropsColor.get(), dropLabelLayout, edge);
    }


    enum ActivityKind { Health, Absorption, MainHand, OffHand, Head, Chest, Legs, Feet }

    record ActivitySample(UUID uuid, int entityId, String name, String type, double x, double y, double z,
                          double distanceSquared, float health, float absorption, String mainHand,
                          String offHand, String head, String chest, String legs, String feet) {
        boolean valid() {
            return uuid != null && name != null && type != null && Double.isFinite(x) && Double.isFinite(y)
                && Double.isFinite(z) && Double.isFinite(distanceSquared) && distanceSquared >= 0
                && mainHand != null && offHand != null && head != null && chest != null && legs != null && feet != null;
        }
    }

    record ActivityEvent(ActivityKind kind, ActivitySample sample, String before, String after, long tick) {}

    record ActivityConfig(WatchKind kind, boolean selected, boolean ignoreFriends, int selectedHash, int range,
                          int limit, double threshold, boolean health, boolean hands, boolean armor) {}

    /**
     * Compare only consecutive samples of the same entity identity and numeric ID.
     * Leaving a sample is not recorded as death, pickup, or a departure.
     */
    static final class ActivityJournal {
        private final java.util.Map<UUID, ActivitySample> previous = new java.util.HashMap<>();
        private final java.util.ArrayDeque<ActivityEvent> events = new java.util.ArrayDeque<>();
        private int newEvents;

        void update(List<ActivitySample> samples, ActivityConfig config, long tick, int limit, long lifetime) {
            java.util.Map<UUID, ActivitySample> current = new java.util.HashMap<>();
            newEvents = 0;
            for (ActivitySample sample : samples) {
                if (sample == null || !sample.valid() || current.putIfAbsent(sample.uuid(), sample) != null) continue;
                ActivitySample old = previous.get(sample.uuid());
                if (old == null || old.entityId() != sample.entityId()) continue;
                if (config.health()) {
                    compareNumber(ActivityKind.Health, old.health(), sample.health(), sample, config.threshold(), tick);
                    compareNumber(ActivityKind.Absorption, old.absorption(), sample.absorption(), sample, config.threshold(), tick);
                }
                if (config.hands()) {
                    compareText(ActivityKind.MainHand, old.mainHand(), sample.mainHand(), sample, tick);
                    compareText(ActivityKind.OffHand, old.offHand(), sample.offHand(), sample, tick);
                }
                if (config.armor()) {
                    compareText(ActivityKind.Head, old.head(), sample.head(), sample, tick);
                    compareText(ActivityKind.Chest, old.chest(), sample.chest(), sample, tick);
                    compareText(ActivityKind.Legs, old.legs(), sample.legs(), sample, tick);
                    compareText(ActivityKind.Feet, old.feet(), sample.feet(), sample, tick);
                }
            }
            previous.clear();
            previous.putAll(current);
            prune(tick, limit, lifetime);
        }

        private void compareNumber(ActivityKind kind, float before, float after, ActivitySample sample,
                                   double threshold, long tick) {
            if (!Float.isFinite(before) || !Float.isFinite(after)
                || Math.abs((double) after - before) < Math.max(0.1, threshold)) return;
            add(new ActivityEvent(kind, sample, formatActivityNumber(before), formatActivityNumber(after), tick));
        }

        private void compareText(ActivityKind kind, String before, String after, ActivitySample sample, long tick) {
            if (!before.equals(after)) add(new ActivityEvent(kind, sample, before, after, tick));
        }

        private void add(ActivityEvent event) {
            events.addLast(event);
            newEvents++;
        }

        void prune(long tick, int limit, long lifetime) {
            long maxAge = Math.max(1, lifetime);
            events.removeIf(event -> Math.max(0, tick - event.tick()) >= maxAge);
            int maximum = Math.clamp(limit, 1, 256);
            while (events.size() > maximum) events.removeFirst();
        }

        List<ActivityEvent> recent() {
            return new ArrayList<>(events.reversed());
        }

        boolean contains(ActivityEvent event) {
            for (ActivityEvent current : events) if (current == event) return true;
            return false;
        }

        void forget(ActivityEvent event) {
            events.removeIf(current -> current == event);
        }

        void clearEvents() {
            events.clear();
        }

        void clear() {
            previous.clear();
            events.clear();
            newEvents = 0;
        }

        int newEvents() {
            return newEvents;
        }

        int eventCount() {
            return events.size();
        }

        int observedCount() {
            return previous.size();
        }
    }

    static String formatActivityNumber(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    static String activityKindText(ActivityKind kind) {
        return switch (kind) {
            case Health -> "Health";
            case Absorption -> "Absorption";
            case MainHand -> "Main hand";
            case OffHand -> "Off hand";
            case Head -> "Head";
            case Chest -> "Chest";
            case Legs -> "Legs";
            case Feet -> "Feet";
        };
    }

    static boolean activityMatches(ActivityEvent event, String[] terms) {
        if (event == null || terms == null) return false;
        String text = (event.sample().name() + " " + event.sample().type() + " " + activityKindText(event.kind())
            + " " + event.before() + " " + event.after()).toLowerCase(Locale.ROOT);
        for (String term : terms) if (!term.isEmpty() && !text.contains(term.toLowerCase(Locale.ROOT))) return false;
        return true;
    }

    private static final Comparator<ActivitySample> ACTIVITY_NEAREST = Comparator
        .comparingDouble((ActivitySample sample) -> sample.distanceSquared()).thenComparing(ActivitySample::uuid);
    private final PriorityQueue<ActivitySample> activityCandidates = new PriorityQueue<>(ACTIVITY_NEAREST.reversed());
    private final ActivityJournal activityJournal = new ActivityJournal();
    private final WorldMarkerLabelLayout activityLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch activityLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d activityLabelPosition = new Vector3d();
    private ClientLevel activityLevel;
    private ActivityConfig activityConfig;
    private List<ActivitySample> activitySamples = List.of();
    private long activityTick;
    private int activityUntilScan;
    private int activityEligible;
    private boolean activityAlertSent;
    private long activityLastAlert;

    private void clearActivity() {
        activityCandidates.clear();
        activityJournal.clear();
        activitySamples = List.of();
        activityLevel = null;
        activityConfig = null;
        activityTick = 0;
        activityUntilScan = 0;
        activityEligible = 0;
        activityAlertSent = false;
        activityLastAlert = 0;
    }

    private ActivityConfig currentActivityConfig() {
        return new ActivityConfig(activityKind.get(), activitySelected.get(), activityIgnoreFriends.get(),
            activitySelected.get() ? entities.get().hashCode() : 0, activityRange.get(), activityLimit.get(),
            activityHealthThreshold.get(), activityHealth.get(), activityHands.get(), activityArmor.get());
    }

    private void updateActivity() {
        if (!activityEnabled.get() || mc.level == null || mc.player == null) {
            if (activityLevel != null) clearActivity();
            return;
        }
        ActivityConfig config = currentActivityConfig();
        if (activityLevel != mc.level || !config.equals(activityConfig)) {
            clearActivity();
            activityLevel = mc.level;
            activityConfig = config;
        }
        activityTick++;
        activityJournal.prune(activityTick, activityHistoryLimit.get(), activityHistorySeconds.get() * 20L);
        if (--activityUntilScan > 0) return;
        activityUntilScan = Math.max(1, activityInterval.get());
        sampleActivity(config);
    }

    private void sampleActivity(ActivityConfig config) {
        activityCandidates.clear();
        Vec3 origin = mc.player.position();
        activityEligible = 0;
        int limit = Math.clamp(config.limit(), 1, 128);
        for (Entity entity : activityLevel.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !eligibleForActivity(living, config)) continue;
            double distance = entity.distanceToSqr(origin);
            if (!withinDistance(distance, config.range())) continue;
            activityEligible++;
            if (activityCandidates.size() >= limit) {
                ActivitySample last = activityCandidates.element();
                int cmp = Double.compare(distance, last.distanceSquared());
                if (cmp > 0 || cmp == 0 && entity.getUUID().compareTo(last.uuid()) >= 0) continue;
            }
            ActivitySample sample = observeActivity(living, distance);
            if (!sample.valid()) continue;
            if (activityCandidates.size() >= limit) activityCandidates.remove();
            activityCandidates.add(sample);
        }
        List<ActivitySample> samples = new ArrayList<>(activityCandidates);
        samples.sort(ACTIVITY_NEAREST);
        activityCandidates.clear();
        activitySamples = List.copyOf(samples);
        activityJournal.update(samples, config, activityTick, activityHistoryLimit.get(), activityHistorySeconds.get() * 20L);
        notifyActivityChanges();
    }

    private boolean matchesLivingSelection(LivingEntity entity, WatchKind kind, boolean selected, boolean ignoreFriends) {
        if (!isInspectable(entity)) return false;
        if (selected && !entities.get().contains(entity.getType())) return false;
        if (ignoreFriends && entity instanceof Player player && Friends.get().isFriend(player)) return false;
        return switch (kind) {
            case Players -> entity instanceof Player;
            case Hostile -> entity.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER;
            case Living, All -> true;
        };
    }

    private boolean eligibleForActivity(LivingEntity entity, ActivityConfig config) {
        return matchesLivingSelection(entity, config.kind(), config.selected(), config.ignoreFriends());
    }

    private static String activityItem(ItemStack stack) {
        if (stack.isEmpty()) return "empty";
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "unknown" : key.toString();
    }

    private static ActivitySample observeActivity(LivingEntity entity, double distance) {
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return new ActivitySample(entity.getUUID(), entity.getId(), watchSafeText(entity.getName().getString()),
            key == null ? "entity" : watchSafeText(key.getPath()), entity.getX(), entity.getY(), entity.getZ(),
            distance, entity.getHealth(), entity.getAbsorptionAmount(), activityItem(entity.getMainHandItem()),
            activityItem(entity.getOffhandItem()), activityItem(entity.getItemBySlot(EquipmentSlot.HEAD)),
            activityItem(entity.getItemBySlot(EquipmentSlot.CHEST)), activityItem(entity.getItemBySlot(EquipmentSlot.LEGS)),
            activityItem(entity.getItemBySlot(EquipmentSlot.FEET)));
    }

    private void notifyActivityChanges() {
        int changes = activityJournal.newEvents();
        if ((!activityAlerts.get() && !activitySound.get()) || changes == 0) return;
        if (activityAlertSent && activityTick - activityLastAlert < activityCooldown.get() * 20L) return;
        activityAlertSent = true;
        activityLastAlert = activityTick;
        if (activityAlerts.get()) info("%d observed entity %s recorded.", changes, changes == 1 ? "change" : "changes");
        if (activitySound.get()) {
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME, 0.9f, 0.5f));
        }
    }

    private boolean activityCurrent(ClientLevel level) {
        return isActive() && activityEnabled.get() && mc.player != null && level != null && level == mc.level
            && level == activityLevel && activityConfig != null && activityConfig.equals(currentActivityConfig());
    }

    private Entity resolveActivity(ActivitySample sample) {
        if (activityLevel == null || activityLevel != mc.level || sample == null) return null;
        Entity entity = activityLevel.getEntity(sample.entityId());
        return isInspectable(entity) && sample.uuid().equals(entity.getUUID()) ? entity : null;
    }

    private enum ActivityView { Changes, Observed }

    private static final class ActivityMenu {
        int page;
        ActivityView view = ActivityView.Changes;
    }

    private void addActivityBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Entity Activity"));
        WTable table = list.add(theme.table()).widget();
        ActivityMenu menu = new ActivityMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillActivityBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillActivityBrowser(theme, table, menu);
        };
        controls.add(theme.button("Changes / Observed")).widget().action = () -> {
            menu.view = menu.view == ActivityView.Changes ? ActivityView.Observed : ActivityView.Changes;
            menu.page = 0;
            fillActivityBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh activity")).widget().action = () -> fillActivityBrowser(theme, table, menu);
        controls.add(theme.button("Clear changes")).widget().action = () -> {
            activityJournal.clearEvents();
            menu.page = 0;
            fillActivityBrowser(theme, table, menu);
        };
        fillActivityBrowser(theme, table, menu);
    }

    private void fillActivityBrowser(GuiTheme theme, WTable table, ActivityMenu menu) {
        table.clear();
        ClientLevel level = activityLevel;
        if (!activityCurrent(level)) {
            table.add(theme.label("Enable Entity Activity in a world and wait for a scan."));
            return;
        }
        String[] terms = searchTerms(activitySearch.get());
        List<ActivityEvent> changes = new ArrayList<>();
        List<ActivitySample> samples = new ArrayList<>();
        if (menu.view == ActivityView.Changes) {
            for (ActivityEvent event : activityJournal.recent()) {
                if (activityFilterMatches(event.kind(), activityFilter.get()) && activityMatches(event, terms)) changes.add(event);
            }
        } else {
            for (ActivitySample sample : activitySamples) {
                String text = (sample.name() + " " + sample.type() + " " + sample.mainHand() + " " + sample.offHand()
                    + " " + sample.head() + " " + sample.chest() + " " + sample.legs() + " " + sample.feet())
                    .toLowerCase(Locale.ROOT);
                boolean matches = true;
                for (String term : terms) if (!text.contains(term)) matches = false;
                if (matches) samples.add(sample);
            }
        }
        int total = menu.view == ActivityView.Changes ? changes.size() : samples.size();
        int size = activityPageSize.get();
        int pages = Math.max(1, (total + size - 1) / size);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(menu.view + " · " + total + " rows · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label(activitySamples.size() + "/" + activityEligible + " eligible entities sampled"
            + (activityEligible > activitySamples.size() ? " · sample limit reached" : "")));
        table.row();
        if (total == 0) {
            table.add(theme.label("No matching observations. The first scan establishes a baseline."));
            return;
        }
        int start = menu.page * size;
        int end = Math.min(total, start + size);
        for (int i = start; i < end; i++) {
            if (menu.view == ActivityView.Changes) addActivityEventRow(theme, table, menu, level, changes.get(i));
            else addActivitySampleRow(theme, table, level, samples.get(i));
        }
    }

    private void addActivityEventRow(GuiTheme theme, WTable table, ActivityMenu menu, ClientLevel level, ActivityEvent event) {
        table.add(theme.label(event.sample().name() + " · " + activityKindText(event.kind()) + " · "
            + rosterAge(Math.max(0, activityTick - event.tick())) + " ago"));
        table.row();
        table.add(theme.label(event.before() + " → " + event.after()));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusActivity(level, event.sample(), event);
        actions.add(theme.button("Copy observation")).widget().action = () -> copyActivity(level, event);
        actions.add(theme.button("Save observation")).widget().action = () -> saveActivityWaypoint(level, event);
        actions.add(theme.button("Forget")).widget().action = () -> {
            if (currentActivityEvent(level, event)) activityJournal.forget(event);
            else warning("That activity observation changed or expired.");
            fillActivityBrowser(theme, table, menu);
        };
        table.row();
    }

    private void addActivitySampleRow(GuiTheme theme, WTable table, ClientLevel level, ActivitySample sample) {
        table.add(theme.label(sample.name() + " · " + sample.type() + " · " + distanceText(sample.distanceSquared())));
        table.row();
        String health = Float.isFinite(sample.health()) ? formatActivityNumber(sample.health()) + " HP" : "Health unknown";
        table.add(theme.label(health + " · main: " + sample.mainHand() + " · off: " + sample.offHand()));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusActivity(level, sample, null);
        table.row();
    }

    private boolean currentActivityEvent(ClientLevel level, ActivityEvent event) {
        return activityCurrent(level) && event != null && activityJournal.contains(event)
            && Math.max(0, activityTick - event.tick()) < activityHistorySeconds.get() * 20L;
    }

    private void focusActivity(ClientLevel level, ActivitySample sample, ActivityEvent event) {
        if (!activityCurrent(level) || event != null && !currentActivityEvent(level, event)
            || event == null && !activitySamples.contains(sample)) {
            warning("That activity observation changed or expired.");
            return;
        }
        Entity entity = resolveActivity(sample);
        if (entity == null) {
            warning("That entity is no longer loaded.");
            return;
        }
        if (focus != null && focus.level() == level && focus.uuid().equals(entity.getUUID())) {
            info("That entity is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private void copyActivity(ClientLevel level, ActivityEvent event) {
        if (!currentActivityEvent(level, event)) {
            warning("That activity observation changed or expired.");
            return;
        }
        BlockPos pos = BlockPos.containing(event.sample().x(), event.sample().y(), event.sample().z());
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ") - earlier activity observation; entity may have moved");
        info("Copied the earlier observation.");
    }

    private void saveActivityWaypoint(ClientLevel level, ActivityEvent event) {
        if (!currentActivityEvent(level, event)) {
            warning("That activity observation changed or expired.");
            return;
        }
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        BlockPos pos = BlockPos.containing(event.sample().x(), event.sample().y(), event.sample().z());
        var dimension = PlayerUtils.getDimension();
        String name = "Observed entity activity";
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos) && waypoint.name.get().equals(name)) {
                info("This observation is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the earlier activity position at %s.", pos.toShortString());
    }

    @EventHandler
    private void onActivityLabels(Render2DEvent event) {
        if (!activityMarkers.get() || !showUtilityHud() || !activityCurrent(activityLevel)) return;
        Color color = activityColor.get();
        if (color.a == 0) return;
        activityLabelLayout.clear();
        WorldMarkerHudSpace.reserve(activityLabelLayout, event.graphics);
        reserveUtilityHud(activityLabelLayout, event);
        int count = 0;
        activityLabelBatch.begin(event.graphics);
        java.util.Set<UUID> marked = new java.util.HashSet<>();
        for (ActivityEvent observation : activityJournal.recent()) {
            if (count >= activityMarkerLimit.get()) break;
            if (!activityFilterMatches(observation.kind(), activityFilter.get())) continue;
            ActivitySample sample = observation.sample();
            if (!marked.add(sample.uuid())) continue;
            activityLabelPosition.set(sample.x(), sample.y() + 1.5, sample.z());
            String label = "Earlier · " + sample.name() + " · " + activityKindText(observation.kind()) + " · "
                + rosterAge(Math.max(0, activityTick - observation.tick())) + " ago";
            activityLabelBatch.add(activityLabelPosition, label, color, activityLabelLayout, false);
            count++;
        }
        activityLabelBatch.end(event.graphics);
    }

    public enum ActivityFilter { All, Health, Equipment }

    static boolean activityFilterMatches(ActivityKind kind, ActivityFilter filter) {
        boolean health = kind == ActivityKind.Health || kind == ActivityKind.Absorption;
        return switch (filter) {
            case All -> true;
            case Health -> health;
            case Equipment -> !health;
        };
    }

    private HudPanel activityPanelBounds(Render2DEvent event, HudPanel radarPanel, HudPanel focusPanel, HudPanel watchPanel) {
        if (!activityPanel.get() || !activityCurrent(activityLevel) || !showUtilityHud()) return null;
        int width = Math.min(190, event.screenWidth - 2 * PANEL_MARGIN);
        if (width < 84) return null;
        HudPanel panel = new HudPanel(PANEL_MARGIN, PANEL_MARGIN, width, 34);
        HudPanel[] other = {radarPanel, focusPanel, watchPanel};
        // Moving downward monotonically settles below all intersecting panels.
        for (int pass = 0; pass < other.length; pass++) {
            for (HudPanel occupied : other) {
                if (panel.intersects(occupied)) panel = new HudPanel(panel.x(), occupied.bottom() + PANEL_MARGIN, width, 34);
            }
        }
        return panel.bottom() <= event.screenHeight - 42 ? panel : null;
    }

    private void drawActivityPanel(Render2DEvent event, HudPanel panel) {
        int accent = 0xFFFFA978;
        drawPanel(event, panel, accent);
        int x = panel.x() + 6;
        int width = panel.width() - 12;
        drawHudText(event, "ACTIVITY · " + activitySamples.size() + "/" + activityEligible + " sampled",
            x, panel.y() + 5, width, accent);
        ActivityEvent latest = null;
        for (ActivityEvent change : activityJournal.recent()) {
            if (activityFilterMatches(change.kind(), activityFilter.get())) {
                latest = change;
                break;
            }
        }
        if (latest == null) {
            drawHudText(event, "No observed changes", x, panel.y() + 15, width, PANEL_MUTED);
            return;
        }
        drawHudText(event, latest.sample().name() + " · " + activityKindText(latest.kind()),
            x, panel.y() + 15, width, PANEL_FG);
        drawHudText(event, rosterAge(Math.max(0, activityTick - latest.tick())) + " ago · "
            + latest.before() + " → " + latest.after(), x, panel.y() + 25, width, PANEL_MUTED);
    }

    /**
     * Frame observations describe displayed items only. They do not expose any
     * unseen inventory or infer whether the frame was player-placed.
     */
    record FramePoint(UUID uuid, int entityId, String itemId, String name, boolean empty,
                      double x, double y, double z, double distanceSquared) {
        boolean valid() {
            return uuid != null && itemId != null && name != null && Double.isFinite(x) && Double.isFinite(y)
                && Double.isFinite(z) && Double.isFinite(distanceSquared) && distanceSquared >= 0;
        }

        double distanceSquared(double x, double y, double z) {
            double dx = this.x - x;
            double dy = this.y - y;
            double dz = this.z - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    record FrameGroup(String itemId, String label, List<FramePoint> frames) {
        int count() {
            return frames.size();
        }
    }

    record FrameConfig(List<net.minecraft.world.item.Item> items, String search, boolean includeEmpty,
                       int range, int height, int limit) {}

    record FrameSnapshot(ClientLevel level, FrameConfig config, List<FramePoint> frames, int eligible, long tick) {
        boolean truncated() {
            return eligible > frames.size();
        }
    }

    static boolean frameMatches(boolean empty, boolean includeEmpty, boolean selectedFilter,
                                String name, String itemId, String[] terms) {
        if (empty) return includeEmpty && !selectedFilter && terms != null && terms.length == 0;
        return matchesDropTerms(name, itemId, terms);
    }

    static List<FrameGroup> groupFrames(List<FramePoint> points) {
        java.util.Map<String, List<FramePoint>> groups = new LinkedHashMap<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (FramePoint point : points) {
            if (point == null || !point.valid() || !seen.add(point.uuid())) continue;
            groups.computeIfAbsent(point.itemId(), ignored -> new ArrayList<>()).add(point);
        }
        List<FrameGroup> result = new ArrayList<>(groups.size());
        for (var entry : groups.entrySet()) {
            List<FramePoint> frames = entry.getValue();
            frames.sort(FRAME_NEAREST);
            String label = entry.getKey().isEmpty() ? "Empty frames" : entry.getKey();
            result.add(new FrameGroup(entry.getKey(), label, List.copyOf(frames)));
        }
        return result;
    }

    private static final Comparator<FramePoint> FRAME_NEAREST = Comparator
        .comparingDouble((FramePoint point) -> point.distanceSquared()).thenComparing(FramePoint::uuid);
    private final PriorityQueue<FramePoint> frameCandidates = new PriorityQueue<>(FRAME_NEAREST.reversed());
    private final WorldMarkerLabelLayout frameLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch frameLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d frameLabelPosition = new Vector3d();
    private final Vector3d frameProjection = new Vector3d();
    private final Vector2d frameEdgeAnchor = new Vector2d();
    private final Vector2d frameEdgeDirection = new Vector2d();
    private final List<LastSeenEdge> frameEdgeHints = new ArrayList<>();
    private ClientLevel frameLevel;
    private FrameSnapshot frameSnapshot;
    private long frameTick;
    private int frameUntilScan;

    private void clearFrameCatalog() {
        frameCandidates.clear();
        frameEdgeHints.clear();
        frameLevel = null;
        frameSnapshot = null;
        frameTick = 0;
        frameUntilScan = 0;
    }

    private FrameConfig currentFrameConfig() {
        return new FrameConfig(List.copyOf(framesItems.get()), framesSearch.get(), framesEmpty.get(),
            framesRange.get(), framesHeight.get(), framesLimit.get());
    }

    private void updateFrameCatalog() {
        if (!framesEnabled.get() || mc.level == null || mc.player == null) {
            if (frameLevel != null) clearFrameCatalog();
            return;
        }
        if (frameLevel != mc.level) {
            clearFrameCatalog();
            frameLevel = mc.level;
        }
        frameTick++;
        FrameConfig config = currentFrameConfig();
        if (frameSnapshot != null && !frameSnapshot.config().equals(config)) {
            frameSnapshot = null;
            frameUntilScan = 0;
        }
        if (--frameUntilScan > 0) return;
        frameUntilScan = Math.max(1, framesInterval.get());
        sampleFrames(config);
    }

    private void sampleFrames(FrameConfig config) {
        frameCandidates.clear();
        Vec3 origin = mc.player.position();
        String[] terms = searchTerms(config.search());
        java.util.Set<net.minecraft.world.item.Item> selected = new java.util.HashSet<>(config.items());
        int limit = Math.clamp(config.limit(), 1, 256);
        int eligible = 0;
        for (Entity entity : frameLevel.entitiesForRendering()) {
            if (!(entity instanceof net.minecraft.world.entity.decoration.ItemFrame frame) || !isInspectable(entity)) continue;
            ItemStack stack = frame.getItem();
            if (!stack.isEmpty() && !selected.isEmpty() && !selected.contains(stack.getItem())) continue;
            double distance = entity.distanceToSqr(origin);
            if (!dropInRange(distance, entity.getY() - origin.y, config.range(), config.height())) continue;
            String id = frameItemId(stack);
            String name = stack.isEmpty() ? "Empty frame" : watchSafeText(stack.getHoverName().getString());
            if (!frameMatches(stack.isEmpty(), config.includeEmpty(), !selected.isEmpty(), name, id, terms)) continue;
            eligible++;
            if (frameCandidates.size() >= limit) {
                FramePoint last = frameCandidates.element();
                int cmp = Double.compare(distance, last.distanceSquared());
                if (cmp > 0 || cmp == 0 && entity.getUUID().compareTo(last.uuid()) >= 0) continue;
            }
            FramePoint point = new FramePoint(entity.getUUID(), entity.getId(), id, name, stack.isEmpty(),
                entity.getX(), entity.getY(), entity.getZ(), distance);
            if (!point.valid()) continue;
            if (frameCandidates.size() >= limit) frameCandidates.remove();
            frameCandidates.add(point);
        }
        List<FramePoint> points = new ArrayList<>(frameCandidates);
        points.sort(FRAME_NEAREST);
        frameCandidates.clear();
        frameSnapshot = new FrameSnapshot(frameLevel, config, List.copyOf(points), eligible, frameTick);
    }

    private static String frameItemId(ItemStack stack) {
        if (stack.isEmpty()) return "";
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "unknown" : key.toString();
    }

    private boolean frameSnapshotCurrent(FrameSnapshot snapshot) {
        return isActive() && framesEnabled.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == frameLevel
            && snapshot.config().equals(currentFrameConfig())
            && Math.max(0, frameTick - snapshot.tick()) <= Math.max(40L, framesInterval.get() * 2L);
    }

    private net.minecraft.world.entity.decoration.ItemFrame resolveFrame(ClientLevel level, FramePoint point) {
        if (level == null || level != mc.level || level != frameLevel || point == null) return null;
        Entity entity = level.getEntity(point.entityId());
        if (!(entity instanceof net.minecraft.world.entity.decoration.ItemFrame frame) || !isInspectable(entity)
            || !point.uuid().equals(entity.getUUID())) return null;
        return point.itemId().equals(frameItemId(frame.getItem())) ? frame : null;
    }

    private List<FramePoint> orderedFrames(List<FramePoint> source, Vec3 origin) {
        List<FramePoint> frames = new ArrayList<>(source);
        Comparator<FramePoint> nearest = Comparator
            .comparingDouble((FramePoint point) -> point.distanceSquared(origin.x, origin.y, origin.z))
            .thenComparing(FramePoint::uuid);
        frames.sort(switch (framesOrder.get()) {
            case Nearest, Count -> nearest;
            case Name -> Comparator.comparing(FramePoint::name, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
        });
        return frames;
    }

    private List<FrameGroup> orderedFrameGroups(List<FramePoint> points, Vec3 origin) {
        List<FrameGroup> groups = groupFrames(points);
        Comparator<FrameGroup> nearest = Comparator
            .comparingDouble((FrameGroup group) -> group.frames().stream()
                .mapToDouble(point -> point.distanceSquared(origin.x, origin.y, origin.z)).min().orElse(Double.POSITIVE_INFINITY))
            .thenComparing(FrameGroup::itemId);
        groups.sort(switch (framesOrder.get()) {
            case Nearest -> nearest;
            case Name -> Comparator.comparing(FrameGroup::label, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
            case Count -> Comparator.comparingInt(FrameGroup::count).reversed().thenComparing(nearest);
        });
        return groups;
    }

    private enum FrameView { Frames, Summary }

    private static final class FrameMenu {
        int page;
        FrameView view = FrameView.Frames;
    }

    private void addFrameBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Item Frames (client observations)"));
        WTable table = list.add(theme.table()).widget();
        FrameMenu menu = new FrameMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillFrameBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillFrameBrowser(theme, table, menu);
        };
        controls.add(theme.button("Frames / Summary")).widget().action = () -> {
            menu.view = menu.view == FrameView.Frames ? FrameView.Summary : FrameView.Frames;
            menu.page = 0;
            fillFrameBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh frames")).widget().action = () -> fillFrameBrowser(theme, table, menu);
        fillFrameBrowser(theme, table, menu);
    }

    private void fillFrameBrowser(GuiTheme theme, WTable table, FrameMenu menu) {
        table.clear();
        FrameSnapshot snapshot = frameSnapshot;
        if (!frameSnapshotCurrent(snapshot)) {
            table.add(theme.label("Enable Frame Catalog in a world and wait for a scan."));
            return;
        }
        Vec3 origin = mc.player.position();
        List<FramePoint> points = orderedFrames(snapshot.frames(), origin);
        List<FrameGroup> groups = menu.view == FrameView.Summary ? orderedFrameGroups(points, origin) : List.of();
        int total = menu.view == FrameView.Frames ? points.size() : groups.size();
        int size = framesPageSize.get();
        int pages = Math.max(1, (total + size - 1) / size);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(menu.view + " · " + total + " rows · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label(snapshot.frames().size() + "/" + snapshot.eligible() + " matching frames sampled"
            + " · " + rosterAge(Math.max(0, frameTick - snapshot.tick())) + " ago"));
        table.row();
        if (snapshot.truncated()) {
            table.add(theme.label("Sample limit reached; summaries may be incomplete."));
            table.row();
        }
        if (total == 0) {
            table.add(theme.label("No frames match the current filters."));
            return;
        }
        int start = menu.page * size;
        int end = Math.min(total, start + size);
        for (int i = start; i < end; i++) {
            if (menu.view == FrameView.Frames) addFrameRow(theme, table, snapshot, points.get(i));
            else addFrameGroupRow(theme, table, snapshot, groups.get(i));
        }
    }

    private void addFrameRow(GuiTheme theme, WTable table, FrameSnapshot snapshot, FramePoint point) {
        Vec3 origin = mc.player.position();
        table.add(theme.label(point.name() + " · " + distanceText(point.distanceSquared(origin.x, origin.y, origin.z))));
        table.row();
        table.add(theme.label((point.empty() ? "Empty frame" : point.itemId()) + " · sampled "
            + rosterAge(Math.max(0, frameTick - snapshot.tick())) + " ago"));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusFrame(snapshot, point);
        if (rosterEnabled.get()) {
            actions.add(theme.button("Track if loaded")).widget().action = () -> trackFrame(snapshot, point);
        }
        actions.add(theme.button("Copy XYZ")).widget().action = () -> copyFrame(snapshot, point);
        actions.add(theme.button("Save waypoint")).widget().action = () -> saveFrameWaypoint(snapshot, point);
        table.row();
    }

    private void addFrameGroupRow(GuiTheme theme, WTable table, FrameSnapshot snapshot, FrameGroup group) {
        table.add(theme.label(group.label() + " · " + group.count() + (group.count() == 1 ? " frame" : " frames")));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus nearest")).widget().action = () -> focusNearestFrame(snapshot, group);
        actions.add(theme.button("Copy nearest XYZ")).widget().action = () -> copyNearestFrame(snapshot, group);
        actions.add(theme.button("Save nearest")).widget().action = () -> saveNearestFrame(snapshot, group);
        table.row();
    }

    private boolean currentFramePoint(FrameSnapshot snapshot, FramePoint point) {
        return frameSnapshotCurrent(snapshot) && point != null && snapshot.frames().contains(point);
    }

    private void focusFrame(FrameSnapshot snapshot, FramePoint point) {
        if (!currentFramePoint(snapshot, point)) {
            warning("That frame observation expired. Refresh the list.");
            return;
        }
        Entity entity = resolveFrame(snapshot.level(), point);
        if (entity == null) {
            warning("That frame changed or is no longer loaded.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) {
            info("That frame is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private void trackFrame(FrameSnapshot snapshot, FramePoint point) {
        if (!currentFramePoint(snapshot, point) || !rosterEnabled.get()) {
            warning("That frame observation expired. Refresh the list.");
            return;
        }
        Entity entity = resolveFrame(snapshot.level(), point);
        if (entity == null) {
            warning("That frame changed or is no longer loaded.");
            return;
        }
        if (rosterLevel == snapshot.level() && rosterEntries.containsKey(point.uuid())) {
            info("That frame is already in the roster.");
            return;
        }
        toggleRosterEntity(entity);
    }

    private FramePoint nearestLoadedFrame(FrameSnapshot snapshot, FrameGroup group) {
        if (!frameSnapshotCurrent(snapshot)) return null;
        FramePoint closest = null;
        double best = Double.POSITIVE_INFINITY;
        Vec3 origin = mc.player.position();
        for (FramePoint point : group.frames()) {
            Entity frame = resolveFrame(snapshot.level(), point);
            if (frame == null) continue;
            double distance = frame.distanceToSqr(origin);
            if (distance < best) {
                best = distance;
                closest = point;
            }
        }
        return closest;
    }

    private void focusNearestFrame(FrameSnapshot snapshot, FrameGroup group) {
        FramePoint point = nearestLoadedFrame(snapshot, group);
        if (point == null) warning("No matching frame is currently loaded. Refresh the list.");
        else focusFrame(snapshot, point);
    }

    private void copyNearestFrame(FrameSnapshot snapshot, FrameGroup group) {
        FramePoint point = nearestLoadedFrame(snapshot, group);
        if (point == null) warning("No matching frame is currently loaded. Refresh the list.");
        else copyFrame(snapshot, point);
    }

    private void saveNearestFrame(FrameSnapshot snapshot, FrameGroup group) {
        FramePoint point = nearestLoadedFrame(snapshot, group);
        if (point == null) warning("No matching frame is currently loaded. Refresh the list.");
        else saveFrameWaypoint(snapshot, point);
    }

    private void copyFrame(FrameSnapshot snapshot, FramePoint point) {
        if (!currentFramePoint(snapshot, point)) {
            warning("That frame observation expired. Refresh the list.");
            return;
        }
        Entity frame = resolveFrame(snapshot.level(), point);
        if (frame == null) {
            warning("That frame changed or is no longer loaded.");
            return;
        }
        BlockPos pos = frame.blockPosition();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + snapshot.level().dimension().identifier() + ") - observed item frame");
        info("Copied the observed frame position.");
    }

    private void saveFrameWaypoint(FrameSnapshot snapshot, FramePoint point) {
        if (!currentFramePoint(snapshot, point)) {
            warning("That frame observation expired. Refresh the list.");
            return;
        }
        ClientLevel level = snapshot.level();
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        Entity frame = resolveFrame(level, point);
        if (frame == null) {
            warning("That frame changed or is no longer loaded.");
            return;
        }
        BlockPos pos = frame.blockPosition();
        String name = "Observed item frame";
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos)
                && waypoint.name.get().equals(name)) {
                info("This frame position is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the observed frame position at %s.", pos.toShortString());
    }

    private void drawFrameBoxes(Render3DEvent event) {
        FrameSnapshot snapshot = frameSnapshot;
        if (!framesBoxes.get() || !frameSnapshotCurrent(snapshot)) return;
        Color color = framesColor.get();
        if (color.a == 0) return;
        List<FramePoint> points = orderedFrames(snapshot.frames(), mc.player.position());
        int drawn = 0;
        for (FramePoint point : points) {
            if (drawn >= framesDisplayLimit.get()) break;
            Entity frame = resolveFrame(snapshot.level(), point);
            if (frame == null) continue;
            AABB box = frame.getBoundingBox().inflate(0.04);
            event.renderer.box(box, color, color, ShapeMode.Lines, 0);
            drawn++;
        }
    }

    @EventHandler
    private void onFrameLabels(Render2DEvent event) {
        FrameSnapshot snapshot = frameSnapshot;
        if (!framesLabels.get() || !showUtilityHud() || !frameSnapshotCurrent(snapshot)) return;
        Color color = framesColor.get();
        if (color.a == 0) return;
        frameEdgeHints.clear();
        frameLabelLayout.clear();
        WorldMarkerHudSpace.reserve(frameLabelLayout, event.graphics);
        reserveUtilityHud(frameLabelLayout, event);
        List<FramePoint> points = orderedFrames(snapshot.frames(), mc.player.position());
        HotbarBounds hotbar = framesEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int drawn = 0;
        frameLabelBatch.begin(event.graphics);
        for (FramePoint point : points) {
            if (drawn >= framesDisplayLimit.get()) break;
            var frame = resolveFrame(snapshot.level(), point);
            if (frame == null) continue;
            double x = frame.getX(), y = frame.getBoundingBox().maxY + 0.2, z = frame.getZ();
            boolean projected = NametagUtils.projectHudPoint(x, y, z, frameProjection);
            boolean edge = framesEdges.get() && NametagUtils.to2DPointEdge(projected, frameProjection,
                x, y, z, 12, frameEdgeAnchor, frameEdgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(frameEdgeAnchor, frameEdgeDirection);
                frameEdgeHints.add(new LastSeenEdge(frameEdgeAnchor.x, frameEdgeAnchor.y,
                    frameEdgeDirection.x, frameEdgeDirection.y));
                frameLabelPosition.set((frameEdgeAnchor.x - frameEdgeDirection.x * 16) * scale,
                    (frameEdgeAnchor.y - frameEdgeDirection.y * 16) * scale, 0);
            } else {
                if (!projected) continue;
                frameLabelPosition.set(x, y, z);
            }
            ItemStack stack = frame.getItem();
            String name = stack.isEmpty() ? "Empty frame" : watchSafeText(stack.getHoverName().getString());
            String label = name + " · frame · " + distanceText(frame.distanceToSqr(mc.player.position()));
            frameLabelBatch.add(frameLabelPosition, label, color, frameLabelLayout, edge);
            drawn++;
        }
        frameLabelBatch.end(event.graphics);
        if (frameEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (LastSeenEdge hint : frameEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(), color);
        }
        Renderer2D.COLOR.render();
    }


    public enum ProjectileOwnerFilter { All, Self, OtherKnown, Unknown }
    public enum ProjectileOrder { Nearest, Closing }

    record ProjectilePoint(UUID uuid, int entityId, String type, String owner, boolean ownerKnown, boolean ownerSelf,
                           double x, double y, double z, double distanceSquared, double closingSpeed) {
        boolean valid() {
            return uuid != null && type != null && owner != null && Double.isFinite(x) && Double.isFinite(y)
                && Double.isFinite(z) && Double.isFinite(distanceSquared) && distanceSquared >= 0
                && Double.isFinite(closingSpeed);
        }
    }

    record ProjectileConfig(int range, int height, String search, ProjectileOwnerFilter owner,
                            boolean onlyClosing, int limit) {}

    record ProjectileSnapshot(ClientLevel level, ProjectileConfig config, List<ProjectilePoint> points,
                              int eligible, long tick) {
        boolean truncated() {
            return eligible > points.size();
        }
    }

    record ProjectileTrailPoint(double x, double y, double z, long tick) {}

    /**
     * Velocity is reported as relative closing speed, not an impact prediction.
     * Gravity, collisions, corrections, and future player movement remain unknown.
     */
    static double projectileClosingSpeed(double dx, double dy, double dz, double vx, double vy, double vz) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)
            || !Double.isFinite(vx) || !Double.isFinite(vy) || !Double.isFinite(vz)) return Double.NaN;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!Double.isFinite(distance)) return Double.NaN;
        if (distance < 0.001) return 0;
        return -20.0 * (dx * vx + dy * vy + dz * vz) / distance;
    }

    static boolean projectileOwnerMatches(ProjectileOwnerFilter filter, boolean known, boolean self) {
        return switch (filter) {
            case All -> true;
            case Self -> known && self;
            case OtherKnown -> known && !self;
            case Unknown -> !known;
        };
    }

    static String projectileMotionText(double speed) {
        if (!Double.isFinite(speed)) return "motion unknown";
        if (Math.abs(speed) < 0.1) return "steady range";
        return String.format(Locale.ROOT, "%.1f blocks/s %s", Math.abs(speed), speed > 0 ? "closer" : "farther");
    }

    /**
     * Histories keep only sampled positions. A large step or a reused numeric ID
     * starts a fresh path; disappearance removes it without inferring an impact.
     */
    static final class ProjectileTrailStore {
        private static final int MAX_TRACKS = 128;
        private static final int MAX_POINTS = 24;
        private static final class Track {
            final java.util.ArrayDeque<ProjectileTrailPoint> points = new java.util.ArrayDeque<>();
            int entityId;
        }
        private final java.util.Map<UUID, Track> tracks = new java.util.HashMap<>();

        void update(List<ProjectilePoint> points, long tick, long lifetime) {
            java.util.Set<UUID> seen = new java.util.HashSet<>();
            for (ProjectilePoint point : points) if (point != null && point.valid()) seen.add(point.uuid());
            tracks.keySet().retainAll(seen);
            seen.clear();
            for (ProjectilePoint point : points) {
                if (point == null || !point.valid() || !seen.add(point.uuid())) continue;
                Track track = tracks.get(point.uuid());
                if (track == null) {
                    if (tracks.size() >= MAX_TRACKS) continue;
                    track = new Track();
                    track.entityId = point.entityId();
                    tracks.put(point.uuid(), track);
                }
                if (track.entityId != point.entityId()) {
                    track.points.clear();
                    track.entityId = point.entityId();
                }
                ProjectileTrailPoint last = track.points.peekLast();
                if (last != null) {
                    double dx = point.x() - last.x(), dy = point.y() - last.y(), dz = point.z() - last.z();
                    if (tick <= last.tick() || tick - last.tick() > 40 || dx * dx + dy * dy + dz * dz > 64) {
                        track.points.clear();
                    }
                }
                track.points.addLast(new ProjectileTrailPoint(point.x(), point.y(), point.z(), tick));
                while (track.points.size() > MAX_POINTS) track.points.removeFirst();
            }
            tracks.keySet().retainAll(seen);
            prune(tick, lifetime);
        }

        void prune(long tick, long lifetime) {
            long age = Math.max(1, lifetime);
            for (Track track : tracks.values()) {
                while (!track.points.isEmpty() && Math.max(0, tick - track.points.peekFirst().tick()) >= age) {
                    track.points.removeFirst();
                }
            }
        }

        Iterable<ProjectileTrailPoint> points(UUID uuid) {
            Track track = tracks.get(uuid);
            return track == null ? List.of() : track.points;
        }

        int size() {
            return tracks.size();
        }

        void clear() {
            tracks.clear();
        }
    }

    static final class ProjectileArrivals {
        private final java.util.Set<UUID> previous = new java.util.HashSet<>();
        private boolean primed;

        int observe(List<ProjectilePoint> points) {
            java.util.Set<UUID> current = new java.util.HashSet<>();
            for (ProjectilePoint point : points) if (point != null && point.valid()) current.add(point.uuid());
            int arrivals = 0;
            if (primed) for (UUID id : current) if (!previous.contains(id)) arrivals++;
            previous.clear();
            previous.addAll(current);
            primed = true;
            return arrivals;
        }

        void clear() {
            previous.clear();
            primed = false;
        }
    }

    private static final Comparator<ProjectilePoint> PROJECTILE_NEAREST = Comparator
        .comparingDouble((ProjectilePoint point) -> point.distanceSquared()).thenComparing(ProjectilePoint::uuid);
    private final PriorityQueue<ProjectilePoint> projectileCandidates = new PriorityQueue<>(PROJECTILE_NEAREST.reversed());
    private final ProjectileTrailStore projectileTrailStore = new ProjectileTrailStore();
    private final ProjectileArrivals projectileArrivals = new ProjectileArrivals();
    private final WorldMarkerLabelLayout projectileLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch projectileLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d projectileLabelPosition = new Vector3d();
    private final Vector3d projectileProjection = new Vector3d();
    private final Vector2d projectileEdgeAnchor = new Vector2d();
    private final Vector2d projectileEdgeDirection = new Vector2d();
    private final List<LastSeenEdge> projectileEdgeHints = new ArrayList<>();
    private final Color projectileTrailColor = new Color();
    private ClientLevel projectileLevel;
    private ProjectileSnapshot projectileSnapshot;
    private long projectileTick;
    private int projectileUntilScan;
    private boolean projectileAlertSent;
    private long projectileLastAlert;

    private void clearProjectileMonitor() {
        projectileCandidates.clear();
        projectileTrailStore.clear();
        projectileArrivals.clear();
        projectileEdgeHints.clear();
        projectileLevel = null;
        projectileSnapshot = null;
        projectileTick = 0;
        projectileUntilScan = 0;
        projectileAlertSent = false;
        projectileLastAlert = 0;
    }

    private ProjectileConfig currentProjectileConfig() {
        return new ProjectileConfig(projectileRange.get(), projectileHeight.get(), projectileSearch.get(),
            projectileOwnerFilter.get(), projectileOnlyClosing.get(), projectileLimit.get());
    }

    private void updateProjectileMonitor() {
        if (!projectileMonitor.get() || mc.level == null || mc.player == null) {
            if (projectileLevel != null) clearProjectileMonitor();
            return;
        }
        if (projectileLevel != mc.level) {
            clearProjectileMonitor();
            projectileLevel = mc.level;
        }
        projectileTick++;
        ProjectileConfig config = currentProjectileConfig();
        if (projectileSnapshot != null && !projectileSnapshot.config().equals(config)) {
            projectileTrailStore.clear();
            projectileArrivals.clear();
            projectileSnapshot = null;
            projectileUntilScan = 0;
            projectileAlertSent = false;
        }
        if (!projectileTrails.get()) projectileTrailStore.clear();
        else projectileTrailStore.prune(projectileTick, projectileTrailSeconds.get() * 20L);
        if (--projectileUntilScan > 0) return;
        projectileUntilScan = Math.max(1, projectileInterval.get());
        sampleProjectiles(config);
    }

    private void sampleProjectiles(ProjectileConfig config) {
        projectileCandidates.clear();
        Vec3 origin = mc.player.position();
        Vec3 playerVelocity = mc.player.getDeltaMovement();
        String[] terms = searchTerms(config.search());
        int limit = Math.clamp(config.limit(), 1, 128);
        int eligible = 0;
        for (Entity entity : projectileLevel.entitiesForRendering()) {
            if (!(entity instanceof net.minecraft.world.entity.projectile.Projectile projectile) || !isInspectable(entity)) continue;
            double dx = entity.getX() - origin.x;
            double dy = entity.getY() - origin.y;
            double dz = entity.getZ() - origin.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (!dropInRange(distance, dy, config.range(), config.height())) continue;
            Entity owner = projectile.getOwner();
            boolean known = owner != null && !owner.isRemoved() && owner.level() == projectileLevel;
            boolean self = known && owner.getUUID().equals(mc.player.getUUID());
            if (!projectileOwnerMatches(config.owner(), known, self)) continue;
            String ownerName = known ? watchSafeText(owner.getName().getString()) : "Unknown owner";
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            String type = key == null ? "projectile" : watchSafeText(key.getPath().replace('_', ' '));
            if (!matchesDropTerms(type, ownerName, terms)) continue;
            Vec3 velocity = entity.getDeltaMovement();
            double closing = projectileClosingSpeed(dx, dy, dz, velocity.x - playerVelocity.x,
                velocity.y - playerVelocity.y, velocity.z - playerVelocity.z);
            if (!Double.isFinite(closing) || config.onlyClosing() && closing <= 0) continue;
            eligible++;
            if (projectileCandidates.size() >= limit) {
                ProjectilePoint last = projectileCandidates.element();
                int cmp = Double.compare(distance, last.distanceSquared());
                if (cmp > 0 || cmp == 0 && entity.getUUID().compareTo(last.uuid()) >= 0) continue;
            }
            ProjectilePoint point = new ProjectilePoint(entity.getUUID(), entity.getId(), type, ownerName, known, self,
                entity.getX(), entity.getY(), entity.getZ(), distance, closing);
            if (!point.valid()) continue;
            if (projectileCandidates.size() >= limit) projectileCandidates.remove();
            projectileCandidates.add(point);
        }
        List<ProjectilePoint> points = new ArrayList<>(projectileCandidates);
        points.sort(PROJECTILE_NEAREST);
        projectileCandidates.clear();
        if (projectileTrails.get()) projectileTrailStore.update(points, projectileTick, projectileTrailSeconds.get() * 20L);
        notifyProjectileArrivals(projectileArrivals.observe(points));
        projectileSnapshot = new ProjectileSnapshot(projectileLevel, config, List.copyOf(points), eligible, projectileTick);
    }

    private void notifyProjectileArrivals(int arrivals) {
        if (arrivals == 0 || (!projectileChat.get() && !projectileSound.get())) return;
        if (projectileAlertSent && projectileTick - projectileLastAlert < projectileCooldown.get() * 20L) return;
        projectileAlertSent = true;
        projectileLastAlert = projectileTick;
        if (projectileChat.get()) info("%d %s entered the projectile sample.", arrivals,
            arrivals == 1 ? "projectile" : "projectiles");
        if (projectileSound.get()) {
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME, 1.1f, 0.5f));
        }
    }

    private boolean projectileSnapshotCurrent(ProjectileSnapshot snapshot) {
        return isActive() && projectileMonitor.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == projectileLevel
            && snapshot.config().equals(currentProjectileConfig())
            && Math.max(0, projectileTick - snapshot.tick()) <= Math.max(40L, projectileInterval.get() * 2L);
    }

    private net.minecraft.world.entity.projectile.Projectile resolveProjectile(ClientLevel level, ProjectilePoint point) {
        if (level == null || level != mc.level || level != projectileLevel || point == null) return null;
        Entity entity = level.getEntity(point.entityId());
        return entity instanceof net.minecraft.world.entity.projectile.Projectile projectile && isInspectable(entity)
            && point.uuid().equals(entity.getUUID()) ? projectile : null;
    }

    private List<ProjectilePoint> orderedProjectiles(List<ProjectilePoint> source, Vec3 origin) {
        List<ProjectilePoint> points = new ArrayList<>(source);
        Comparator<ProjectilePoint> nearest = Comparator.comparingDouble((ProjectilePoint point) -> {
            double dx = point.x() - origin.x, dy = point.y() - origin.y, dz = point.z() - origin.z;
            return dx * dx + dy * dy + dz * dz;
        }).thenComparing(ProjectilePoint::uuid);
        points.sort(projectileOrder.get() == ProjectileOrder.Closing
            ? Comparator.comparingDouble(ProjectilePoint::closingSpeed).reversed().thenComparing(nearest) : nearest);
        return points;
    }

    private static final class ProjectileMenu {
        int page;
    }

    private void addProjectileBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Projectile Monitor (observed motion)"));
        WTable table = list.add(theme.table()).widget();
        ProjectileMenu menu = new ProjectileMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillProjectileBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillProjectileBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh projectiles")).widget().action = () -> fillProjectileBrowser(theme, table, menu);
        fillProjectileBrowser(theme, table, menu);
    }

    private void fillProjectileBrowser(GuiTheme theme, WTable table, ProjectileMenu menu) {
        table.clear();
        ProjectileSnapshot snapshot = projectileSnapshot;
        if (!projectileSnapshotCurrent(snapshot)) {
            table.add(theme.label("Enable Projectile Monitor in a world and wait for a scan."));
            return;
        }
        List<ProjectilePoint> points = orderedProjectiles(snapshot.points(), mc.player.position());
        int perPage = projectilePageSize.get();
        int pages = Math.max(1, (points.size() + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(points.size() + "/" + snapshot.eligible() + " sampled · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label("Velocity is observed, not a collision prediction."));
        table.row();
        if (snapshot.truncated()) {
            table.add(theme.label("Sample limit reached; more projectiles may be loaded."));
            table.row();
        }
        if (points.isEmpty()) {
            table.add(theme.label("No projectiles match the current filters."));
            return;
        }
        int start = menu.page * perPage;
        int end = Math.min(points.size(), start + perPage);
        for (int i = start; i < end; i++) addProjectileRow(theme, table, snapshot, points.get(i));
    }

    private void addProjectileRow(GuiTheme theme, WTable table, ProjectileSnapshot snapshot, ProjectilePoint point) {
        table.add(theme.label(point.type() + " · " + projectileDistance(point) + " · " + point.owner()));
        table.row();
        table.add(theme.label(projectileMotionText(point.closingSpeed()) + " · sampled "
            + rosterAge(Math.max(0, projectileTick - snapshot.tick())) + " ago"));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusProjectile(snapshot, point);
        actions.add(theme.button("Copy XYZ")).widget().action = () -> copyProjectile(snapshot, point);
        actions.add(theme.button("Save observation")).widget().action = () -> saveProjectileWaypoint(snapshot, point);
        table.row();
    }

    private String projectileDistance(ProjectilePoint point) {
        Vec3 origin = mc.player.position();
        double dx = point.x() - origin.x, dy = point.y() - origin.y, dz = point.z() - origin.z;
        return distanceText(dx * dx + dy * dy + dz * dz);
    }

    private boolean currentProjectilePoint(ProjectileSnapshot snapshot, ProjectilePoint point) {
        return projectileSnapshotCurrent(snapshot) && point != null && snapshot.points().contains(point);
    }

    private void focusProjectile(ProjectileSnapshot snapshot, ProjectilePoint point) {
        if (!currentProjectilePoint(snapshot, point)) {
            warning("That projectile observation expired. Refresh the list.");
            return;
        }
        Entity entity = resolveProjectile(snapshot.level(), point);
        if (entity == null) {
            warning("That projectile is no longer loaded.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) {
            info("That projectile is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private void copyProjectile(ProjectileSnapshot snapshot, ProjectilePoint point) {
        if (!currentProjectilePoint(snapshot, point)) {
            warning("That projectile observation expired. Refresh the list.");
            return;
        }
        Entity entity = resolveProjectile(snapshot.level(), point);
        if (entity == null) {
            warning("That projectile is no longer loaded.");
            return;
        }
        BlockPos pos = entity.blockPosition();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + snapshot.level().dimension().identifier() + ") - observed projectile; it may move");
        info("Copied the observed projectile position.");
    }

    private void saveProjectileWaypoint(ProjectileSnapshot snapshot, ProjectilePoint point) {
        if (!currentProjectilePoint(snapshot, point)) {
            warning("That projectile observation expired. Refresh the list.");
            return;
        }
        ClientLevel level = snapshot.level();
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        Entity entity = resolveProjectile(level, point);
        if (entity == null) {
            warning("That projectile is no longer loaded.");
            return;
        }
        BlockPos pos = entity.blockPosition();
        var dimension = PlayerUtils.getDimension();
        String name = "Observed projectile";
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos) && waypoint.name.get().equals(name)) {
                info("This observation is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the observed projectile position at %s.", pos.toShortString());
    }

    private void drawProjectileBoxes(Render3DEvent event) {
        ProjectileSnapshot snapshot = projectileSnapshot;
        if (!projectileBoxes.get() || !projectileSnapshotCurrent(snapshot)) return;
        Color color = projectileColor.get();
        if (color.a == 0) return;
        int drawn = 0;
        for (ProjectilePoint point : orderedProjectiles(snapshot.points(), mc.player.position())) {
            if (drawn >= projectileDisplayLimit.get()) break;
            Entity entity = resolveProjectile(snapshot.level(), point);
            if (entity == null) continue;
            double dx = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
            double dy = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
            double dz = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();
            AABB box = entity.getBoundingBox().inflate(0.08);
            event.renderer.box(box.minX + dx, box.minY + dy, box.minZ + dz,
                box.maxX + dx, box.maxY + dy, box.maxZ + dz, color, color, ShapeMode.Lines, 0);
            drawn++;
        }
    }

    private void drawProjectileTrails(Render3DEvent event) {
        ProjectileSnapshot snapshot = projectileSnapshot;
        if (!projectileTrails.get() || !projectileSnapshotCurrent(snapshot)) return;
        Color color = projectileColor.get();
        long lifetime = projectileTrailSeconds.get() * 20L;
        int drawn = 0;
        for (ProjectilePoint point : orderedProjectiles(snapshot.points(), mc.player.position())) {
            if (drawn >= projectileDisplayLimit.get()) break;
            if (resolveProjectile(snapshot.level(), point) == null) continue;
            ProjectileTrailPoint previous = null;
            for (ProjectileTrailPoint current : projectileTrailStore.points(point.uuid())) {
                if (previous != null) {
                    double fraction = Math.max(0, 1 - Math.max(0, projectileTick - current.tick()) / (double) lifetime);
                    projectileTrailColor.set(color).a((int) Math.round(color.a * fraction));
                    if (projectileTrailColor.a > 0) event.renderer.line(previous.x(), previous.y(), previous.z(),
                        current.x(), current.y(), current.z(), projectileTrailColor);
                }
                previous = current;
            }
            drawn++;
        }
    }

    @EventHandler
    private void onProjectileLabels(Render2DEvent event) {
        ProjectileSnapshot snapshot = projectileSnapshot;
        if (!projectileLabels.get() || !showUtilityHud() || !projectileSnapshotCurrent(snapshot)) return;
        Color color = projectileColor.get();
        if (color.a == 0) return;
        projectileEdgeHints.clear();
        projectileLabelLayout.clear();
        WorldMarkerHudSpace.reserve(projectileLabelLayout, event.graphics);
        reserveUtilityHud(projectileLabelLayout, event);
        HotbarBounds hotbar = projectileEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int drawn = 0;
        projectileLabelBatch.begin(event.graphics);
        for (ProjectilePoint point : orderedProjectiles(snapshot.points(), mc.player.position())) {
            if (drawn >= projectileDisplayLimit.get()) break;
            Entity entity = resolveProjectile(snapshot.level(), point);
            if (entity == null) continue;
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX());
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) + entity.getBbHeight() + 0.2;
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ());
            boolean projected = NametagUtils.projectHudPoint(x, y, z, projectileProjection);
            boolean edge = projectileEdges.get() && NametagUtils.to2DPointEdge(projected, projectileProjection,
                x, y, z, 12, projectileEdgeAnchor, projectileEdgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(projectileEdgeAnchor, projectileEdgeDirection);
                projectileEdgeHints.add(new LastSeenEdge(projectileEdgeAnchor.x, projectileEdgeAnchor.y,
                    projectileEdgeDirection.x, projectileEdgeDirection.y));
                projectileLabelPosition.set((projectileEdgeAnchor.x - projectileEdgeDirection.x * 16) * scale,
                    (projectileEdgeAnchor.y - projectileEdgeDirection.y * 16) * scale, 0);
            } else {
                if (!projected) continue;
                projectileLabelPosition.set(x, y, z);
            }
            String label = point.type() + " · " + point.owner() + " · " + projectileDistance(point)
                + " · " + projectileMotionText(point.closingSpeed());
            projectileLabelBatch.add(projectileLabelPosition, label, color, projectileLabelLayout, edge);
            drawn++;
        }
        projectileLabelBatch.end(event.graphics);
        if (projectileEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (LastSeenEdge hint : projectileEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(), color);
        }
        Renderer2D.COLOR.render();
    }

    public enum GearSlotFilter { All, MainHand, OffHand, Head, Chest, Legs, Feet }
    public enum GearOrder { Nearest, EntityName, ItemName }

    record GearPiece(GearSlotFilter slot, String itemId, String name, int count) {
        boolean valid() {
            return slot != null && slot != GearSlotFilter.All && itemId != null && !itemId.isBlank()
                && name != null && count > 0;
        }
    }

    record GearPoint(UUID uuid, int entityId, String name, String type, double x, double y, double z,
                     double distanceSquared, List<GearPiece> pieces) {
        boolean valid() {
            if (uuid == null || name == null || type == null || !Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(z) || !Double.isFinite(distanceSquared) || distanceSquared < 0
                || pieces == null || pieces.isEmpty()) return false;
            for (GearPiece piece : pieces) if (piece == null || !piece.valid()) return false;
            return true;
        }

        double distanceSquared(double x, double y, double z) {
            double dx = this.x - x;
            double dy = this.y - y;
            double dz = this.z - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    record GearMatch(GearPoint owner, GearPiece piece) {}
    record GearGroup(String itemId, List<GearMatch> matches, int owners) {}

    record GearConfig(WatchKind kind, boolean selected, boolean ignoreFriends, int selectedHash,
                      List<net.minecraft.world.item.Item> items, GearSlotFilter slot, String search,
                      int range, int height, int limit) {}

    record GearSnapshot(ClientLevel level, GearConfig config, List<GearPoint> points, int eligible, long tick) {
        boolean truncated() {
            return eligible > points.size();
        }
    }

    static String gearSlotText(GearSlotFilter slot) {
        return switch (slot) {
            case All -> "All slots";
            case MainHand -> "Main hand";
            case OffHand -> "Off hand";
            case Head -> "Head";
            case Chest -> "Chest";
            case Legs -> "Legs";
            case Feet -> "Feet";
        };
    }

    static boolean gearMatches(String entityName, String entityType, GearPiece piece, String[] terms,
                               GearSlotFilter selectedSlot) {
        if (piece == null || !piece.valid() || entityName == null || entityType == null || terms == null) return false;
        if (selectedSlot != GearSlotFilter.All && selectedSlot != piece.slot()) return false;
        String text = (entityName + " " + entityType + " " + piece.name() + " " + piece.itemId()
            + " " + gearSlotText(piece.slot())).toLowerCase(Locale.ROOT);
        for (String term : terms) if (!term.isEmpty() && !text.contains(term.toLowerCase(Locale.ROOT))) return false;
        return true;
    }

    /**
     * Group by registry ID. Distinct owners are counted once even when they
     * wear the same item in multiple slots; slot observations remain separate.
     */
    static List<GearGroup> groupGear(List<GearPoint> points) {
        java.util.Map<String, List<GearMatch>> grouped = new LinkedHashMap<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (GearPoint point : points) {
            if (point == null || !point.valid() || !seen.add(point.uuid())) continue;
            for (GearPiece piece : point.pieces()) {
                grouped.computeIfAbsent(piece.itemId(), ignored -> new ArrayList<>()).add(new GearMatch(point, piece));
            }
        }
        List<GearGroup> groups = new ArrayList<>(grouped.size());
        for (var entry : grouped.entrySet()) {
            List<GearMatch> matches = entry.getValue();
            java.util.Set<UUID> owners = new java.util.HashSet<>();
            for (GearMatch match : matches) owners.add(match.owner().uuid());
            groups.add(new GearGroup(entry.getKey(), List.copyOf(matches), owners.size()));
        }
        return groups;
    }

    private static final Comparator<GearPoint> GEAR_NEAREST = Comparator
        .comparingDouble((GearPoint point) -> point.distanceSquared()).thenComparing(GearPoint::uuid);
    private final PriorityQueue<GearPoint> gearCandidates = new PriorityQueue<>(GEAR_NEAREST.reversed());
    private final WorldMarkerLabelLayout gearLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch gearLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d gearLabelPosition = new Vector3d();
    private final Vector3d gearProjection = new Vector3d();
    private final Vector2d gearEdgeAnchor = new Vector2d();
    private final Vector2d gearEdgeDirection = new Vector2d();
    private final List<LastSeenEdge> gearEdgeHints = new ArrayList<>();
    private ClientLevel gearLevel;
    private GearSnapshot gearSnapshot;
    private long gearTick;
    private int gearUntilScan;

    private void clearGearCatalog() {
        gearCandidates.clear();
        gearEdgeHints.clear();
        gearLevel = null;
        gearSnapshot = null;
        gearTick = 0;
        gearUntilScan = 0;
    }

    private GearConfig currentGearConfig() {
        return new GearConfig(gearKind.get(), gearSelected.get(), gearIgnoreFriends.get(),
            gearSelected.get() ? entities.get().hashCode() : 0, List.copyOf(gearItems.get()),
            gearSlot.get(), gearSearch.get(), gearRange.get(), gearHeight.get(), gearLimit.get());
    }

    private GearConfig prepareGearScan() {
        if (!gearEnabled.get() || mc.level == null || mc.player == null) {
            if (gearLevel != null) clearGearCatalog();
            return null;
        }
        if (gearLevel != mc.level) {
            clearGearCatalog();
            gearLevel = mc.level;
        }
        gearTick++;
        GearConfig config = currentGearConfig();
        if (gearSnapshot != null && !gearSnapshot.config().equals(config)) {
            gearSnapshot = null;
            gearUntilScan = 0;
        }
        if (--gearUntilScan > 0) return null;
        gearUntilScan = Math.max(1, gearInterval.get());
        return config;
    }

    private final class GearScan implements java.util.function.Consumer<Entity> {
        private final GearConfig config;
        private final Vec3 origin;
        private final String[] terms;
        private final Set<net.minecraft.world.item.Item> selected;
        private final int limit;
        private int eligible;

        private GearScan(GearConfig config, Vec3 origin) {
            this.config = config;
            this.origin = origin;
            terms = searchTerms(config.search());
            selected = new java.util.HashSet<>(config.items());
            limit = Math.clamp(config.limit(), 1, 128);
            gearCandidates.clear();
        }

        @Override
        public void accept(Entity entity) {
            if (!(entity instanceof LivingEntity living)
                || !matchesLivingSelection(living, config.kind(), config.selected(), config.ignoreFriends())) return;
            double distance = entity.distanceToSqr(origin);
            if (!dropInRange(distance, entity.getY() - origin.y, config.range(), config.height())) return;
            String name = watchSafeText(entity.getName().getString());
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            String type = key == null ? "entity" : watchSafeText(key.getPath());
            List<GearPiece> pieces = observeGearPieces(living, name, type, config.slot(), selected, terms);
            if (pieces.isEmpty()) return;
            eligible++;
            if (gearCandidates.size() >= limit) {
                GearPoint last = gearCandidates.element();
                int cmp = Double.compare(distance, last.distanceSquared());
                if (cmp > 0 || cmp == 0 && entity.getUUID().compareTo(last.uuid()) >= 0) return;
            }
            GearPoint point = new GearPoint(entity.getUUID(), entity.getId(), name, type,
                entity.getX(), entity.getY(), entity.getZ(), distance, List.copyOf(pieces));
            if (!point.valid()) return;
            if (gearCandidates.size() >= limit) gearCandidates.remove();
            gearCandidates.add(point);
        }

        private void finish() {
            List<GearPoint> points = new ArrayList<>(gearCandidates);
            points.sort(GEAR_NEAREST);
            gearCandidates.clear();
            gearSnapshot = new GearSnapshot(gearLevel, config, List.copyOf(points), eligible, gearTick);
        }
    }

    private static List<GearPiece> observeGearPieces(LivingEntity entity, String name, String type,
                                                     GearSlotFilter filter, java.util.Set<net.minecraft.world.item.Item> selected,
                                                     String[] terms) {
        List<GearPiece> pieces = new ArrayList<>(6);
        addGearPiece(pieces, GearSlotFilter.MainHand, entity.getMainHandItem(), name, type, filter, selected, terms);
        addGearPiece(pieces, GearSlotFilter.OffHand, entity.getOffhandItem(), name, type, filter, selected, terms);
        addGearPiece(pieces, GearSlotFilter.Head, entity.getItemBySlot(EquipmentSlot.HEAD), name, type, filter, selected, terms);
        addGearPiece(pieces, GearSlotFilter.Chest, entity.getItemBySlot(EquipmentSlot.CHEST), name, type, filter, selected, terms);
        addGearPiece(pieces, GearSlotFilter.Legs, entity.getItemBySlot(EquipmentSlot.LEGS), name, type, filter, selected, terms);
        addGearPiece(pieces, GearSlotFilter.Feet, entity.getItemBySlot(EquipmentSlot.FEET), name, type, filter, selected, terms);
        return pieces;
    }

    private static void addGearPiece(List<GearPiece> pieces, GearSlotFilter slot, ItemStack stack,
                                     String entityName, String type, GearSlotFilter filter,
                                     java.util.Set<net.minecraft.world.item.Item> selected, String[] terms) {
        if (stack.isEmpty() || filter != GearSlotFilter.All && filter != slot) return;
        if (!selected.isEmpty() && !selected.contains(stack.getItem())) return;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key == null) return;
        GearPiece piece = new GearPiece(slot, key.toString(), watchSafeText(stack.getHoverName().getString()), stack.getCount());
        if (gearMatches(entityName, type, piece, terms, filter)) pieces.add(piece);
    }

    private boolean gearSnapshotCurrent(GearSnapshot snapshot) {
        return isActive() && gearEnabled.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == gearLevel
            && snapshot.config().equals(currentGearConfig())
            && Math.max(0, gearTick - snapshot.tick()) <= Math.max(40L, gearInterval.get() * 2L);
    }

    private LivingEntity resolveGearOwner(ClientLevel level, GearPoint point) {
        if (level == null || level != mc.level || level != gearLevel || point == null) return null;
        Entity entity = level.getEntity(point.entityId());
        return entity instanceof LivingEntity living && isInspectable(entity) && point.uuid().equals(entity.getUUID())
            ? living : null;
    }

    private static ItemStack gearItemInSlot(LivingEntity entity, GearSlotFilter slot) {
        return switch (slot) {
            case MainHand -> entity.getMainHandItem();
            case OffHand -> entity.getOffhandItem();
            case Head -> entity.getItemBySlot(EquipmentSlot.HEAD);
            case Chest -> entity.getItemBySlot(EquipmentSlot.CHEST);
            case Legs -> entity.getItemBySlot(EquipmentSlot.LEGS);
            case Feet -> entity.getItemBySlot(EquipmentSlot.FEET);
            case All -> ItemStack.EMPTY;
        };
    }

    private static boolean gearPieceStillMatches(LivingEntity entity, GearPiece piece) {
        ItemStack stack = gearItemInSlot(entity, piece.slot());
        if (stack.isEmpty()) return false;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key != null && piece.itemId().equals(key.toString());
    }

    private List<GearPiece> currentGearPieces(LivingEntity entity, GearPoint point) {
        List<GearPiece> current = new ArrayList<>(point.pieces().size());
        String[] terms = searchTerms(gearSearch.get());
        String name = watchSafeText(entity.getName().getString());
        for (GearPiece piece : point.pieces()) {
            if (!gearPieceStillMatches(entity, piece)) continue;
            ItemStack stack = gearItemInSlot(entity, piece.slot());
            GearPiece refreshed = new GearPiece(piece.slot(), piece.itemId(),
                watchSafeText(stack.getHoverName().getString()), stack.getCount());
            if (gearMatches(name, point.type(), refreshed, terms, gearSlot.get())) current.add(refreshed);
        }
        return current;
    }

    private List<GearPoint> orderedGear(List<GearPoint> source, Vec3 origin) {
        List<GearPoint> points = new ArrayList<>(source);
        Comparator<GearPoint> nearest = Comparator
            .comparingDouble((GearPoint point) -> point.distanceSquared(origin.x, origin.y, origin.z))
            .thenComparing(GearPoint::uuid);
        points.sort(switch (gearOrder.get()) {
            case Nearest -> nearest;
            case EntityName -> Comparator.comparing(GearPoint::name, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
            case ItemName -> Comparator.comparing((GearPoint point) -> point.pieces().getFirst().name(),
                String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
        });
        return points;
    }

    private List<GearGroup> orderedGearGroups(List<GearPoint> points, Vec3 origin) {
        List<GearGroup> groups = groupGear(points);
        Comparator<GearGroup> nearest = Comparator
            .comparingDouble((GearGroup group) -> group.matches().stream()
                .mapToDouble(match -> match.owner().distanceSquared(origin.x, origin.y, origin.z))
                .min().orElse(Double.POSITIVE_INFINITY)).thenComparing(GearGroup::itemId);
        groups.sort(gearOrder.get() == GearOrder.ItemName
            ? Comparator.comparing(GearGroup::itemId, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest) : nearest);
        return groups;
    }

    private static String gearPiecesText(List<GearPiece> pieces, int maximum) {
        StringBuilder text = new StringBuilder();
        int count = Math.min(Math.max(0, maximum), pieces.size());
        for (int i = 0; i < count; i++) {
            GearPiece piece = pieces.get(i);
            if (i > 0) text.append(" · ");
            text.append(gearSlotText(piece.slot())).append(": ").append(piece.name());
            if (piece.count() > 1) text.append(" × ").append(piece.count());
        }
        if (pieces.size() > count) text.append(" +").append(pieces.size() - count);
        return text.toString();
    }

    private enum GearView { Entities, Items }

    private static final class GearMenu {
        int page;
        GearView view = GearView.Entities;
    }

    private void addGearBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Equipment Catalog (observed slots)"));
        WTable table = list.add(theme.table()).widget();
        GearMenu menu = new GearMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillGearBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillGearBrowser(theme, table, menu);
        };
        controls.add(theme.button("Entities / Items")).widget().action = () -> {
            menu.view = menu.view == GearView.Entities ? GearView.Items : GearView.Entities;
            menu.page = 0;
            fillGearBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh equipment")).widget().action = () -> fillGearBrowser(theme, table, menu);
        fillGearBrowser(theme, table, menu);
    }

    private void fillGearBrowser(GuiTheme theme, WTable table, GearMenu menu) {
        table.clear();
        GearSnapshot snapshot = gearSnapshot;
        if (!gearSnapshotCurrent(snapshot)) {
            table.add(theme.label("Enable Equipment Catalog in a world and wait for a scan."));
            return;
        }
        Vec3 origin = mc.player.position();
        List<GearPoint> points = orderedGear(snapshot.points(), origin);
        List<GearGroup> groups = menu.view == GearView.Items ? orderedGearGroups(points, origin) : List.of();
        int total = menu.view == GearView.Entities ? points.size() : groups.size();
        int perPage = gearPageSize.get();
        int pages = Math.max(1, (total + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(menu.view + " · " + total + " rows · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label(snapshot.points().size() + "/" + snapshot.eligible() + " matching entities sampled · "
            + rosterAge(Math.max(0, gearTick - snapshot.tick())) + " ago"));
        table.row();
        if (snapshot.truncated()) {
            table.add(theme.label("Sample limit reached; equipment summaries may be incomplete."));
            table.row();
        }
        if (total == 0) {
            table.add(theme.label("No observed equipment matches the current filters."));
            return;
        }
        int start = menu.page * perPage;
        int end = Math.min(total, start + perPage);
        for (int i = start; i < end; i++) {
            if (menu.view == GearView.Entities) addGearRow(theme, table, snapshot, points.get(i));
            else addGearGroupRow(theme, table, snapshot, groups.get(i));
        }
    }

    private void addGearRow(GuiTheme theme, WTable table, GearSnapshot snapshot, GearPoint point) {
        table.add(theme.label(point.name() + " · " + point.type() + " · " + gearDistance(point)));
        table.row();
        table.add(theme.label(gearPiecesText(point.pieces(), 3)));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusGear(snapshot, point);
        if (rosterEnabled.get()) {
            actions.add(theme.button("Track owner")).widget().action = () -> trackGearOwner(snapshot, point);
        }
        actions.add(theme.button("Copy XYZ")).widget().action = () -> copyGear(snapshot, point);
        actions.add(theme.button("Save observation")).widget().action = () -> saveGearWaypoint(snapshot, point);
        table.row();
    }

    private void addGearGroupRow(GuiTheme theme, WTable table, GearSnapshot snapshot, GearGroup group) {
        table.add(theme.label(group.itemId() + " · " + group.owners()
            + (group.owners() == 1 ? " entity" : " entities") + " · " + group.matches().size() + " slots"));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus nearest")).widget().action = () -> focusNearestGear(snapshot, group);
        actions.add(theme.button("Copy nearest XYZ")).widget().action = () -> copyNearestGear(snapshot, group);
        actions.add(theme.button("Save nearest")).widget().action = () -> saveNearestGear(snapshot, group);
        table.row();
    }

    private String gearDistance(GearPoint point) {
        Vec3 origin = mc.player.position();
        return distanceText(point.distanceSquared(origin.x, origin.y, origin.z));
    }

    private boolean currentGearPoint(GearSnapshot snapshot, GearPoint point) {
        return gearSnapshotCurrent(snapshot) && point != null && snapshot.points().contains(point);
    }

    private LivingEntity currentGearOwner(GearSnapshot snapshot, GearPoint point) {
        if (!currentGearPoint(snapshot, point)) return null;
        LivingEntity owner = resolveGearOwner(snapshot.level(), point);
        return owner != null && !currentGearPieces(owner, point).isEmpty() ? owner : null;
    }

    private void focusGear(GearSnapshot snapshot, GearPoint point) {
        LivingEntity owner = currentGearOwner(snapshot, point);
        if (owner == null) {
            warning("That equipment changed or its owner is no longer loaded. Refresh the list.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(owner.getUUID())) {
            info("That entity is already focused.");
            return;
        }
        toggleFocus(owner);
    }

    private void trackGearOwner(GearSnapshot snapshot, GearPoint point) {
        LivingEntity owner = currentGearOwner(snapshot, point);
        if (owner == null || !rosterEnabled.get()) {
            warning("That equipment changed or its owner is no longer loaded. Refresh the list.");
            return;
        }
        if (rosterLevel == snapshot.level() && rosterEntries.containsKey(point.uuid())) {
            info("That owner is already in the roster.");
            return;
        }
        toggleRosterEntity(owner);
    }

    private GearPoint nearestLoadedGear(GearSnapshot snapshot, GearGroup group) {
        if (!gearSnapshotCurrent(snapshot)) return null;
        GearPoint closest = null;
        double best = Double.POSITIVE_INFINITY;
        Vec3 origin = mc.player.position();
        for (GearMatch match : group.matches()) {
            LivingEntity owner = resolveGearOwner(snapshot.level(), match.owner());
            if (owner == null || !gearPieceStillMatches(owner, match.piece())) continue;
            boolean matched = false;
            for (GearPiece piece : currentGearPieces(owner, match.owner())) {
                if (piece.slot() == match.piece().slot() && piece.itemId().equals(match.piece().itemId())) matched = true;
            }
            if (!matched) continue;
            double distance = owner.distanceToSqr(origin);
            if (distance < best) {
                best = distance;
                closest = match.owner();
            }
        }
        return closest;
    }

    private void focusNearestGear(GearSnapshot snapshot, GearGroup group) {
        GearPoint point = nearestLoadedGear(snapshot, group);
        if (point == null) warning("No matching equipment is currently loaded. Refresh the list.");
        else focusGear(snapshot, point);
    }

    private void copyNearestGear(GearSnapshot snapshot, GearGroup group) {
        GearPoint point = nearestLoadedGear(snapshot, group);
        if (point == null) warning("No matching equipment is currently loaded. Refresh the list.");
        else copyGear(snapshot, point);
    }

    private void saveNearestGear(GearSnapshot snapshot, GearGroup group) {
        GearPoint point = nearestLoadedGear(snapshot, group);
        if (point == null) warning("No matching equipment is currently loaded. Refresh the list.");
        else saveGearWaypoint(snapshot, point);
    }

    private void copyGear(GearSnapshot snapshot, GearPoint point) {
        LivingEntity owner = currentGearOwner(snapshot, point);
        if (owner == null) {
            warning("That equipment changed or its owner is no longer loaded. Refresh the list.");
            return;
        }
        BlockPos pos = owner.blockPosition();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + snapshot.level().dimension().identifier() + ") - observed equipment owner; entity may move");
        info("Copied the observed equipment owner position.");
    }

    private void saveGearWaypoint(GearSnapshot snapshot, GearPoint point) {
        LivingEntity owner = currentGearOwner(snapshot, point);
        if (owner == null) {
            warning("That equipment changed or its owner is no longer loaded. Refresh the list.");
            return;
        }
        ClientLevel level = snapshot.level();
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        BlockPos pos = owner.blockPosition();
        String name = "Observed equipment owner";
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos) && waypoint.name.get().equals(name)) {
                info("This observation is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved the observed equipment owner position at %s.", pos.toShortString());
    }

    @EventHandler
    private void onGearLabels(Render2DEvent event) {
        GearSnapshot snapshot = gearSnapshot;
        if (!gearLabels.get() || !showUtilityHud() || !gearSnapshotCurrent(snapshot)) return;
        Color color = gearColor.get();
        if (color.a == 0) return;
        gearEdgeHints.clear();
        gearLabelLayout.clear();
        WorldMarkerHudSpace.reserve(gearLabelLayout, event.graphics);
        reserveUtilityHud(gearLabelLayout, event);
        HotbarBounds hotbar = gearEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int drawn = 0;
        gearLabelBatch.begin(event.graphics);
        for (GearPoint point : orderedGear(snapshot.points(), mc.player.position())) {
            if (drawn >= gearDisplayLimit.get()) break;
            LivingEntity entity = resolveGearOwner(snapshot.level(), point);
            if (entity == null || entity == mc.getCameraEntity()) continue;
            List<GearPiece> pieces = currentGearPieces(entity, point);
            if (pieces.isEmpty()) continue;
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX());
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) + entity.getBbHeight() + 0.2;
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ());
            boolean projected = NametagUtils.projectHudPoint(x, y, z, gearProjection);
            boolean edge = gearEdges.get() && NametagUtils.to2DPointEdge(projected, gearProjection,
                x, y, z, 12, gearEdgeAnchor, gearEdgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(gearEdgeAnchor, gearEdgeDirection);
                gearEdgeHints.add(new LastSeenEdge(gearEdgeAnchor.x, gearEdgeAnchor.y, gearEdgeDirection.x, gearEdgeDirection.y));
                gearLabelPosition.set((gearEdgeAnchor.x - gearEdgeDirection.x * 16) * scale,
                    (gearEdgeAnchor.y - gearEdgeDirection.y * 16) * scale, 0);
            } else {
                if (!projected) continue;
                gearLabelPosition.set(x, y, z);
            }
            String label = point.name() + " · " + gearPiecesText(pieces, 2) + " · "
                + distanceText(entity.distanceToSqr(mc.player.position()));
            gearLabelBatch.add(gearLabelPosition, label, color, gearLabelLayout, edge);
            drawn++;
        }
        gearLabelBatch.end(event.graphics);
        if (gearEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (LastSeenEdge hint : gearEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(), color);
        }
        Renderer2D.COLOR.render();
    }


    public enum EffectOrder { Nearest, EntityName, EffectName }
    enum EffectChangeKind { Added, Removed, LevelChanged }

    record EffectEntry(String id, int amplifier, int durationTicks) {
        boolean valid() {
            return id != null && !id.isBlank() && amplifier >= 0;
        }
    }

    record EffectSubject(UUID uuid, int entityId, String name, String type, double x, double y, double z,
                         double distanceSquared, List<EffectEntry> effects) {
        boolean valid() {
            if (uuid == null || name == null || type == null || !Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(z) || !Double.isFinite(distanceSquared) || distanceSquared < 0 || effects == null) return false;
            for (EffectEntry effect : effects) if (effect == null || !effect.valid()) return false;
            return true;
        }

        double distanceSquared(double x, double y, double z) {
            double dx = this.x - x, dy = this.y - y, dz = this.z - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    record EffectMatch(EffectSubject subject, EffectEntry effect) {}
    record EffectGroup(String effectId, List<EffectMatch> matches) {}
    record EffectChange(EffectChangeKind kind, EffectSubject subject, String effectId, int before, int after, long tick) {}

    record EffectCatalogConfig(WatchKind kind, boolean selected, boolean ignoreFriends, int selectedHash,
                               List<net.minecraft.world.effect.MobEffect> effects, String search, EffectBenefitFilter benefit,
                               int minimumLevel, int range, int height, int limit) {}

    record EffectCatalogSnapshot(ClientLevel level, EffectCatalogConfig config, List<EffectSubject> subjects,
                                 List<EffectSubject> matchingSubjects, int eligible, long tick) {
        boolean truncated() {
            return eligible > subjects.size();
        }
    }

    static boolean effectSearchMatches(String name, String type, String effectId, String[] terms) {
        if (name == null || type == null || effectId == null || terms == null) return false;
        String searchable = (name + " " + type + " " + effectId).toLowerCase(Locale.ROOT);
        for (String term : terms) if (!term.isEmpty() && !searchable.contains(term.toLowerCase(Locale.ROOT))) return false;
        return true;
    }

    static String effectLevelText(EffectEntry effect) {
        return effect.id() + " " + ((long) effect.amplifier() + 1);
    }

    static String effectDurationText(int ticks) {
        if (ticks < 0) return "indefinite at scan";
        return (ticks / 20) + "s at scan";
    }

    /**
     * Diff filtered effect identities and amplifiers across consecutive samples.
     * Duration countdown is deliberately ignored. Missing entities are silently
     * rebaselined on return rather than being reported as losing every effect.
     */
    static final class EffectChangeJournal {
        private final java.util.Map<UUID, EffectSubject> previous = new java.util.HashMap<>();
        private final java.util.ArrayDeque<EffectChange> changes = new java.util.ArrayDeque<>();
        private int newChanges;

        void update(List<EffectSubject> subjects, long tick, int limit, long lifetime) {
            java.util.Map<UUID, EffectSubject> current = new java.util.HashMap<>();
            newChanges = 0;
            for (EffectSubject subject : subjects) {
                if (subject == null || !subject.valid() || current.putIfAbsent(subject.uuid(), subject) != null) continue;
                EffectSubject old = previous.get(subject.uuid());
                if (old == null || old.entityId() != subject.entityId()
                    || old.effects().size() >= 32 || subject.effects().size() >= 32) continue;
                java.util.Map<String, EffectEntry> before = byId(old.effects());
                java.util.Map<String, EffectEntry> after = byId(subject.effects());
                for (EffectEntry entry : after.values()) {
                    EffectEntry earlier = before.get(entry.id());
                    if (earlier == null) record(new EffectChange(EffectChangeKind.Added, subject, entry.id(),
                        -1, entry.amplifier(), tick));
                    else if (earlier.amplifier() != entry.amplifier()) {
                        record(new EffectChange(EffectChangeKind.LevelChanged, subject, entry.id(),
                            earlier.amplifier(), entry.amplifier(), tick));
                    }
                }
                for (EffectEntry entry : before.values()) {
                    if (!after.containsKey(entry.id())) record(new EffectChange(EffectChangeKind.Removed,
                        subject, entry.id(), entry.amplifier(), -1, tick));
                }
            }
            previous.clear();
            previous.putAll(current);
            prune(tick, limit, lifetime);
        }

        private void record(EffectChange change) {
            changes.addLast(change);
            newChanges++;
        }

        int newChanges() {
            return newChanges;
        }

        private static java.util.Map<String, EffectEntry> byId(List<EffectEntry> effects) {
            java.util.Map<String, EffectEntry> map = new LinkedHashMap<>();
            for (EffectEntry effect : effects) if (effect != null && effect.valid()) map.putIfAbsent(effect.id(), effect);
            return map;
        }

        void prune(long tick, int limit, long lifetime) {
            long maxAge = Math.max(1, lifetime);
            changes.removeIf(change -> Math.max(0, tick - change.tick()) >= maxAge);
            int maximum = Math.clamp(limit, 1, 256);
            while (changes.size() > maximum) changes.removeFirst();
        }

        List<EffectChange> recent() {
            return new ArrayList<>(changes.reversed());
        }

        boolean contains(EffectChange change) {
            for (EffectChange current : changes) if (current == change) return true;
            return false;
        }

        void forget(EffectChange change) {
            changes.removeIf(current -> current == change);
        }

        void clearChanges() {
            changes.clear();
        }

        void clear() {
            previous.clear();
            changes.clear();
            newChanges = 0;
        }
    }

    static List<EffectGroup> groupEffectSubjects(List<EffectSubject> subjects) {
        java.util.Map<String, List<EffectMatch>> groups = new LinkedHashMap<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (EffectSubject subject : subjects) {
            if (subject == null || !subject.valid() || !seen.add(subject.uuid())) continue;
            java.util.Set<String> distinct = new java.util.HashSet<>();
            for (EffectEntry effect : subject.effects()) {
                if (distinct.add(effect.id())) {
                    groups.computeIfAbsent(effect.id(), ignored -> new ArrayList<>()).add(new EffectMatch(subject, effect));
                }
            }
        }
        List<EffectGroup> result = new ArrayList<>(groups.size());
        for (var entry : groups.entrySet()) result.add(new EffectGroup(entry.getKey(), List.copyOf(entry.getValue())));
        return result;
    }

    private static final Comparator<EffectSubject> EFFECT_NEAREST = Comparator
        .comparingDouble((EffectSubject subject) -> subject.distanceSquared()).thenComparing(EffectSubject::uuid);

    // The journal needs empty observations to detect a final effect being removed.
    // The display independently retains the nearest entities with matching effects.
    static final class EffectSamples {
        private final PriorityQueue<EffectSubject> baseline = new PriorityQueue<>(EFFECT_NEAREST.reversed());
        private final PriorityQueue<EffectSubject> matching = new PriorityQueue<>(EFFECT_NEAREST.reversed());
        private int limit;

        void begin(int limit) {
            clear();
            this.limit = Math.clamp(limit, 1, 128);
        }

        private boolean accepts(PriorityQueue<EffectSubject> queue, double distance, UUID uuid) {
            if (limit <= 0 || uuid == null || !Double.isFinite(distance) || distance < 0) return false;
            if (queue.size() < limit) return true;
            EffectSubject worst = queue.element();
            int comparison = Double.compare(distance, worst.distanceSquared());
            return comparison < 0 || (comparison == 0 && uuid.compareTo(worst.uuid()) < 0);
        }

        boolean acceptsBaseline(double distance, UUID uuid) {
            return accepts(baseline, distance, uuid);
        }

        boolean acceptsMatching(double distance, UUID uuid) {
            return accepts(matching, distance, uuid);
        }

        void offer(EffectSubject subject) {
            if (subject == null || !subject.valid()) return;
            if (acceptsBaseline(subject.distanceSquared(), subject.uuid())) {
                if (baseline.size() >= limit) baseline.remove();
                baseline.add(subject);
            }
            if (!subject.effects().isEmpty() && acceptsMatching(subject.distanceSquared(), subject.uuid())) {
                if (matching.size() >= limit) matching.remove();
                matching.add(subject);
            }
        }

        private static List<EffectSubject> ordered(PriorityQueue<EffectSubject> queue) {
            List<EffectSubject> result = new ArrayList<>(queue);
            result.sort(EFFECT_NEAREST);
            return List.copyOf(result);
        }

        List<EffectSubject> baseline() { return ordered(baseline); }
        List<EffectSubject> matching() { return ordered(matching); }

        void clear() {
            baseline.clear();
            matching.clear();
            limit = 0;
        }
    }

    private final EffectSamples effectSamples = new EffectSamples();
    private final EffectChangeJournal effectJournal = new EffectChangeJournal();
    private final WorldMarkerLabelLayout effectLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch effectLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d effectLabelPosition = new Vector3d();
    private final Vector3d effectProjection = new Vector3d();
    private final Vector2d effectEdgeAnchor = new Vector2d();
    private final Vector2d effectEdgeDirection = new Vector2d();
    private final List<LastSeenEdge> effectEdgeHints = new ArrayList<>();
    private ClientLevel effectCatalogLevel;
    private EffectCatalogSnapshot effectCatalogSnapshot;
    private long effectCatalogTick;
    private int effectCatalogUntilScan;

    private void clearEffectCatalog() {
        effectSamples.clear();
        effectJournal.clear();
        effectEdgeHints.clear();
        effectCatalogLevel = null;
        effectCatalogSnapshot = null;
        effectCatalogTick = 0;
        effectCatalogUntilScan = 0;
        effectCatalogAlertSent = false;
        effectCatalogLastAlert = 0;
    }

    private EffectCatalogConfig currentEffectCatalogConfig() {
        return new EffectCatalogConfig(effectsCatalogKind.get(), effectsCatalogSelected.get(), effectsCatalogIgnoreFriends.get(),
            effectsCatalogSelected.get() ? entities.get().hashCode() : 0, List.copyOf(effectsCatalogEffects.get()),
            effectsCatalogSearch.get(), effectsCatalogBenefit.get(), effectsCatalogMinimumLevel.get(),
            effectsCatalogRange.get(), effectsCatalogHeight.get(), effectsCatalogLimit.get());
    }

    private EffectCatalogConfig prepareEffectCatalogScan() {
        if (!effectsCatalogEnabled.get() || mc.level == null || mc.player == null) {
            if (effectCatalogLevel != null) clearEffectCatalog();
            return null;
        }
        if (effectCatalogLevel != mc.level) {
            clearEffectCatalog();
            effectCatalogLevel = mc.level;
        }
        effectCatalogTick++;
        EffectCatalogConfig config = currentEffectCatalogConfig();
        if (effectCatalogSnapshot != null && !effectCatalogSnapshot.config().equals(config)) {
            effectJournal.clear();
            effectCatalogSnapshot = null;
            effectCatalogUntilScan = 0;
        }
        if (!effectsCatalogChanges.get()) effectJournal.clear();
        else effectJournal.prune(effectCatalogTick, effectsCatalogHistory.get(), effectsCatalogHistoryAge.get() * 20L);
        if (--effectCatalogUntilScan > 0) return null;
        effectCatalogUntilScan = Math.max(1, effectsCatalogInterval.get());
        return config;
    }

    private final class EffectScan implements java.util.function.Consumer<Entity> {
        private final EffectCatalogConfig config;
        private final Vec3 origin;
        private final String[] terms;
        private final Set<net.minecraft.world.effect.MobEffect> selected;
        private int eligible;

        private EffectScan(EffectCatalogConfig config, Vec3 origin) {
            this.config = config;
            this.origin = origin;
            terms = searchTerms(config.search());
            selected = new java.util.HashSet<>(config.effects());
            effectSamples.begin(config.limit());
        }

        @Override
        public void accept(Entity entity) {
            if (!(entity instanceof LivingEntity living)
                || !matchesLivingSelection(living, config.kind(), config.selected(), config.ignoreFriends())) return;
            double distance = entity.distanceToSqr(origin);
            if (!dropInRange(distance, entity.getY() - origin.y, config.range(), config.height())) return;
            eligible++;
            UUID uuid = entity.getUUID();
            boolean baselineCandidate = effectSamples.acceptsBaseline(distance, uuid);
            boolean matchingCandidate = effectSamples.acceptsMatching(distance, uuid);
            if (!baselineCandidate && (!matchingCandidate || living.getActiveEffects().isEmpty())) return;
            String name = watchSafeText(entity.getName().getString());
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            String type = key == null ? "entity" : watchSafeText(key.getPath());
            List<EffectEntry> effects = readCatalogEffects(living, name, type, selected, terms, config.benefit(), config.minimumLevel());
            if (!baselineCandidate && effects.isEmpty()) return;
            EffectSubject subject = new EffectSubject(uuid, entity.getId(), name, type,
                entity.getX(), entity.getY(), entity.getZ(), distance, List.copyOf(effects));
            effectSamples.offer(subject);
        }

        private void finish() {
            List<EffectSubject> subjects = effectSamples.baseline();
            List<EffectSubject> matchingSubjects = effectSamples.matching();
            effectSamples.clear();
            if (effectsCatalogChanges.get()) {
                effectJournal.update(subjects, effectCatalogTick, effectsCatalogHistory.get(), effectsCatalogHistoryAge.get() * 20L);
                notifyEffectChanges(effectJournal.newChanges());
            }
            effectCatalogSnapshot = new EffectCatalogSnapshot(effectCatalogLevel, config, subjects, matchingSubjects, eligible, effectCatalogTick);
        }
    }

    private void updateLivingCatalogs() {
        GearConfig gearConfig = prepareGearScan();
        EffectCatalogConfig effectConfig = prepareEffectCatalogScan();
        if (gearConfig == null && effectConfig == null) return;
        Vec3 origin = mc.player.position();
        GearScan gear = gearConfig == null ? null : new GearScan(gearConfig, origin);
        EffectScan effects = effectConfig == null ? null : new EffectScan(effectConfig, origin);
        scanCatalogEntities(mc.level.entitiesForRendering(), gear, effects);
        if (gear != null) gear.finish();
        if (effects != null) effects.finish();
    }

    // Keep each catalog's encounter order while traversing a shared, live entity collection once.
    static <T> void scanCatalogEntities(Iterable<T> entities, java.util.function.Consumer<T> first,
                                        java.util.function.Consumer<T> second) {
        if (first == null && second == null) return;
        for (T entity : entities) {
            if (first != null) first.accept(entity);
            if (second != null) second.accept(entity);
        }
    }

    private static List<EffectEntry> readCatalogEffects(LivingEntity entity, String name, String type,
                                                       java.util.Set<net.minecraft.world.effect.MobEffect> selected,
                                                       String[] terms, EffectBenefitFilter benefit, int minimumLevel) {
        List<EffectEntry> result = new ArrayList<>();
        for (var instance : entity.getActiveEffects()) {
            var effect = instance.getEffect().value();
            if (!selected.isEmpty() && !selected.contains(effect)) continue;
            if (!effectBenefitMatches(benefit, effect.isBeneficial())
                || (long) instance.getAmplifier() + 1 < minimumLevel) continue;
            var key = BuiltInRegistries.MOB_EFFECT.getKey(effect);
            if (key == null) continue;
            String id = key.toString();
            if (!effectSearchMatches(name, type, id, terms)) continue;
            EffectEntry entry = new EffectEntry(id, Math.max(0, instance.getAmplifier()), instance.getDuration());
            if (entry.valid()) result.add(entry);
            if (result.size() >= 32) break;
        }
        result.sort(Comparator.comparing(EffectEntry::id));
        return result;
    }

    private boolean effectCatalogCurrent(EffectCatalogSnapshot snapshot) {
        return isActive() && effectsCatalogEnabled.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == effectCatalogLevel
            && snapshot.config().equals(currentEffectCatalogConfig())
            && Math.max(0, effectCatalogTick - snapshot.tick()) <= Math.max(40L, effectsCatalogInterval.get() * 2L);
    }

    private LivingEntity resolveEffectSubject(ClientLevel level, EffectSubject subject) {
        if (level == null || level != mc.level || level != effectCatalogLevel || subject == null) return null;
        Entity entity = level.getEntity(subject.entityId());
        return entity instanceof LivingEntity living && isInspectable(entity) && subject.uuid().equals(entity.getUUID())
            ? living : null;
    }

    private List<EffectEntry> currentSubjectEffects(LivingEntity entity, EffectSubject subject) {
        EffectCatalogConfig config = currentEffectCatalogConfig();
        List<EffectEntry> current = readCatalogEffects(entity, watchSafeText(entity.getName().getString()), subject.type(),
            new java.util.HashSet<>(config.effects()), searchTerms(config.search()), config.benefit(), config.minimumLevel());
        java.util.Set<String> observed = new java.util.HashSet<>();
        for (EffectEntry effect : subject.effects()) observed.add(effect.id());
        current.removeIf(effect -> !observed.contains(effect.id()));
        return current;
    }

    private List<EffectSubject> orderedEffectSubjects(List<EffectSubject> source, Vec3 origin) {
        List<EffectSubject> subjects = new ArrayList<>();
        for (EffectSubject subject : source) if (!subject.effects().isEmpty()) subjects.add(subject);
        Comparator<EffectSubject> nearest = Comparator
            .comparingDouble((EffectSubject subject) -> subject.distanceSquared(origin.x, origin.y, origin.z))
            .thenComparing(EffectSubject::uuid);
        subjects.sort(switch (effectsCatalogOrder.get()) {
            case Nearest -> nearest;
            case EntityName -> Comparator.comparing(EffectSubject::name, String.CASE_INSENSITIVE_ORDER).thenComparing(nearest);
            case EffectName -> Comparator.comparing((EffectSubject subject) -> subject.effects().getFirst().id())
                .thenComparing(nearest);
        });
        return subjects;
    }

    private static String effectListText(List<EffectEntry> effects, int maximum) {
        StringBuilder text = new StringBuilder();
        int count = Math.min(Math.max(0, maximum), effects.size());
        for (int i = 0; i < count; i++) {
            if (i > 0) text.append(" · ");
            text.append(effectLevelText(effects.get(i)));
        }
        if (effects.size() > count) text.append(" +").append(effects.size() - count);
        return text.toString();
    }

    private static String effectDurationSummary(List<EffectEntry> effects) {
        StringBuilder text = new StringBuilder("Duration: ");
        int count = Math.min(2, effects.size());
        for (int i = 0; i < count; i++) {
            if (i > 0) text.append(" · ");
            EffectEntry effect = effects.get(i);
            text.append(effect.id()).append(" ").append(effectDurationText(effect.durationTicks()));
        }
        if (effects.size() > count) text.append(" +").append(effects.size() - count);
        if (effects.size() >= 32) text.append(" · effect list capped");
        return text.toString();
    }

    private static String effectChangeText(EffectChange change) {
        return switch (change.kind()) {
            case Added -> "Added " + change.effectId() + " " + ((long) change.after() + 1);
            case Removed -> "Removed " + change.effectId() + " " + ((long) change.before() + 1);
            case LevelChanged -> change.effectId() + " " + ((long) change.before() + 1) + " → " + ((long) change.after() + 1);
        };
    }

    private enum EffectCatalogView { Entities, Effects, Changes }

    private static final class EffectCatalogMenu {
        int page;
        EffectCatalogView view = EffectCatalogView.Entities;
    }

    private void addEffectCatalogBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Known Status Effects"));
        WTable table = list.add(theme.table()).widget();
        EffectCatalogMenu menu = new EffectCatalogMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillEffectCatalogBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillEffectCatalogBrowser(theme, table, menu);
        };
        controls.add(theme.button("Entities / Effects / Changes")).widget().action = () -> {
            menu.view = switch (menu.view) {
                case Entities -> EffectCatalogView.Effects;
                case Effects -> EffectCatalogView.Changes;
                case Changes -> EffectCatalogView.Entities;
            };
            menu.page = 0;
            fillEffectCatalogBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh effects")).widget().action = () -> fillEffectCatalogBrowser(theme, table, menu);
        controls.add(theme.button("Copy CSV (all)")).widget().action = () -> copyEffectReport(menu);
        controls.add(theme.button("Clear changes")).widget().action = () -> {
            effectJournal.clearChanges();
            menu.page = 0;
            fillEffectCatalogBrowser(theme, table, menu);
        };
        fillEffectCatalogBrowser(theme, table, menu);
    }

    private void fillEffectCatalogBrowser(GuiTheme theme, WTable table, EffectCatalogMenu menu) {
        table.clear();
        EffectCatalogSnapshot snapshot = effectCatalogSnapshot;
        if (!effectCatalogCurrent(snapshot)) {
            table.add(theme.label("Enable Effect Catalog in a world and wait for a scan."));
            return;
        }
        Vec3 origin = mc.player.position();
        List<EffectSubject> subjects = orderedEffectSubjects(snapshot.matchingSubjects(), origin);
        List<EffectGroup> groups = menu.view == EffectCatalogView.Effects ? groupEffectSubjects(subjects) : List.of();
        List<EffectChange> changes = menu.view == EffectCatalogView.Changes ? effectJournal.recent() : List.of();
        int total = switch (menu.view) {
            case Entities -> subjects.size();
            case Effects -> groups.size();
            case Changes -> changes.size();
        };
        int perPage = effectsCatalogPage.get();
        int pages = Math.max(1, (total + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(menu.view + " · " + total + " rows · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label("Nearby change baseline: " + snapshot.subjects().size() + "/" + snapshot.eligible()
            + (snapshot.truncated() ? " · sample limit reached" : "")));
        table.row();
        if (menu.view == EffectCatalogView.Changes && !effectsCatalogChanges.get()) {
            table.add(theme.label("Enable Effect Change Journal to record changes."));
            table.row();
        }
        if (total == 0) {
            table.add(theme.label("No matching effects are currently known to the client."));
            return;
        }
        int start = menu.page * perPage;
        int end = Math.min(total, start + perPage);
        for (int i = start; i < end; i++) {
            switch (menu.view) {
                case Entities -> addEffectSubjectRow(theme, table, snapshot, subjects.get(i));
                case Effects -> addEffectGroupRow(theme, table, snapshot, groups.get(i));
                case Changes -> addEffectChangeRow(theme, table, menu, snapshot.level(), changes.get(i));
            }
        }
    }

    private void addEffectSubjectRow(GuiTheme theme, WTable table, EffectCatalogSnapshot snapshot, EffectSubject subject) {
        Vec3 origin = mc.player.position();
        table.add(theme.label(subject.name() + " · " + subject.type() + " · "
            + distanceText(subject.distanceSquared(origin.x, origin.y, origin.z))));
        table.row();
        table.add(theme.label(effectListText(subject.effects(), 3)));
        table.row();
        table.add(theme.label(effectDurationSummary(subject.effects())));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus if loaded")).widget().action = () -> focusEffectSubject(snapshot, subject);
        actions.add(theme.button("Copy XYZ")).widget().action = () -> copyEffectSubject(snapshot, subject);
        actions.add(theme.button("Save observation")).widget().action = () -> saveEffectSubject(snapshot, subject);
        table.row();
    }

    private void addEffectGroupRow(GuiTheme theme, WTable table, EffectCatalogSnapshot snapshot, EffectGroup group) {
        table.add(theme.label(group.effectId() + " · " + group.matches().size()
            + (group.matches().size() == 1 ? " entity" : " entities")));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus nearest")).widget().action = () -> focusNearestEffect(snapshot, group);
        actions.add(theme.button("Copy nearest XYZ")).widget().action = () -> copyNearestEffect(snapshot, group);
        actions.add(theme.button("Save nearest")).widget().action = () -> saveNearestEffect(snapshot, group);
        table.row();
    }

    private void addEffectChangeRow(GuiTheme theme, WTable table, EffectCatalogMenu menu, ClientLevel level, EffectChange change) {
        table.add(theme.label(change.subject().name() + " · " + effectChangeText(change)));
        table.row();
        table.add(theme.label("Observed " + rosterAge(Math.max(0, effectCatalogTick - change.tick())) + " ago"));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Copy observation")).widget().action = () -> copyEffectChange(level, change);
        actions.add(theme.button("Save observation")).widget().action = () -> saveEffectChange(level, change);
        actions.add(theme.button("Forget")).widget().action = () -> {
            if (currentEffectChange(level, change)) effectJournal.forget(change);
            else warning("That effect observation changed or expired.");
            fillEffectCatalogBrowser(theme, table, menu);
        };
        table.row();
    }

    private boolean currentEffectSubject(EffectCatalogSnapshot snapshot, EffectSubject subject) {
        return effectCatalogCurrent(snapshot) && subject != null && snapshot.matchingSubjects().contains(subject);
    }

    private LivingEntity currentEffectEntity(EffectCatalogSnapshot snapshot, EffectSubject subject) {
        if (!currentEffectSubject(snapshot, subject)) return null;
        LivingEntity entity = resolveEffectSubject(snapshot.level(), subject);
        return entity != null && !currentSubjectEffects(entity, subject).isEmpty() ? entity : null;
    }

    private void focusEffectSubject(EffectCatalogSnapshot snapshot, EffectSubject subject) {
        LivingEntity entity = currentEffectEntity(snapshot, subject);
        if (entity == null) {
            warning("Those effects changed or the entity is no longer loaded. Refresh the list.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) {
            info("That entity is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private EffectSubject nearestEffectSubject(EffectCatalogSnapshot snapshot, EffectGroup group) {
        if (!effectCatalogCurrent(snapshot)) return null;
        EffectSubject closest = null;
        double best = Double.POSITIVE_INFINITY;
        Vec3 origin = mc.player.position();
        for (EffectMatch match : group.matches()) {
            LivingEntity entity = resolveEffectSubject(snapshot.level(), match.subject());
            if (entity == null) continue;
            boolean matched = false;
            for (EffectEntry current : currentSubjectEffects(entity, match.subject())) {
                if (current.id().equals(match.effect().id())) matched = true;
            }
            if (!matched) continue;
            double distance = entity.distanceToSqr(origin);
            if (distance < best) {
                best = distance;
                closest = match.subject();
            }
        }
        return closest;
    }

    private void focusNearestEffect(EffectCatalogSnapshot snapshot, EffectGroup group) {
        EffectSubject subject = nearestEffectSubject(snapshot, group);
        if (subject == null) warning("No matching effect is currently known. Refresh the list.");
        else focusEffectSubject(snapshot, subject);
    }

    private void copyNearestEffect(EffectCatalogSnapshot snapshot, EffectGroup group) {
        EffectSubject subject = nearestEffectSubject(snapshot, group);
        if (subject == null) warning("No matching effect is currently known. Refresh the list.");
        else copyEffectSubject(snapshot, subject);
    }

    private void saveNearestEffect(EffectCatalogSnapshot snapshot, EffectGroup group) {
        EffectSubject subject = nearestEffectSubject(snapshot, group);
        if (subject == null) warning("No matching effect is currently known. Refresh the list.");
        else saveEffectSubject(snapshot, subject);
    }

    private void copyEffectSubject(EffectCatalogSnapshot snapshot, EffectSubject subject) {
        LivingEntity entity = currentEffectEntity(snapshot, subject);
        if (entity == null) {
            warning("Those effects changed or the entity is no longer loaded. Refresh the list.");
            return;
        }
        copyEffectPosition(snapshot.level(), entity.blockPosition(), false);
    }

    private void saveEffectSubject(EffectCatalogSnapshot snapshot, EffectSubject subject) {
        LivingEntity entity = currentEffectEntity(snapshot, subject);
        if (entity == null) {
            warning("Those effects changed or the entity is no longer loaded. Refresh the list.");
            return;
        }
        saveEffectPosition(snapshot.level(), entity.blockPosition(), false);
    }

    private boolean currentEffectChange(ClientLevel level, EffectChange change) {
        return isActive() && effectsCatalogEnabled.get() && effectsCatalogChanges.get() && mc.player != null
            && level != null && level == mc.level && level == effectCatalogLevel
            && effectJournal.contains(change)
            && Math.max(0, effectCatalogTick - change.tick()) < effectsCatalogHistoryAge.get() * 20L;
    }

    private void copyEffectChange(ClientLevel level, EffectChange change) {
        if (!currentEffectChange(level, change)) {
            warning("That effect observation changed or expired.");
            return;
        }
        copyEffectPosition(level, BlockPos.containing(change.subject().x(), change.subject().y(), change.subject().z()), true);
    }

    private void saveEffectChange(ClientLevel level, EffectChange change) {
        if (!currentEffectChange(level, change)) {
            warning("That effect observation changed or expired.");
            return;
        }
        saveEffectPosition(level, BlockPos.containing(change.subject().x(), change.subject().y(), change.subject().z()), true);
    }

    private void copyEffectPosition(ClientLevel level, BlockPos pos, boolean earlier) {
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + level.dimension().identifier() + ") - "
            + (earlier ? "earlier effect observation; entity may have moved" : "observed effect owner; entity may move"));
        info("Copied the effect observation position.");
    }

    private void saveEffectPosition(ClientLevel level, BlockPos pos, boolean earlier) {
        String name = earlier ? "Earlier effect observation" : "Observed effect owner";
        saveObservedPosition(level, pos, name, "This effect observation is already saved.",
            "Saved the effect observation at %s.");
    }

    private void saveObservedPosition(ClientLevel level, BlockPos pos, String name, String duplicateMessage, String savedMessage) {
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER && level.dimension() != Level.END) {
            warning("This dimension is not supported by saved waypoints.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(pos) && waypoint.name.get().equals(name)) {
                info(duplicateMessage);
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(pos).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info(savedMessage, pos.toShortString());
    }

    @EventHandler
    private void onEffectCatalogLabels(Render2DEvent event) {
        EffectCatalogSnapshot snapshot = effectCatalogSnapshot;
        if (!effectsCatalogLabels.get() || !showUtilityHud() || !effectCatalogCurrent(snapshot)) return;
        Color color = effectsCatalogColor.get();
        if (color.a == 0) return;
        effectEdgeHints.clear();
        effectLabelLayout.clear();
        WorldMarkerHudSpace.reserve(effectLabelLayout, event.graphics);
        reserveUtilityHud(effectLabelLayout, event);
        HotbarBounds hotbar = effectsCatalogEdges.get() ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int drawn = 0;
        effectLabelBatch.begin(event.graphics);
        for (EffectSubject subject : orderedEffectSubjects(snapshot.matchingSubjects(), mc.player.position())) {
            if (drawn >= effectsCatalogDisplay.get()) break;
            LivingEntity entity = resolveEffectSubject(snapshot.level(), subject);
            if (entity == null || entity == mc.getCameraEntity()) continue;
            List<EffectEntry> effects = currentSubjectEffects(entity, subject);
            if (effects.isEmpty()) continue;
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX());
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) + entity.getBbHeight() + 0.2;
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ());
            boolean projected = NametagUtils.projectHudPoint(x, y, z, effectProjection);
            boolean edge = effectsCatalogEdges.get() && NametagUtils.to2DPointEdge(projected, effectProjection,
                x, y, z, 12, effectEdgeAnchor, effectEdgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(effectEdgeAnchor, effectEdgeDirection);
                effectEdgeHints.add(new LastSeenEdge(effectEdgeAnchor.x, effectEdgeAnchor.y, effectEdgeDirection.x, effectEdgeDirection.y));
                effectLabelPosition.set((effectEdgeAnchor.x - effectEdgeDirection.x * 16) * scale,
                    (effectEdgeAnchor.y - effectEdgeDirection.y * 16) * scale, 0);
            } else {
                if (!projected) continue;
                effectLabelPosition.set(x, y, z);
            }
            String label = subject.name() + " · " + effectListText(effects, 2) + " · "
                + distanceText(entity.distanceToSqr(mc.player.position()));
            effectLabelBatch.add(effectLabelPosition, label, color, effectLabelLayout, edge);
            drawn++;
        }
        effectLabelBatch.end(event.graphics);
        if (effectEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (LastSeenEdge hint : effectEdgeHints) {
            HorizonMarker.arrow(hint.x(), hint.y(), hint.dx(), hint.dy(), color);
        }
        Renderer2D.COLOR.render();
    }

    public enum EffectBenefitFilter { All, Beneficial, Other }

    static boolean effectBenefitMatches(EffectBenefitFilter filter, boolean beneficial) {
        return switch (filter) {
            case All -> true;
            case Beneficial -> beneficial;
            case Other -> !beneficial;
        };
    }

    private boolean effectCatalogAlertSent;
    private long effectCatalogLastAlert;

    private void notifyEffectChanges(int changes) {
        if (changes == 0 || (!effectsCatalogChat.get() && !effectsCatalogSound.get())) return;
        if (effectCatalogAlertSent && effectCatalogTick - effectCatalogLastAlert < effectsCatalogCooldown.get() * 20L) return;
        effectCatalogAlertSent = true;
        effectCatalogLastAlert = effectCatalogTick;
        if (effectsCatalogChat.get()) {
            info("%d observed effect %s recorded.", changes, changes == 1 ? "change" : "changes");
        }
        if (effectsCatalogSound.get()) {
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME, 0.85f, 0.5f));
        }
    }

    public enum LinkKindFilter { All, Mounts, Leashes }
    public enum LinkOrder { Nearest, Name }
    enum LinkKind { Mount, Leash }

    record LinkEndpoint(UUID uuid, int entityId, String name, String type, double x, double y, double z) {
        boolean valid() {
            return uuid != null && name != null && type != null && Double.isFinite(x) && Double.isFinite(y)
                && Double.isFinite(z);
        }

        double distanceSquared(double x, double y, double z) {
            double dx = this.x - x, dy = this.y - y, dz = this.z - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    record LinkPoint(LinkKind kind, LinkEndpoint source, LinkEndpoint target, double distanceSquared) {
        boolean valid() {
            return kind != null && source != null && target != null && source.valid() && target.valid()
                && !source.uuid().equals(target.uuid()) && Double.isFinite(distanceSquared) && distanceSquared >= 0;
        }
    }

    record LinkKey(LinkKind kind, UUID source, UUID target) {}
    record LinkComponent(List<LinkPoint> links, int entities, int mounts, int leashes) {}

    record LinkConfig(LinkKindFilter kind, boolean selected, boolean ignoreSelf, int selectedHash,
                      String search, int range, int limit) {}

    record LinkSnapshot(ClientLevel level, LinkConfig config, List<LinkPoint> links, int eligible, long tick) {
        boolean truncated() {
            return eligible > links.size();
        }
    }

    static boolean linkKindMatches(LinkKind kind, LinkKindFilter filter) {
        return filter == LinkKindFilter.All || filter == LinkKindFilter.Mounts && kind == LinkKind.Mount
            || filter == LinkKindFilter.Leashes && kind == LinkKind.Leash;
    }

    static boolean linkSearchMatches(LinkPoint link, String[] terms) {
        if (link == null || !link.valid() || terms == null) return false;
        String text = (link.kind().name() + " " + link.source().name() + " " + link.source().type()
            + " " + link.target().name() + " " + link.target().type()).toLowerCase(Locale.ROOT);
        for (String term : terms) if (!term.isEmpty() && !text.contains(term.toLowerCase(Locale.ROOT))) return false;
        return true;
    }

    /**
     * Build undirected connected components from directed observed links.
     * UUID keys deduplicate repeated edges; cycles do not cause recursion.
     */
    static List<LinkComponent> groupRelationships(List<LinkPoint> source) {
        List<LinkPoint> links = new ArrayList<>();
        java.util.Set<LinkKey> seen = new java.util.HashSet<>();
        java.util.Map<UUID, UUID> parent = new java.util.HashMap<>();
        for (LinkPoint link : source) {
            if (link == null || !link.valid()) continue;
            LinkKey key = new LinkKey(link.kind(), link.source().uuid(), link.target().uuid());
            if (!seen.add(key)) continue;
            links.add(link);
            parent.putIfAbsent(key.source(), key.source());
            parent.putIfAbsent(key.target(), key.target());
            UUID first = linkRoot(parent, key.source());
            UUID second = linkRoot(parent, key.target());
            if (!first.equals(second)) parent.put(first, second);
        }
        java.util.Map<UUID, List<LinkPoint>> grouped = new LinkedHashMap<>();
        for (LinkPoint link : links) {
            UUID root = linkRoot(parent, link.source().uuid());
            grouped.computeIfAbsent(root, ignored -> new ArrayList<>()).add(link);
        }
        List<LinkComponent> result = new ArrayList<>(grouped.size());
        for (List<LinkPoint> component : grouped.values()) {
            java.util.Set<UUID> nodes = new java.util.HashSet<>();
            int mounts = 0, leashes = 0;
            for (LinkPoint link : component) {
                nodes.add(link.source().uuid());
                nodes.add(link.target().uuid());
                if (link.kind() == LinkKind.Mount) mounts++;
                else leashes++;
            }
            result.add(new LinkComponent(List.copyOf(component), nodes.size(), mounts, leashes));
        }
        return result;
    }

    private static UUID linkRoot(java.util.Map<UUID, UUID> parent, UUID node) {
        UUID root = node;
        while (!parent.get(root).equals(root)) root = parent.get(root);
        while (!parent.get(node).equals(node)) {
            UUID next = parent.get(node);
            parent.put(node, root);
            node = next;
        }
        return root;
    }

    private static final Comparator<LinkPoint> LINK_NEAREST = Comparator
        .comparingDouble((LinkPoint point) -> point.distanceSquared())
        .thenComparing(point -> point.source().uuid()).thenComparing(point -> point.target().uuid())
        .thenComparing(LinkPoint::kind);
    private final PriorityQueue<LinkPoint> linkCandidates = new PriorityQueue<>(LINK_NEAREST.reversed());
    private final WorldMarkerLabelLayout linkLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabel.CondensedBatch linkLabelBatch = new WorldMarkerLabel.CondensedBatch();
    private final Vector3d linkLabelPosition = new Vector3d();
    private ClientLevel linkLevel;
    private LinkSnapshot linkSnapshot;
    private long linkTick;
    private int linkUntilScan;

    private void clearLinkExplorer() {
        linkCandidates.clear();
        linkLevel = null;
        linkSnapshot = null;
        linkTick = 0;
        linkUntilScan = 0;
    }

    private LinkConfig currentLinkConfig() {
        return new LinkConfig(linkKind.get(), linkSelected.get(), linkIgnoreSelf.get(),
            linkSelected.get() ? entities.get().hashCode() : 0, linkSearch.get(), linkRange.get(), linkLimit.get());
    }

    private void updateLinkExplorer() {
        if (!linkExplorer.get() || mc.level == null || mc.player == null) {
            if (linkLevel != null) clearLinkExplorer();
            return;
        }
        if (linkLevel != mc.level) {
            clearLinkExplorer();
            linkLevel = mc.level;
        }
        linkTick++;
        LinkConfig config = currentLinkConfig();
        if (linkSnapshot != null && !linkSnapshot.config().equals(config)) {
            linkSnapshot = null;
            linkUntilScan = 0;
        }
        if (--linkUntilScan > 0) return;
        linkUntilScan = Math.max(1, linkInterval.get());
        sampleRelationships(config);
    }

    private void sampleRelationships(LinkConfig config) {
        linkCandidates.clear();
        Vec3 origin = mc.player.position();
        String[] terms = searchTerms(config.search());
        int limit = Math.clamp(config.limit(), 1, 128);
        int eligible = 0;
        for (Entity entity : linkLevel.entitiesForRendering()) {
            if (!validLinkEndpoint(entity, config.ignoreSelf())) continue;
            if (linkKindMatches(LinkKind.Mount, config.kind())) {
                if (offerRelationship(LinkKind.Mount, entity, entity.getVehicle(), config, origin, terms, limit)) eligible++;
            }
            if (linkKindMatches(LinkKind.Leash, config.kind()) && entity instanceof Leashable leashable) {
                if (offerRelationship(LinkKind.Leash, entity, leashable.getLeashHolder(), config, origin, terms, limit)) eligible++;
            }
        }
        List<LinkPoint> links = new ArrayList<>(linkCandidates);
        links.sort(LINK_NEAREST);
        linkCandidates.clear();
        linkSnapshot = new LinkSnapshot(linkLevel, config, List.copyOf(links), eligible, linkTick);
    }

    private boolean validLinkEndpoint(Entity entity, boolean ignoreSelf) {
        return entity != null && entity.level() == linkLevel && !entity.isRemoved() && entity.isAlive()
            && (!ignoreSelf || entity != mc.player) && linkLevel.getEntity(entity.getId()) == entity;
    }

    private boolean offerRelationship(LinkKind kind, Entity source, Entity target, LinkConfig config, Vec3 origin,
                                      String[] terms, int limit) {
        if (!validLinkEndpoint(target, config.ignoreSelf()) || source == target) return false;
        if (config.selected() && !entities.get().contains(source.getType()) && !entities.get().contains(target.getType())) return false;
        double distance = Math.min(source.distanceToSqr(origin), target.distanceToSqr(origin));
        if (!withinDistance(distance, config.range())) return false;
        LinkPoint point = new LinkPoint(kind, observeLinkEndpoint(source), observeLinkEndpoint(target), distance);
        if (!point.valid() || !linkSearchMatches(point, terms)) return false;
        if (linkCandidates.size() >= limit && LINK_NEAREST.compare(point, linkCandidates.element()) >= 0) return true;
        if (linkCandidates.size() >= limit) linkCandidates.remove();
        linkCandidates.add(point);
        return true;
    }

    private static LinkEndpoint observeLinkEndpoint(Entity entity) {
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return new LinkEndpoint(entity.getUUID(), entity.getId(), watchSafeText(entity.getName().getString()),
            key == null ? "entity" : watchSafeText(key.getPath()), entity.getX(), entity.getY(), entity.getZ());
    }

    private boolean linkSnapshotCurrent(LinkSnapshot snapshot) {
        return isActive() && linkExplorer.get() && mc.player != null && snapshot != null
            && snapshot.level() == mc.level && snapshot.level() == linkLevel && snapshot.config().equals(currentLinkConfig())
            && Math.max(0, linkTick - snapshot.tick()) <= Math.max(40L, linkInterval.get() * 2L);
    }

    private Entity resolveLinkEndpoint(ClientLevel level, LinkEndpoint point) {
        if (level == null || level != mc.level || level != linkLevel || point == null) return null;
        Entity entity = level.getEntity(point.entityId());
        return validLinkEndpoint(entity, linkIgnoreSelf.get()) && point.uuid().equals(entity.getUUID()) ? entity : null;
    }

    private boolean relationshipStillPresent(LinkSnapshot snapshot, LinkPoint point) {
        if (!linkSnapshotCurrent(snapshot) || point == null || !snapshot.links().contains(point)) return false;
        Entity source = resolveLinkEndpoint(snapshot.level(), point.source());
        Entity target = resolveLinkEndpoint(snapshot.level(), point.target());
        if (source == null || target == null) return false;
        return switch (point.kind()) {
            case Mount -> source.getVehicle() == target;
            case Leash -> source instanceof Leashable leashable && leashable.getLeashHolder() == target;
        };
    }

    private List<LinkPoint> orderedRelationships(List<LinkPoint> source, Vec3 origin) {
        List<LinkPoint> result = new ArrayList<>(source);
        Comparator<LinkPoint> nearest = Comparator.comparingDouble((LinkPoint point) -> Math.min(
            point.source().distanceSquared(origin.x, origin.y, origin.z), point.target().distanceSquared(origin.x, origin.y, origin.z)))
            .thenComparing(point -> point.source().uuid()).thenComparing(point -> point.target().uuid());
        result.sort(linkOrder.get() == LinkOrder.Name
            ? Comparator.comparing((LinkPoint point) -> point.source().name(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(nearest) : nearest);
        return result;
    }

    private static String relationshipText(LinkPoint point) {
        return point.kind() == LinkKind.Mount
            ? point.source().name() + " rides " + point.target().name()
            : point.source().name() + " leashed to " + point.target().name();
    }

    private static String relationshipTypes(LinkPoint point) {
        return point.source().type() + " → " + point.target().type();
    }

    private enum LinkView { Links, Networks }

    private static final class LinkMenu {
        int page;
        LinkView view = LinkView.Links;
    }

    private void addLinkBrowser(GuiTheme theme, WVerticalList list) {
        list.add(theme.label("Observed Relationships"));
        WTable table = list.add(theme.table()).widget();
        LinkMenu menu = new LinkMenu();
        var controls = list.add(theme.horizontalList()).widget();
        controls.add(theme.button("Previous")).widget().action = () -> {
            menu.page = Math.max(0, menu.page - 1);
            fillLinkBrowser(theme, table, menu);
        };
        controls.add(theme.button("Next")).widget().action = () -> {
            menu.page++;
            fillLinkBrowser(theme, table, menu);
        };
        controls.add(theme.button("Links / Networks")).widget().action = () -> {
            menu.view = menu.view == LinkView.Links ? LinkView.Networks : LinkView.Links;
            menu.page = 0;
            fillLinkBrowser(theme, table, menu);
        };
        controls.add(theme.button("Refresh links")).widget().action = () -> fillLinkBrowser(theme, table, menu);
        controls.add(theme.button("Copy CSV (all)")).widget().action = this::copyRelationshipReport;
        fillLinkBrowser(theme, table, menu);
    }

    private void fillLinkBrowser(GuiTheme theme, WTable table, LinkMenu menu) {
        table.clear();
        LinkSnapshot snapshot = linkSnapshot;
        if (!linkSnapshotCurrent(snapshot)) {
            table.add(theme.label("Enable Relationship Explorer in a world and wait for a scan."));
            return;
        }
        List<LinkPoint> links = orderedRelationships(snapshot.links(), mc.player.position());
        List<LinkComponent> networks = menu.view == LinkView.Networks ? groupRelationships(links) : List.of();
        int total = menu.view == LinkView.Links ? links.size() : networks.size();
        int perPage = linkPage.get();
        int pages = Math.max(1, (total + perPage - 1) / perPage);
        menu.page = Math.clamp(menu.page, 0, pages - 1);
        table.add(theme.label(menu.view + " · " + total + " rows · page " + (menu.page + 1) + "/" + pages));
        table.row();
        table.add(theme.label(snapshot.links().size() + "/" + snapshot.eligible() + " matching links sampled"
            + " · " + rosterAge(Math.max(0, linkTick - snapshot.tick())) + " ago"));
        table.row();
        if (snapshot.truncated()) {
            table.add(theme.label("Sample limit reached; networks may be incomplete."));
            table.row();
        }
        if (total == 0) {
            table.add(theme.label("No loaded relationships match the current filters."));
            return;
        }
        int start = menu.page * perPage;
        int end = Math.min(total, start + perPage);
        for (int i = start; i < end; i++) {
            if (menu.view == LinkView.Links) addLinkRow(theme, table, snapshot, links.get(i));
            else addLinkComponentRow(theme, table, snapshot, networks.get(i));
        }
    }

    private void addLinkRow(GuiTheme theme, WTable table, LinkSnapshot snapshot, LinkPoint point) {
        table.add(theme.label(relationshipText(point)));
        table.row();
        table.add(theme.label(relationshipTypes(point) + " · observed "
            + rosterAge(Math.max(0, linkTick - snapshot.tick())) + " ago"));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus source")).widget().action = () -> focusLinkEndpoint(snapshot, point, false);
        actions.add(theme.button("Focus target")).widget().action = () -> focusLinkEndpoint(snapshot, point, true);
        if (rosterEnabled.get()) {
            actions.add(theme.button("Track source")).widget().action = () -> trackLinkSource(snapshot, point);
        }
        actions.add(theme.button("Copy midpoint")).widget().action = () -> copyLinkMidpoint(snapshot, point);
        actions.add(theme.button("Save midpoint")).widget().action = () -> saveLinkMidpoint(snapshot, point);
        table.row();
    }

    private void addLinkComponentRow(GuiTheme theme, WTable table, LinkSnapshot snapshot, LinkComponent component) {
        table.add(theme.label(component.entities() + " entities · " + component.mounts() + " mounts · "
            + component.leashes() + " leashes"));
        table.row();
        table.add(theme.label("Example: " + relationshipText(component.links().getFirst())));
        table.row();
        var actions = table.add(theme.horizontalList()).widget();
        actions.add(theme.button("Focus nearest")).widget().action = () -> focusNearestLink(snapshot, component);
        actions.add(theme.button("Copy nearest")).widget().action = () -> copyNearestLink(snapshot, component);
        actions.add(theme.button("Save nearest")).widget().action = () -> saveNearestLink(snapshot, component);
        table.row();
    }

    private void focusLinkEndpoint(LinkSnapshot snapshot, LinkPoint point, boolean target) {
        if (!relationshipStillPresent(snapshot, point)) {
            warning("That relationship changed or an endpoint unloaded. Refresh the list.");
            return;
        }
        Entity entity = resolveLinkEndpoint(snapshot.level(), target ? point.target() : point.source());
        if (entity == mc.player || entity == null) {
            warning("The selected endpoint is your player or is no longer loaded.");
            return;
        }
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) {
            info("That endpoint is already focused.");
            return;
        }
        toggleFocus(entity);
    }

    private void trackLinkSource(LinkSnapshot snapshot, LinkPoint point) {
        if (!rosterEnabled.get() || !relationshipStillPresent(snapshot, point)) {
            warning("That relationship changed or an endpoint unloaded. Refresh the list.");
            return;
        }
        Entity source = resolveLinkEndpoint(snapshot.level(), point.source());
        if (source == mc.player || source == null) {
            warning("The source is your player or is no longer loaded.");
            return;
        }
        if (rosterLevel == snapshot.level() && rosterEntries.containsKey(source.getUUID())) {
            info("That source is already in the roster.");
            return;
        }
        toggleRosterEntity(source);
    }

    private LinkPoint nearestCurrentLink(LinkSnapshot snapshot, LinkComponent component) {
        if (!linkSnapshotCurrent(snapshot)) return null;
        LinkPoint nearest = null;
        double best = Double.POSITIVE_INFINITY;
        Vec3 origin = mc.player.position();
        for (LinkPoint point : component.links()) {
            if (!relationshipStillPresent(snapshot, point)) continue;
            Entity first = resolveLinkEndpoint(snapshot.level(), point.source());
            Entity second = resolveLinkEndpoint(snapshot.level(), point.target());
            double distance = Math.min(first.distanceToSqr(origin), second.distanceToSqr(origin));
            if (distance < best) {
                best = distance;
                nearest = point;
            }
        }
        return nearest;
    }

    private void focusNearestLink(LinkSnapshot snapshot, LinkComponent component) {
        LinkPoint point = nearestCurrentLink(snapshot, component);
        if (point == null) warning("No relationship in this network remains loaded. Refresh the list.");
        else focusLinkEndpoint(snapshot, point, false);
    }

    private void copyNearestLink(LinkSnapshot snapshot, LinkComponent component) {
        LinkPoint point = nearestCurrentLink(snapshot, component);
        if (point == null) warning("No relationship in this network remains loaded. Refresh the list.");
        else copyLinkMidpoint(snapshot, point);
    }

    private void saveNearestLink(LinkSnapshot snapshot, LinkComponent component) {
        LinkPoint point = nearestCurrentLink(snapshot, component);
        if (point == null) warning("No relationship in this network remains loaded. Refresh the list.");
        else saveLinkMidpoint(snapshot, point);
    }

    private BlockPos currentLinkMidpoint(LinkSnapshot snapshot, LinkPoint point) {
        if (!relationshipStillPresent(snapshot, point)) return null;
        Entity source = resolveLinkEndpoint(snapshot.level(), point.source());
        Entity target = resolveLinkEndpoint(snapshot.level(), point.target());
        return BlockPos.containing((source.getX() + target.getX()) / 2, (source.getY() + target.getY()) / 2,
            (source.getZ() + target.getZ()) / 2);
    }

    private void copyLinkMidpoint(LinkSnapshot snapshot, LinkPoint point) {
        BlockPos pos = currentLinkMidpoint(snapshot, point);
        if (pos == null) {
            warning("That relationship changed or an endpoint unloaded. Refresh the list.");
            return;
        }
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ()
            + " (" + snapshot.level().dimension().identifier() + ") - observed relationship; entities may move");
        info("Copied the observed relationship midpoint.");
    }

    private void saveLinkMidpoint(LinkSnapshot snapshot, LinkPoint point) {
        BlockPos pos = currentLinkMidpoint(snapshot, point);
        if (pos == null) {
            warning("That relationship changed or an endpoint unloaded. Refresh the list.");
            return;
        }
        saveObservedPosition(snapshot.level(), pos, "Observed relationship", "This relationship position is already saved.",
            "Saved the observed relationship midpoint at %s.");
    }

    private void drawObservedLinks(Render3DEvent event) {
        LinkSnapshot snapshot = linkSnapshot;
        if (!linkLines.get() || !linkSnapshotCurrent(snapshot)) return;
        Color color = linkColor.get();
        if (color.a == 0) return;
        int drawn = 0;
        for (LinkPoint point : orderedRelationships(snapshot.links(), mc.player.position())) {
            if (drawn >= linkDisplayLimit.get()) break;
            if (!relationshipStillPresent(snapshot, point)) continue;
            Entity source = resolveLinkEndpoint(snapshot.level(), point.source());
            Entity target = resolveLinkEndpoint(snapshot.level(), point.target());
            double sx = Mth.lerp(event.tickDelta, source.xOld, source.getX());
            double sy = Mth.lerp(event.tickDelta, source.yOld, source.getY()) + source.getBbHeight() / 2;
            double sz = Mth.lerp(event.tickDelta, source.zOld, source.getZ());
            double tx = Mth.lerp(event.tickDelta, target.xOld, target.getX());
            double ty = Mth.lerp(event.tickDelta, target.yOld, target.getY()) + target.getBbHeight() / 2;
            double tz = Mth.lerp(event.tickDelta, target.zOld, target.getZ());
            event.renderer.line(sx, sy, sz, tx, ty, tz, color);
            drawn++;
        }
    }

    @EventHandler
    private void onObservedLinkLabels(Render2DEvent event) {
        LinkSnapshot snapshot = linkSnapshot;
        if (!linkLabels.get() || !showUtilityHud() || !linkSnapshotCurrent(snapshot)) return;
        Color color = linkColor.get();
        if (color.a == 0) return;
        linkLabelLayout.clear();
        WorldMarkerHudSpace.reserve(linkLabelLayout, event.graphics);
        reserveUtilityHud(linkLabelLayout, event);
        int drawn = 0;
        linkLabelBatch.begin(event.graphics);
        for (LinkPoint point : orderedRelationships(snapshot.links(), mc.player.position())) {
            if (drawn >= linkDisplayLimit.get()) break;
            if (!relationshipStillPresent(snapshot, point)) continue;
            Entity source = resolveLinkEndpoint(snapshot.level(), point.source());
            Entity target = resolveLinkEndpoint(snapshot.level(), point.target());
            double sx = Mth.lerp(event.tickDelta, source.xOld, source.getX());
            double sy = Mth.lerp(event.tickDelta, source.yOld, source.getY()) + source.getBbHeight() / 2;
            double sz = Mth.lerp(event.tickDelta, source.zOld, source.getZ());
            double tx = Mth.lerp(event.tickDelta, target.xOld, target.getX());
            double ty = Mth.lerp(event.tickDelta, target.yOld, target.getY()) + target.getBbHeight() / 2;
            double tz = Mth.lerp(event.tickDelta, target.zOld, target.getZ());
            linkLabelPosition.set((sx + tx) / 2, (sy + ty) / 2 + 0.2, (sz + tz) / 2);
            linkLabelBatch.add(linkLabelPosition, relationshipText(point), color, linkLabelLayout, false);
            drawn++;
        }
        linkLabelBatch.end(event.graphics);
    }


    /**
     * Bounded clipboard export. Text is escaped for CSV and prefixed when a
     * spreadsheet could interpret an untrusted name as a formula. Limits are
     * enforced per complete row so the result is never cut mid-field.
     */
    static final class ObservationCsv {
        static final int MAX_ROWS = 512;
        static final int MAX_CHARS = 131_072;
        static final int MAX_CELL_CODEPOINTS = 512;
        private final StringBuilder output = new StringBuilder();
        private int rows;
        private int omitted;

        ObservationCsv(String... header) {
            appendRow(false, (Object[]) header);
        }

        boolean add(Object... fields) {
            return appendRow(true, fields);
        }

        private boolean appendRow(boolean data, Object[] fields) {
            if (data && rows >= MAX_ROWS) {
                omitted++;
                return false;
            }
            StringBuilder row = new StringBuilder();
            for (int i = 0; i < fields.length; i++) {
                if (i > 0) row.append(',');
                appendField(row, fields[i]);
            }
            row.append("\r\n");
            if (output.length() + row.length() > MAX_CHARS) {
                if (data) omitted++;
                return false;
            }
            output.append(row);
            if (data) rows++;
            return true;
        }

        private static void appendField(StringBuilder row, Object value) {
            if (value == null) return;
            if (value instanceof Number || value instanceof Boolean) {
                row.append(value);
                return;
            }
            String text = safeCell(value.toString());
            row.append('"');
            for (int i = 0; i < text.length(); i++) {
                char character = text.charAt(i);
                if (character == '"') row.append('"');
                row.append(character);
            }
            row.append('"');
        }

        static String safeCell(String value) {
            if (value == null || value.isEmpty()) return "";
            StringBuilder text = new StringBuilder(Math.min(value.length(), MAX_CELL_CODEPOINTS));
            value.codePoints().limit(MAX_CELL_CODEPOINTS).forEach(codePoint -> {
                if (Character.isISOControl(codePoint)) text.append(' ');
                else text.appendCodePoint(codePoint);
            });
            int index = 0;
            while (index < text.length() && Character.isWhitespace(text.codePointAt(index))) {
                index += Character.charCount(text.codePointAt(index));
            }
            if (index < text.length()) {
                int first = text.codePointAt(index);
                if (first == '=' || first == '+' || first == '-' || first == '@') text.insert(0, '\'');
            }
            return text.toString();
        }

        int rows() {
            return rows;
        }

        int omitted() {
            return omitted;
        }

        String content() {
            return output.toString();
        }
    }

    private static ObservationCsv newEffectReport() {
        return new ObservationCsv("record", "dimension", "age_ticks", "sampled_entities", "eligible_entities",
            "sample_truncated", "entity_uuid", "entity_name", "entity_type", "x", "y", "z",
            "effect_id", "level_before", "level_after", "duration_ticks_at_scan");
    }

    private ObservationCsv buildEffectSnapshotReport(EffectCatalogSnapshot snapshot) {
        ObservationCsv report = newEffectReport();
        String dimension = snapshot.level().dimension().identifier().toString();
        long age = Math.max(0, effectCatalogTick - snapshot.tick());
        for (EffectSubject subject : snapshot.matchingSubjects()) {
            for (EffectEntry effect : subject.effects()) {
                report.add("effect_at_scan", dimension, age, snapshot.subjects().size(), snapshot.eligible(),
                    snapshot.truncated(), subject.uuid().toString(), subject.name(), subject.type(),
                    subject.x(), subject.y(), subject.z(), effect.id(), null,
                    (long) effect.amplifier() + 1, effect.durationTicks());
            }
        }
        return report;
    }

    private ObservationCsv buildEffectChangeReport(EffectCatalogSnapshot snapshot) {
        ObservationCsv report = newEffectReport();
        String dimension = snapshot.level().dimension().identifier().toString();
        for (EffectChange change : effectJournal.recent()) {
            EffectSubject subject = change.subject();
            Long before = change.before() < 0 ? null : (long) change.before() + 1;
            Long after = change.after() < 0 ? null : (long) change.after() + 1;
            report.add(change.kind().name(), dimension, Math.max(0, effectCatalogTick - change.tick()),
                null, null, null, subject.uuid().toString(),
                subject.name(), subject.type(), subject.x(), subject.y(), subject.z(), change.effectId(),
                before, after, null);
        }
        return report;
    }

    private void copyEffectReport(EffectCatalogMenu menu) {
        EffectCatalogSnapshot snapshot = effectCatalogSnapshot;
        if (!effectCatalogCurrent(snapshot)) {
            warning("The effect sample expired. Refresh the list before copying.");
            return;
        }
        if (menu.view == EffectCatalogView.Changes && !effectsCatalogChanges.get()) {
            warning("Enable the effect change journal before copying changes.");
            return;
        }
        ObservationCsv report = menu.view == EffectCatalogView.Changes
            ? buildEffectChangeReport(snapshot) : buildEffectSnapshotReport(snapshot);
        copyObservationReport(report, "effect");
    }

    private static ObservationCsv newRelationshipReport() {
        return new ObservationCsv("kind", "dimension", "age_ticks", "sampled_links", "eligible_links",
            "sample_truncated", "source_uuid", "source_name", "source_type", "source_x", "source_y", "source_z",
            "target_uuid", "target_name", "target_type", "target_x", "target_y", "target_z");
    }

    private ObservationCsv buildRelationshipReport(LinkSnapshot snapshot) {
        ObservationCsv report = newRelationshipReport();
        String dimension = snapshot.level().dimension().identifier().toString();
        long age = Math.max(0, linkTick - snapshot.tick());
        for (LinkPoint point : snapshot.links()) {
            LinkEndpoint source = point.source();
            LinkEndpoint target = point.target();
            report.add(point.kind().name(), dimension, age, snapshot.links().size(), snapshot.eligible(),
                snapshot.truncated(), source.uuid().toString(), source.name(), source.type(),
                source.x(), source.y(), source.z(), target.uuid().toString(), target.name(), target.type(),
                target.x(), target.y(), target.z());
        }
        return report;
    }

    private void copyRelationshipReport() {
        LinkSnapshot snapshot = linkSnapshot;
        if (!linkSnapshotCurrent(snapshot)) {
            warning("The relationship sample expired. Refresh the list before copying.");
            return;
        }
        copyObservationReport(buildRelationshipReport(snapshot), "relationship");
    }

    private void copyObservationReport(ObservationCsv report, String description) {
        if (report.rows() == 0) {
            warning("No %s observations are available to copy.", description);
            return;
        }
        mc.keyboardHandler.setClipboard(report.content());
        if (report.omitted() > 0) {
            info("Copied %d %s rows; %d exceeded the export limit.", report.rows(), description, report.omitted());
        } else {
            info("Copied %d %s rows as CSV.", report.rows(), description);
        }
    }


    private record Focus(ClientLevel level, int entityId, UUID uuid) {}

    private void toggleFocus(Entity entity) {
        if (!isInspectable(entity)) return;
        if (focus != null && focus.level() == mc.level && focus.uuid().equals(entity.getUUID())) {
            clearFocus();
            info("Cleared pinned entity.");
            return;
        }
        focus = new Focus(mc.level, entity.getId(), entity.getUUID());
        info("Pinned %s.", entity.getName().getString());
    }

    private void clearFocus() {
        focus = null;
    }

    private Entity focusedEntity() {
        if (focus == null || focus.level() != mc.level) return null;
        Entity entity = focus.level().getEntity(focus.entityId());
        return isInspectable(entity) && focus.uuid().equals(entity.getUUID()) ? entity : null;
    }

    private boolean isInspectable(Entity entity) {
        return entity != null && entity != mc.player && entity.level() == mc.level
            && !entity.isRemoved() && entity.isAlive();
    }

    @EventHandler
    private void onFocusKey(KeyInputEvent event) {
        if (event.action == KeyAction.Press && pinAimed.get().matches(event.input)) pinCrosshairEntity();
    }

    @EventHandler
    private void onFocusMouse(MouseClickEvent event) {
        if (event.action == KeyAction.Press && pinAimed.get().matches(event.input)) pinCrosshairEntity();
    }

    private void pinCrosshairEntity() {
        if (mc.gui.screen() != null || mc.player == null || mc.level == null) return;
        if (mc.hitResult instanceof EntityHitResult hit) toggleFocus(hit.getEntity());
        else if (focus != null) {
            clearFocus();
            info("Cleared pinned entity.");
        }
    }

    private record HudPanel(int x, int y, int width, int height) {
        int right() {
            return x + width;
        }

        int bottom() {
            return y + height;
        }

        void reserve(WorldMarkerLabelLayout layout, double scale) {
            layout.reserve(x * scale, y * scale, width * scale, height * scale);
        }

        boolean intersects(HudPanel other) {
            return other != null && x < other.right() && right() > other.x()
                && y < other.bottom() && bottom() > other.y();
        }
    }

    private static final int PANEL_MARGIN = 8;
    private static final int PANEL_BACKGROUND = 0xE218202A;
    private static final int PANEL_BORDER = 0xFF526271;
    private static final int PANEL_FG = 0xFFF1F5F9;
    private static final int PANEL_MUTED = 0xFFB6C2CF;

    private boolean showUtilityHud() {
        return mc.level != null && mc.player != null && !mc.gui.hud.isHidden();
    }

    private HudPanel radarPanel(Render2DEvent event) {
        if (!radar.get() || !showUtilityHud()) return null;
        int size = Math.min(radarSize.get(), Math.min(event.screenWidth - 2 * PANEL_MARGIN, event.screenHeight - 56));
        if (size < 48) return null;
        int x = radarCorner.get() == PanelCorner.Left ? PANEL_MARGIN : event.screenWidth - PANEL_MARGIN - size;
        return new HudPanel(x, PANEL_MARGIN, size, size);
    }

    private HudPanel focusPanel(Render2DEvent event, HudPanel radarPanel) {
        int width = Math.min(event.screenWidth - 2 * PANEL_MARGIN, 206);
        // Reserve a stable panel height as held items and health change.
        int height = 38 + (focusCoordinates.get() ? 10 : 0) + (focusEquipment.get() ? 10 : 0);
        if (width < 84) return null;
        HudPanel panel = new HudPanel((event.screenWidth - width) / 2, PANEL_MARGIN, width, height);
        if (panel.intersects(radarPanel)) {
            panel = new HudPanel(panel.x(), radarPanel.bottom() + PANEL_MARGIN, width, height);
        }
        return panel.bottom() <= event.screenHeight - 42 ? panel : null;
    }

    private void reserveUtilityHud(WorldMarkerLabelLayout layout, Render2DEvent event) {
        if (!showUtilityHud()) return;
        HudPanel radarPanel = radarPanel(event);
        double scale = mc.getWindow().getGuiScale();
        if (radarPanel != null) radarPanel.reserve(layout, scale);
        Entity target = focusCard.get() ? focusedEntity() : null;
        HudPanel focusedPanel = target != null && target != mc.getCameraEntity() ? focusPanel(event, radarPanel) : null;
        if (focusedPanel != null) focusedPanel.reserve(layout, scale);
        HudPanel watchPanel = watchPanel(event, radarPanel, focusedPanel);
        if (watchPanel != null) watchPanel.reserve(layout, scale);
        HudPanel activityPanel = activityPanelBounds(event, radarPanel, focusedPanel, watchPanel);
        if (activityPanel != null) activityPanel.reserve(layout, scale);
        HudPanel reviewPanel = motionReviewPanel(event, radarPanel, focusedPanel, watchPanel, activityPanel);
        if (reviewPanel != null) reviewPanel.reserve(layout, scale);
    }

    @EventHandler
    private void onUtilityHud(Render2DEvent event) {
        if (!showUtilityHud()) return;
        HudPanel radarPanel = radarPanel(event);
        Entity target = focusedEntity();
        if (radarPanel != null) drawRadar(event, radarPanel, target);
        boolean showFocus = target != null && target != mc.getCameraEntity();
        HudPanel focusedPanel = showFocus && focusCard.get() ? focusPanel(event, radarPanel) : null;
        HudPanel watchPanel = watchPanel(event, radarPanel, focusedPanel);
        if (watchPanel != null) drawWatchPanel(event, watchPanel);
        HudPanel activityPanel = activityPanelBounds(event, radarPanel, focusedPanel, watchPanel);
        if (activityPanel != null) drawActivityPanel(event, activityPanel);
        HudPanel reviewPanel = motionReviewPanel(event, radarPanel, focusedPanel, watchPanel, activityPanel);
        if (reviewPanel != null) drawMotionReviewPanel(event, reviewPanel);
        if (!showFocus) return;
        if (focusMarker.get()) drawFocusMarker(event, target);
        if (focusedPanel != null) drawFocusCard(event, focusedPanel, target);
    }

    private final Vector3d focusProjection = new Vector3d();
    private final Vector2d focusAnchor = new Vector2d();
    private final Vector2d focusDirection = new Vector2d();

    private void drawFocusMarker(Render2DEvent event, Entity entity) {
        double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX());
        double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) + entity.getBbHeight() + 0.2;
        double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ());
        boolean projected = NametagUtils.projectHudPoint(x, y, z, focusProjection);
        boolean edge = NametagUtils.to2DPointEdge(projected, focusProjection, x, y, z, 13, focusAnchor, focusDirection);
        if (edge && !focusEdge.get() || !edge && !projected) return;

        Color color = focusColor.get();
        Renderer2D.COLOR.begin();
        if (edge) {
            HotbarBounds hotbar = hotbarBounds();
            if (hotbar != null) hotbar.move(focusAnchor, focusDirection);
            HorizonMarker.arrow(focusAnchor.x, focusAnchor.y, focusDirection.x, focusDirection.y, color);
        } else {
            double px = focusProjection.x;
            double py = focusProjection.y;
            Renderer2D.COLOR.line(px - 5, py, px, py - 5, color);
            Renderer2D.COLOR.line(px, py - 5, px + 5, py, color);
            Renderer2D.COLOR.line(px + 5, py, px, py + 5, color);
            Renderer2D.COLOR.line(px, py + 5, px - 5, py, color);
        }
        Renderer2D.COLOR.render();
    }

    private void drawFocusCard(Render2DEvent event, HudPanel panel, Entity entity) {
        LiveRow row = readLiveRow(entity, mc.player.position(), focusEquipment.get());
        int accent = withAlpha(focusColor.get(), 255);
        drawPanel(event, panel, accent);
        int x = panel.x() + 6;
        int width = panel.width() - 12;
        int y = panel.y() + 5;
        drawHudText(event, "PIN · " + row.name(), x, y, width, accent);
        String distance = distanceText(row.distanceSquared());
        String vitality = row.vitality();
        drawHudText(event, vitality.isEmpty() ? distance : vitality + " · " + distance, x, y + 10, width, PANEL_FG);
        drawHudText(event, heightText(row.deltaY()) + " · " + row.type(), x, y + 20, width, PANEL_MUTED);
        y += 30;
        if (focusCoordinates.get()) {
            BlockPos pos = row.pos();
            drawHudText(event, pos.getX() + ", " + pos.getY() + ", " + pos.getZ(), x, y, width, PANEL_MUTED);
            y += 10;
        }
        if (focusEquipment.get()) {
            String equipment = row.equipment();
            drawHudText(event, equipment.isEmpty() ? "No equipment shown" : equipment, x, y, width, PANEL_MUTED);
        }
        if (!vitality.isEmpty()) drawHealthBar(event, panel, row);
    }

    private void drawHealthBar(Render2DEvent event, HudPanel panel, LiveRow row) {
        int x = panel.x() + 1;
        int y = panel.bottom() - 3;
        int width = panel.width() - 2;
        int health = (int) Math.round(width * healthFraction(row.health(), row.maximumHealth()));
        int absorption = (int) Math.round((width - health) * healthFraction(row.absorption(), row.maximumHealth()));
        event.graphics.fill(x, y, x + width, y + 2, 0xFF192127);
        if (health > 0) event.graphics.fill(x, y, x + health, y + 2, 0xFF62D893);
        if (absorption > 0) event.graphics.fill(x + health, y, x + health + absorption, y + 2, 0xFFF0CF76);
    }

    static double healthFraction(float health, float maximum) {
        if (!Float.isFinite(health) || !Float.isFinite(maximum) || maximum <= 0) return 0;
        return Math.clamp(health / (double) maximum, 0, 1);
    }

    private static String distanceText(double squaredDistance) {
        return Double.isFinite(squaredDistance) && squaredDistance >= 0
            ? Math.round(Math.sqrt(squaredDistance)) + " m" : "? m";
    }

    private void drawPanel(Render2DEvent event, HudPanel panel, int accent) {
        event.graphics.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), PANEL_BORDER);
        event.graphics.fill(panel.x() + 1, panel.y() + 1, panel.right() - 1, panel.bottom() - 1, PANEL_BACKGROUND);
        event.graphics.fill(panel.x() + 1, panel.y() + 1, panel.right() - 1, panel.y() + 2, accent);
    }

    private void drawHudText(Render2DEvent event, String text, int x, int y, int width, int color) {
        if (width <= 0 || text.isEmpty()) return;
        if (mc.font.width(text) > width) {
            int ellipsisWidth = mc.font.width("…");
            if (ellipsisWidth > width) return;
            text = mc.font.plainSubstrByWidth(text, width - ellipsisWidth) + "…";
        }
        event.graphics.text(mc.font, text, x, y, color);
    }

    private static int withAlpha(Color color, int alpha) {
        return (alpha << 24) | (color.r << 16) | (color.g << 8) | color.b;
    }

    private record RadarPoint(int id, UUID uuid, double distanceSquared) {}
    private record RadarConfig(int range, int height, int limit) {}
    private static final Comparator<RadarPoint> RADAR_NEAREST = Comparator
        .comparingDouble(RadarPoint::distanceSquared).thenComparingInt(RadarPoint::id);
    private final PriorityQueue<RadarPoint> radarHeap = new PriorityQueue<>(RADAR_NEAREST.reversed());
    private final List<RadarPoint> radarPoints = new ArrayList<>();
    private ClientLevel radarLevel;
    private RadarConfig radarConfig;
    private int radarEligible;
    private int radarRefreshTicks;
    private final Vector2d radarOffset = new Vector2d();

    private void clearRadar() {
        radarHeap.clear();
        radarPoints.clear();
        radarLevel = null;
        radarConfig = null;
        radarEligible = 0;
        radarRefreshTicks = 0;
    }

    private void refreshRadar() {
        if (!radar.get() || mc.level == null || mc.player == null) {
            if (radarLevel != null) clearRadar();
            return;
        }
        int range = radarRange.get();
        int height = radarHeight.get();
        int limit = radarLimit.get();
        if (radarLevel == mc.level && radarConfig != null
            && radarConfig.range() == range && radarConfig.height() == height && radarConfig.limit() == limit
            && --radarRefreshTicks > 0) return;

        radarLevel = mc.level;
        radarConfig = new RadarConfig(range, height, limit);
        radarRefreshTicks = 4;
        radarEligible = 0;
        radarHeap.clear();
        Vec3 body = mc.player.position();
        for (Entity entity : radarLevel.entitiesForRendering()) {
            if (!isInspectable(entity) || !entities.get().contains(entity.getType())) continue;
            double dx = entity.getX() - body.x;
            double dz = entity.getZ() - body.z;
            double distance = dx * dx + dz * dz;
            if (!radarIncludes(distance, entity.getY() - body.y, range, height)) continue;
            radarEligible++;
            int id = entity.getId();
            if (radarHeap.size() >= limit) {
                RadarPoint last = radarHeap.element();
                int comparison = Double.compare(distance, last.distanceSquared());
                if (comparison > 0 || comparison == 0 && id >= last.id()) continue;
                radarHeap.remove();
            }
            radarHeap.add(new RadarPoint(id, entity.getUUID(), distance));
        }
        radarPoints.clear();
        radarPoints.addAll(radarHeap);
        radarPoints.sort(RADAR_NEAREST);
        radarHeap.clear();
    }

    static boolean radarIncludes(double distanceSquared, double dy, int range, int height) {
        return Double.isFinite(dy) && withinDistance(distanceSquared, range)
            && (height == 0 || Math.abs(dy) <= height);
    }

    static void rotateRadar(double dx, double dz, double sin, double cos, Vector2d output) {
        // Minecraft's yaw 0 faces +Z; increasing yaw turns toward -X.
        output.set(-dx * cos - dz * sin, dx * sin - dz * cos);
    }

    private record RadarFrame(double x, double y, double z, int cx, int cy, int radius, int range, int height,
                              boolean headingUp, double sin, double cos, float tickDelta) {
        double dx(Entity entity) {
            return Mth.lerp(tickDelta, entity.xOld, entity.getX()) - x;
        }

        double dy(Entity entity) {
            return Mth.lerp(tickDelta, entity.yOld, entity.getY()) - y;
        }

        double dz(Entity entity) {
            return Mth.lerp(tickDelta, entity.zOld, entity.getZ()) - z;
        }

        boolean includes(Entity entity) {
            double dx = dx(entity);
            double dz = dz(entity);
            return radarIncludes(dx * dx + dz * dz, dy(entity), range, height);
        }
    }

    private void drawRadar(Render2DEvent event, HudPanel panel, Entity focusTarget) {
        int neutral = 0xFF72B9DE;
        drawPanel(event, panel, neutral);
        int range = radarRange.get();
        int cx = panel.x() + panel.width() / 2;
        int cy = panel.y() + panel.height() / 2;
        int radius = (Math.min(panel.width(), panel.height()) - 30) / 2;
        boolean headingUp = radarOrientation.get() == RadarOrientation.HeadingUp;
        double yaw = Math.toRadians(mc.player.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        drawRadarGuide(event, cx, cy, radius, headingUp, sin, cos);
        int dots = 0;
        if (radarLevel == mc.level) {
            int limit = radarLimit.get();
            int height = radarHeight.get();
            double x = Mth.lerp(event.tickDelta, mc.player.xOld, mc.player.getX());
            double y = Mth.lerp(event.tickDelta, mc.player.yOld, mc.player.getY());
            double z = Mth.lerp(event.tickDelta, mc.player.zOld, mc.player.getZ());
            RadarFrame frame = new RadarFrame(x, y, z, cx, cy, radius, range, height, headingUp, sin, cos, event.tickDelta);
            boolean showPin = focusTarget != null && entities.get().contains(focusTarget.getType()) && frame.includes(focusTarget);
            dots = drawRadarDots(event, frame, showPin ? focusTarget : null, limit - (showPin ? 1 : 0));
            if (showPin) {
                drawRadarEntity(event, frame, focusTarget, true);
                dots++;
            }
        }
        drawHudText(event, "RADAR · " + range + " m", panel.x() + 5, panel.y() + 4, panel.width() - 10, neutral);
        if (radarShowCounts.get()) {
            int eligible = radarLevel == mc.level ? radarEligible : 0;
            drawHudText(event, dots + " shown / " + eligible + " seen", panel.x() + 5, panel.bottom() - 11,
                panel.width() - 10, PANEL_MUTED);
        }
    }

    private final List<Entity> radarDrawOrder = new ArrayList<>();

    private int drawRadarDots(Render2DEvent event, RadarFrame frame, Entity pinned, int limit) {
        radarDrawOrder.clear();
        try {
            for (RadarPoint point : radarPoints) {
                if (radarDrawOrder.size() >= limit) break;
                Entity entity = radarLevel.getEntity(point.id());
                if (entity == pinned || !isInspectable(entity) || !entity.getUUID().equals(point.uuid())
                    || !entities.get().contains(entity.getType()) || !frame.includes(entity)) continue;
                radarDrawOrder.add(entity);
            }
            // Draw far to near so the nearest dot wins where dots overlap.
            for (int i = radarDrawOrder.size() - 1; i >= 0; i--) {
                drawRadarEntity(event, frame, radarDrawOrder.get(i), false);
            }
            return radarDrawOrder.size();
        } finally {
            radarDrawOrder.clear();
        }
    }

    private void drawRadarGuide(Render2DEvent event, int cx, int cy, int radius, boolean headingUp, double sin, double cos) {
        int guide = 0xFF384B5D;
        event.graphics.fill(cx - radius, cy, cx + radius + 1, cy + 1, guide);
        event.graphics.fill(cx, cy - radius, cx + 1, cy + radius + 1, guide);
        for (int step = -1; step <= 1; step += 2) {
            int midX = cx + step * radius / 2;
            int midY = cy + step * radius / 2;
            event.graphics.fill(midX, cy - 2, midX + 1, cy + 3, PANEL_BORDER);
            event.graphics.fill(cx - 2, midY, cx + 3, midY + 1, PANEL_BORDER);
        }
        // The white tick points forward in either orientation; north-up uses world axes.
        int tipX = cx + (headingUp ? 0 : (int) Math.round(-sin * 5));
        int tipY = cy + (headingUp ? -5 : (int) Math.round(cos * 5));
        event.graphics.fill(tipX - 1, tipY - 1, tipX + 2, tipY + 2, PANEL_FG);
        event.graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, PANEL_FG);
    }

    private void drawRadarEntity(Render2DEvent event, RadarFrame frame, Entity entity, boolean pinned) {
        double dx = frame.dx(entity);
        double dz = frame.dz(entity);
        if (frame.headingUp()) rotateRadar(dx, dz, frame.sin(), frame.cos(), radarOffset);
        else radarOffset.set(dx, dz);

        int px = frame.cx() + (int) Math.round(radarOffset.x * frame.radius() / frame.range());
        int py = frame.cy() + (int) Math.round(radarOffset.y * frame.radius() / frame.range());
        int size = pinned ? 2 : 1;
        int color = withAlpha(pinned ? focusColor.get() : getEntityTypeColor(entity), 255);
        if (pinned) event.graphics.fill(px - 3, py - 3, px + 4, py + 4, 0xFF10151A);
        event.graphics.fill(px - size, py - size, px + size + 1, py + size + 1, color);
        if (radarHeightMarks.get()) {
            double dy = frame.dy(entity);
            if (dy >= 4) event.graphics.fill(px, py - size - 2, px + 1, py - size, color);
            else if (dy <= -4) event.graphics.fill(px, py + size + 1, px + 1, py + size + 3, color);
        }
    }

    static boolean withinDistance(double distanceSquared, int range) {
        return Double.isFinite(distanceSquared) && distanceSquared >= 0
            && (range == 0 || distanceSquared <= (double) range * range);
    }

    private boolean inLiveRange(Entity entity) {
        int range = liveRenderRange.get();
        return range == 0 || withinDistance(entity.distanceToSqr(mc.gameRenderer.mainCamera().position()), range);
    }

    // Box

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        Mode currentMode = mode.get();
        drawEntityGroupBoxes(event);
        drawDroppedItemBoxes(event);
        drawFrameBoxes(event);
        drawProjectileBoxes(event);
        drawProjectileTrails(event);
        drawObservedLinks(event);
        renderMotionReview(event);
        boolean drawLinks = relationshipLines.get();
        if (showLastSeenMarkers()) {
            int limit = historicalMarkerLimit(), drawn = 0;
            for (LastSeen entry : lastSeenEntities.reversed().values()) {
                if (!entities.get().contains(entry.type())) continue;
                drawLastSeenBox(event.renderer, entry.box(), lastSeenColor.get());
                if (++drawn == limit) break;
            }
        }
        if (motionTrails.get()) drawMotionTrails(event);
        if (currentMode == Mode._2D && !drawLinks) return;

        if (currentMode != Mode._2D) count = 0;

        Entity target = null;
        if (highlightTarget.get() && targetHitbox.get() && mc.hitResult instanceof EntityHitResult hr)
            target = hr.getEntity();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (drawLinks) {
                drawRelationship(event, entity, entity.getVehicle(), rideLinkColor.get());
                if (entity instanceof Leashable leashable) {
                    drawRelationship(event, entity, leashable.getLeashHolder(), leashLinkColor.get());
                }
            }

            if (currentMode == Mode._2D || (target != entity && shouldSkip(entity))) continue;
            if (target == entity || currentMode == Mode.Box || currentMode == Mode.Wireframe) drawBoundingBox(event, entity);
            count++;
        }
    }

    private void drawMotionTrails(Render3DEvent event) {
        if (mc.level == null || lastSeenLevel != mc.level) return;
        long now = System.nanoTime(), maxAge = motionTrailSeconds.get() * 1_000_000_000L;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!motionHistory.contains(entity.getUUID()) || entity.isRemoved() || shouldSkip(entity)) continue;
            Color color = getColor(entity);
            if (color == null || color.a == 0) continue;
            ESPMotionHistory.Point previous = null;
            for (ESPMotionHistory.Point point : motionHistory.points(entity.getUUID())) {
                if (previous != null) {
                    trailStartColor.set(color).a(ESPMotionHistory.alpha(color.a, previous.time(), now, maxAge));
                    trailEndColor.set(color).a(ESPMotionHistory.alpha(color.a, point.time(), now, maxAge));
                    if (trailStartColor.a > 0 || trailEndColor.a > 0) {
                        event.renderer.line(previous.x(), previous.y(), previous.z(), point.x(), point.y(), point.z(),
                            trailStartColor, trailEndColor);
                    }
                }
                previous = point;
            }
        }
    }

    private static void drawLastSeenBox(Renderer3D renderer, AABB box, Color color) {
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
            double px = x == 0 ? box.minX : box.maxX, pz = z == 0 ? box.minZ : box.maxZ;
            dashedLine(renderer, px, box.minY, pz, px, box.maxY, pz, color);
        }
        for (int y = 0; y < 2; y++) {
            double py = y == 0 ? box.minY : box.maxY;
            dashedLine(renderer, box.minX, py, box.minZ, box.maxX, py, box.minZ, color);
            dashedLine(renderer, box.minX, py, box.maxZ, box.maxX, py, box.maxZ, color);
            dashedLine(renderer, box.minX, py, box.minZ, box.minX, py, box.maxZ, color);
            dashedLine(renderer, box.maxX, py, box.minZ, box.maxX, py, box.maxZ, color);
        }
    }

    private static void dashedLine(Renderer3D renderer, double x1, double y1, double z1, double x2, double y2, double z2, Color color) {
        for (int i = 0; i < 4; i += 2) {
            double start = i / 4.0, end = (i + 1) / 4.0;
            renderer.line(Mth.lerp(start, x1, x2), Mth.lerp(start, y1, y2), Mth.lerp(start, z1, z2),
                Mth.lerp(end, x1, x2), Mth.lerp(end, y1, y2), Mth.lerp(end, z1, z2), color);
        }
    }

    private boolean showLastSeenMarkers() {
        return lastSeen.get() && mc.level != null && lastSeenLevel == mc.level
            && lastSeenColor.get().a > 0 && !lastSeenEntities.isEmpty();
    }

    private int historicalMarkerLimit() {
        int limit = lastSeenRenderLimit.get();
        return limit == 0 ? Integer.MAX_VALUE : limit;
    }

    @EventHandler
    private void onLastSeenLabels(Render2DEvent event) {
        if (!showLastSeenMarkers()) return;
        lastSeenEdgeHints.clear();
        lastSeenLabelLayout.clear();
        WorldMarkerHudSpace.reserve(lastSeenLabelLayout, event.graphics);
        reserveUtilityHud(lastSeenLabelLayout, event);
        long now = System.nanoTime();
        Vec3 camera = lastSeenDistance.get() ? mc.gameRenderer.mainCamera().position() : null;
        boolean edges = lastSeenEdges.get();
        HotbarBounds hotbar = edges ? hotbarBounds() : null;
        double scale = mc.getWindow().calculateScale(1, false);
        int limit = historicalMarkerLimit(), drawn = 0;
        Color color = lastSeenColor.get();

        lastSeenLabelBatch.begin(event.graphics);
        for (LastSeen entry : lastSeenEntities.reversed().values()) {
            if (!entities.get().contains(entry.type())) continue;
            AABB box = entry.box();
            boolean projected = edges && NametagUtils.to2DBox(box, 0, 0, 0, pos1, pos2);
            boolean edge = edges && NametagUtils.to2DEdge(projected, pos1, pos2, box, 0, 0, 0, 12, edgeAnchor, edgeDirection);
            if (edge) {
                if (hotbar != null) hotbar.move(edgeAnchor, edgeDirection);
                lastSeenEdgeHints.add(new LastSeenEdge(edgeAnchor.x, edgeAnchor.y, edgeDirection.x, edgeDirection.y));
                // The arrow uses projection units; the shared label batch takes physical pixels.
                lastSeenLabelPos.set((edgeAnchor.x - edgeDirection.x * 16) * scale,
                    (edgeAnchor.y - edgeDirection.y * 16) * scale, 0);
            } else {
                lastSeenLabelPos.set((box.minX + box.maxX) / 2, box.maxY + 0.25, (box.minZ + box.maxZ) / 2);
            }
            lastSeenLabelBatch.add(lastSeenLabelPos, lastSeenLabel(entry, now, camera), color, lastSeenLabelLayout, edge);
            if (++drawn == limit) break;
        }
        lastSeenLabelBatch.end(event.graphics);

        if (lastSeenEdgeHints.isEmpty()) return;
        Renderer2D.COLOR.begin();
        for (LastSeenEdge edge : lastSeenEdgeHints) {
            double x = edge.x(), y = edge.y(), dx = edge.dx(), dy = edge.dy();
            double tipX = x + dx * 7, tipY = y + dy * 7;
            double leftX = x - dx * 5 + dy * 5, leftY = y - dy * 5 - dx * 5;
            double rightX = x - dx * 5 - dy * 5, rightY = y - dy * 5 + dx * 5;
            Renderer2D.COLOR.line(tipX, tipY, leftX, leftY, color);
            Renderer2D.COLOR.line(leftX, leftY, rightX, rightY, color);
            Renderer2D.COLOR.line(rightX, rightY, tipX, tipY, color);
        }
        Renderer2D.COLOR.render();

    }

    private static String lastSeenLabel(LastSeen entry, long now, Vec3 camera) {
        double distanceSquared = Double.NaN;
        if (camera != null) {
            AABB box = entry.box();
            double dx = (box.minX + box.maxX) / 2 - camera.x;
            double dy = (box.minY + box.maxY) / 2 - camera.y;
            double dz = (box.minZ + box.maxZ) / 2 - camera.z;
            distanceSquared = dx * dx + dy * dy + dz * dz;
        }
        return ESPLastSeenText.format(entry.name(), entry.seenAt(), now, distanceSquared);
    }

    private void drawRelationship(Render3DEvent event, Entity source, Entity endpoint, Color color) {
        if (endpoint == null || source == endpoint || source.isRemoved() || endpoint.isRemoved()
            || endpoint.level() != mc.level || color.a == 0) return;
        if (ignoreSelf.get() && (source == mc.player || endpoint == mc.player)) return;

        int alpha = Math.max(relationshipAlpha(source), relationshipAlpha(endpoint));
        if (alpha == 0) return;

        float delta = event.tickDelta;
        event.renderer.line(
            Mth.lerp(delta, source.xOld, source.getX()),
            Mth.lerp(delta, source.yOld, source.getY()) + source.getBbHeight() / 2.0,
            Mth.lerp(delta, source.zOld, source.getZ()),
            Mth.lerp(delta, endpoint.xOld, endpoint.getX()),
            Mth.lerp(delta, endpoint.yOld, endpoint.getY()) + endpoint.getBbHeight() / 2.0,
            Mth.lerp(delta, endpoint.zOld, endpoint.getZ()),
            relationshipColor.set(color).a(color.a * alpha / 255)
        );
    }

    private int relationshipAlpha(Entity entity) {
        if (shouldSkip(entity)) return 0;
        Color color = getColor(entity);
        return color == null ? 0 : color.a;
    }

    private void drawBoundingBox(Render3DEvent event, Entity entity) {
        Color color = getColor(entity);
        if (color == null) return;
        lineColor.set(color);
        sideColor.set(color).a((int) (sideColor.a * fillOpacity.get()));

        if (mode.get() == Mode.Wireframe) {
            WireframeEntityRenderer.render(event, entity, 1, sideColor, lineColor, shapeMode.get());
        }

        boolean target = drawAsTarget(entity);

        if (mode.get() == Mode.Box || (targetHitbox.get() && target)) {
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();

            ShapeMode shape = shapeMode.get();
            if (target && mode.get() != Mode.Box) shape = ShapeMode.Lines;
            if (target) lineColor.set(targetHitboxColor.get());

            AABB box = entity.getBoundingBox();
            event.renderer.box(x + box.minX, y + box.minY, z + box.minZ, x + box.maxX, y + box.maxY, z + box.maxZ, sideColor, lineColor, shape, 0);
        }
    }

    // 2D

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (mode.get() != Mode._2D || mc.level == null) return;

        overlay.reset();
        entityLabelCandidates.clear();
        boolean drawLabels = entityLabels.get();
        var cameraPos = mc.gameRenderer.mainCamera().position();
        double scale = mc.getWindow().calculateScale(1, false);
        double screenWidth = mc.getWindow().getWidth() / scale, screenHeight = mc.getWindow().getHeight() / scale;
        boolean drawEdges = offscreenIndicators.get();
        boolean pulse = pulse2d.get();
        double pulseFactor = pulse ? ESPPulse.factor(System.nanoTime(), pulseSpeed.get()) : 1;
        HotbarBounds hotbar = drawEdges ? hotbarBounds() : null;

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (shouldSkip(entity)) continue;

            Color color = getColor(entity);
            if (color == null) continue;
            if (pulse) {
                pulseColor.set(color).a(ESPPulse.alpha(color.a, pulseFactor));
                color = pulseColor;
            }

            AABB box = entity.getBoundingBox();
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();

            boolean projected = NametagUtils.to2DBox(box, x, y, z, pos1, pos2);
            if (drawEdges && NametagUtils.to2DEdge(projected, pos1, pos2, box, x, y, z, 12, edgeAnchor, edgeDirection)) {
                if (hotbar != null) hotbar.move(edgeAnchor, edgeDirection);
                overlay.addArrow(edgeAnchor.x, edgeAnchor.y, edgeDirection.x, edgeDirection.y, color);
                if (drawLabels && color.a > 0) {
                    entityLabelCandidates.add(new EntityLabel(entity, entity.distanceToSqr(cameraPos),
                        (edgeAnchor.x - edgeDirection.x * 16) * scale, (edgeAnchor.y - edgeDirection.y * 16) * scale,
                        0, new Color(color), true));
                }
            } else if (projected) {
                overlay.addBox(pos1.x, pos1.y, pos2.x, pos2.y, color);
                if (drawLabels && color.a > 0 && pos2.x >= 0 && pos1.x <= screenWidth && pos2.y >= 0 && pos1.y <= screenHeight) {
                    entityLabelCandidates.add(new EntityLabel(entity, entity.distanceToSqr(cameraPos),
                        (box.minX + box.maxX) / 2 + x, box.maxY + y + 0.2, (box.minZ + box.maxZ) / 2 + z, new Color(color), false));
                }
            }
        }

        count = overlay.size();
        overlay.render(Renderer2D.COLOR, shapeMode.get(), fillOpacity.get(),
            outlineStyle.get() == OutlineStyle.Corners, outlineContrast.get());

        if (drawLabels) drawEntityLabels(event, false);
    }

    @EventHandler
    private void onShaderLabels(Render2DEvent event) {
        if ((mode.get() != Mode.Shader && mode.get() != Mode.Glow) || !shaderEntityLabels.get()
            || mc.level == null || mc.player == null) return;
        entityLabelCandidates.clear();
        var camera = mc.gameRenderer.mainCamera().position();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (shouldSkip(entity)) continue;
            Color color = getColor(entity);
            if (color == null || color.a == 0) continue;
            AABB box = entity.getBoundingBox();
            double x = Mth.lerp(event.tickDelta, entity.xOld, entity.getX()) - entity.getX();
            double y = Mth.lerp(event.tickDelta, entity.yOld, entity.getY()) - entity.getY();
            double z = Mth.lerp(event.tickDelta, entity.zOld, entity.getZ()) - entity.getZ();
            entityLabelCandidates.add(new EntityLabel(entity, entity.distanceToSqr(camera),
                (box.minX + box.maxX) / 2 + x, box.maxY + y + 0.2, (box.minZ + box.maxZ) / 2 + z,
                new Color(color), false));
        }
        drawEntityLabels(event, true);
    }

    private void drawEntityLabels(Render2DEvent event, boolean showHeldItem) {
        if (entityLabelCandidates.isEmpty()) return;
        entityLabelCandidates.sort(prioritizePlayerLabels.get() ? PLAYER_LABEL_FIRST : CLOSEST_LABEL_FIRST);
        entityLabelLayout.clear();
        if (avoidHudLabels.get()) WorldMarkerHudSpace.reserve(entityLabelLayout, event.graphics);
        reserveUtilityHud(entityLabelLayout, event);
        entityLabelBatch.begin(event.graphics);
        int limit = labelRenderLimit.get();
        int range = labelRenderRange.get();
        for (EntityLabel label : entityLabelCandidates) {
            if (limit > 0 && entityLabelBatch.size() >= limit) break;
            if (!withinDistance(label.distanceSquared(), range)) continue;
            Entity entity = label.entity();
            String name = entity.getName().getString();
            String text;
            String compact = null;
            if (showHeldItem) {
                LivingEntity living = entity instanceof LivingEntity e ? e : null;
                String mainHand = living == null ? null : itemName(living.getMainHandItem());
                String offHand = living == null || !shaderEquipmentDetails.get() ? null : itemName(living.getOffhandItem());
                int armorSlots = living == null || !shaderEquipmentDetails.get() ? 0 : armorSlots(living);
                compact = ESPLabelText.format(name, label.distanceSquared(), null);
                text = ESPLabelText.withEquipment(compact, mainHand, offHand, armorSlots);
            } else {
                Float health = entity instanceof LivingEntity living ? living.getHealth() : null;
                text = ESPLabelText.format(name, label.distanceSquared(), health);
                if (health != null && compactHealthLabels.get()) compact = ESPLabelText.format(name, label.distanceSquared(), null);
            }
            entityLabelPos.set(label.x(), label.y(), label.z());
            entityLabelBatch.add(entityLabelPos, text, compact, label.color(), entityLabelLayout, label.screenSpace());
        }
        entityLabelBatch.end(event.graphics, showHeldItem);
    }

    private static String itemName(ItemStack item) {
        return item.isEmpty() ? null : item.getHoverName().getString();
    }

    private static int armorSlots(LivingEntity entity) {
        int count = 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (!entity.getItemBySlot(slot).isEmpty()) count++;
        }
        return count;
    }

    public float glowStrength() {
        return (float) (glowMultiplier.get() * (softGlow.get() && glowPulse.get() ? ESPPulse.factor(System.nanoTime(), glowPulseSpeed.get()) : 1));
    }

    private HotbarBounds hotbarBounds() {
        if (!avoidHotbar.get()) return null;
        var window = mc.getWindow();
        double scale = window.calculateScale(1, false);
        return new HotbarBounds(window.getWidth() / scale, window.getHeight() / scale, window.getGuiScale() / scale);
    }

    private record HotbarBounds(double width, double height, double guiScale) {
        void move(Vector2d anchor, Vector2d direction) {
            ESPOutlineGeometry.avoidHotbar(anchor, direction, width, height, guiScale);
        }
    }

    public boolean forceRender() {
        return isActive() && (mode.get() == Mode.Shader || mode.get() == Mode.Glow);
    }

    // Utils

    public boolean drawAsTarget(Entity entity) {
        return highlightTarget.get() && mc.hitResult instanceof EntityHitResult hr && hr.getEntity() == entity;
    }

    private int getAuraTargetRank(Entity entity) {
        return highlightAuraTargets.get() ? Modules.get().get(KillAura.class).getEngagedTargetRank(entity) : 0;
    }

    public boolean shouldSkip(Entity entity) {
        if (!inLiveRange(entity)) return true;
        if (drawAsTarget(entity)) return false;
        if (entity == mc.player && ignoreSelf.get()) return true;
        if (entity == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) return true;
        return !entities.get().contains(entity.getType()) && getAuraTargetRank(entity) == 0;
    }

    public boolean shouldSkip(EntityType<?> entityType) {
        return !entities.get().contains(entityType);
    }

    public Color getColor(Entity entity) {
        if (!inLiveRange(entity)) return null;
        Color color;
        double alpha = 1;

        if (drawAsTarget(entity)) {
            color = targetColor.get();
        } else {
            int auraRank = getAuraTargetRank(entity);
            if (auraRank > 0) {
                color = auraRank == 1 ? auraPrimaryColor.get() : auraSecondaryColor.get();
            } else {
                if (!entities.get().contains(entity.getType())) return null;
                alpha = getFadeAlpha(entity);
                if (alpha == 0) return null;
                color = highlightInvisible.get() && entity.isInvisible() ? invisibleColor.get() : getEntityTypeColor(entity);
            }
        }

        return baseColor.set(color.r, color.g, color.b, (int) (color.a * alpha));
    }

    private double getFadeAlpha(Entity entity) {
        double dist = PlayerUtils.squaredDistanceToCamera(entity.getX(), entity.getY() + entity.getEyeHeight(entity.getPose()), entity.getZ());
        return ESPDistance.fadeAlpha(dist, fadeDistance.get());
    }

    public Color getEntityTypeColor(Entity entity) {
        if (colorMode.get() == ESPColorMode.EntityType) {
            if (entity instanceof Player player) {
                return PlayerUtils.getPlayerColor(player, playersColor.get());
            } else {
                return switch (entity.getType().getCategory()) {
                    case CREATURE -> animalsColor.get();
                    case WATER_AMBIENT, WATER_CREATURE, UNDERGROUND_WATER_CREATURE, AXOLOTLS -> waterAnimalsColor.get();
                    case MONSTER -> monstersColor.get();
                    case AMBIENT -> ambientColor.get();
                    default -> miscColor.get();
                };
            }
        }

        if (friendOverride.get() && entity instanceof Player player
            && Friends.get().isFriend(player)) {
            return Config.get().friendColor.get();
        }

        if (colorMode.get() == ESPColorMode.Health)
            return EntityUtils.getColorFromHealth(entity, nonLivingEntityColor.get());
        else return EntityUtils.getColorFromDistance(entity);
    }

    @Override
    public String getInfoString() {
        return Integer.toString(count);
    }

    public boolean isShader() {
        return isActive() && mode.get() == Mode.Shader;
    }

    public boolean isGlow() {
        return isActive() && mode.get() == Mode.Glow;
    }

    public enum ESPColorMode {
        EntityType,
        Distance,
        Health;

        @Override
        public String toString() {
            return this == EntityType ? "Entity Type" : super.toString();
        }
    }

    public enum OutlineStyle { Full, Corners }

    public enum Mode {
        Box,
        Wireframe,
        _2D,
        Shader,
        Glow;

        @Override
        public String toString() {
            return this == _2D ? "2D" : super.toString();
        }
    }
}
