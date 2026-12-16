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
import meteordevelopment.meteorclient.events.world.TickEvent;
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
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import org.joml.Vector2d;
import org.joml.Vector3d;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;

import java.util.Set;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ESP extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgColors = settings.createGroup("Colors");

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

    private final Setting<Boolean> avoidHudLabels = sgGeneral.add(new BoolSetting.Builder()
        .name("2d-labels-avoid-hud")
        .description("Keeps entity labels out of visible chat and game notifications.")
        .defaultValue(true).visible(() -> mode.get() == Mode._2D && entityLabels.get()).build());

    private final Setting<Boolean> relationshipLines = sgGeneral.add(new BoolSetting.Builder()
        .name("relationship-lines")
        .description("Connects tracked riders to their vehicles and leashed entities to their holders when either endpoint matches ESP.")
        .defaultValue(false)
        .build()
    );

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

    public final Setting<Boolean> distanceFieldOutline = sgGeneral.add(new BoolSetting.Builder()
        .name("distance-field-outline")
        .description("Use a smooth distance field around entity silhouettes in Shader mode.")
        .defaultValue(false).visible(() -> mode.get() == Mode.Shader).build());

    public final Setting<Boolean> cacheWideOutlines = sgGeneral.add(new BoolSetting.Builder()
        .name("cache-wide-outlines")
        .description("Share a row cache across nearby pixels for distance field outlines five pixels or wider.")
        .defaultValue(true).visible(() -> mode.get() == Mode.Shader && distanceFieldOutline.get()).build());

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
        .description("Multiplier for glow effect")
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
    private final Map<UUID, LastSeen> lastSeenEntities = new HashMap<>();
    private final Vector3d lastSeenLabelPos = new Vector3d();
    private final WorldMarkerLabelLayout lastSeenLabelLayout = new WorldMarkerLabelLayout();
    private final WorldMarkerLabelLayout lastSeenEdgeLabelLayout = new WorldMarkerLabelLayout();
    private final List<LastSeenEdge> lastSeenEdgeHints = new ArrayList<>();
    private ClientLevel lastSeenLevel;

    private record EntityLabel(Entity entity, double distanceSquared, double x, double y, double z, Color color, boolean screenSpace) {}
    private record LastSeen(EntityType<?> type, String name, AABB box, long seenAt) {}
    private record LastSeenEdge(LastSeen entry, double x, double y, double dx, double dy) {}

    public ESP() {
        super(Categories.Render, "esp", "Renders entities through walls.");
    }

    @Override
    public void onActivate() {
        lastSeenEntities.clear();
        lastSeenEdgeHints.clear();
        lastSeenLevel = mc.level;
    }

    @Override
    public void onDeactivate() {
        lastSeenEntities.clear();
        lastSeenEdgeHints.clear();
        overlay.clear();
        entityLabelCandidates.clear();
        lastSeenLevel = null;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        lastSeenEntities.clear();
        lastSeenEdgeHints.clear();
        overlay.clear();
        entityLabelCandidates.clear();
        lastSeenLevel = null;
    }

    @EventHandler
    private void onEntityAdded(EntityAddedEvent event) {
        if (event.entity != null && event.entity.level() == mc.level) lastSeenEntities.remove(event.entity.getUUID());
    }

    @EventHandler
    private void onEntityDestroyed(EntityDestroyEvent event) {
        Entity entity = event.entity;
        if (!lastSeen.get() || entity == null || entity == mc.player || entity.level() != mc.level || !entities.get().contains(entity.getType())) return;
        if (lastSeenLevel != mc.level) {
            lastSeenEntities.clear();
            lastSeenLevel = mc.level;
        }
        lastSeenEntities.put(entity.getUUID(), new LastSeen(entity.getType(), entity.getName().getString(), entity.getBoundingBox(), System.nanoTime()));
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (lastSeenLevel != mc.level) {
            lastSeenEntities.clear();
            lastSeenLevel = mc.level;
        }
        if (!lastSeen.get()) lastSeenEntities.clear();
        else if (lastSeenSeconds.get() > 0) {
            long cutoff = System.nanoTime() - lastSeenSeconds.get() * 1_000_000_000L;
            lastSeenEntities.values().removeIf(entry -> entry.seenAt() < cutoff);
        }
    }

    // Box

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        Mode currentMode = mode.get();
        boolean drawLinks = relationshipLines.get();
        if (lastSeen.get() && lastSeenLevel == mc.level) for (LastSeen entry : lastSeenEntities.values()) {
            if (entities.get().contains(entry.type())) drawLastSeenBox(event.renderer, entry.box(), lastSeenColor.get());
        }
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

    @EventHandler
    private void onLastSeenLabels(Render2DEvent event) {
        if (!lastSeen.get() || lastSeenLevel != mc.level) return;
        lastSeenLabelLayout.clear();
        long now = System.nanoTime();
        for (LastSeen entry : lastSeenEntities.values()) {
            if (!entities.get().contains(entry.type())) continue;
            AABB box = entry.box();
            lastSeenLabelPos.set((box.minX + box.maxX) / 2, box.maxY + 0.25, (box.minZ + box.maxZ) / 2);
            WorldMarkerLabel.draw(event.graphics, lastSeenLabelPos, lastSeenLabel(entry, now), lastSeenColor.get(), lastSeenLabelLayout);
        }
    }

    private static String lastSeenLabel(LastSeen entry, long now) {
        long seconds = Math.max(0, (now - entry.seenAt()) / 1_000_000_000L);
        String age = seconds < 60 ? seconds + "s" : (seconds / 60) + "m " + (seconds % 60) + "s";
        return "Last seen: " + entry.name() + " (" + age + ")";
    }

    @EventHandler
    private void onLastSeenEdges(Render2DEvent event) {
        lastSeenEdgeHints.clear();
        if (!lastSeen.get() || !lastSeenEdges.get() || lastSeenLevel != mc.level || lastSeenColor.get().a == 0 || lastSeenEntities.isEmpty()) return;

        HotbarBounds hotbar = hotbarBounds();
        for (LastSeen entry : lastSeenEntities.values()) {
            if (!entities.get().contains(entry.type())) continue;
            AABB box = entry.box();
            boolean projected = NametagUtils.to2DBox(box, 0, 0, 0, pos1, pos2);
            if (NametagUtils.to2DEdge(projected, pos1, pos2, box, 0, 0, 0, 12, edgeAnchor, edgeDirection)) {
                if (hotbar != null) hotbar.move(edgeAnchor, edgeDirection);
                lastSeenEdgeHints.add(new LastSeenEdge(entry, edgeAnchor.x, edgeAnchor.y, edgeDirection.x, edgeDirection.y));
            }
        }
        if (lastSeenEdgeHints.isEmpty()) return;

        Color color = lastSeenColor.get();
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

        long now = System.nanoTime();
        lastSeenEdgeLabelLayout.clear();
        for (LastSeenEdge edge : lastSeenEdgeHints) {
            lastSeenLabelPos.set(edge.x() - edge.dx() * 16, edge.y() - edge.dy() * 16, 0);
            WorldMarkerLabel.drawScreen(event.graphics, lastSeenLabelPos, lastSeenLabel(edge.entry(), now), color, lastSeenEdgeLabelLayout);
        }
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
        if (mode.get() != Mode._2D) return;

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

        if (drawLabels && !entityLabelCandidates.isEmpty()) {
            // Reserve label space for the closest entities first; every box and arrow remains visible.
            entityLabelCandidates.sort(Comparator.comparingDouble(EntityLabel::distanceSquared).thenComparingInt(label -> label.entity().getId()));
            entityLabelLayout.clear();
            if (avoidHudLabels.get()) WorldMarkerHudSpace.reserve(entityLabelLayout, event.graphics);
            entityLabelBatch.begin(event.graphics);
            for (EntityLabel label : entityLabelCandidates) {
                Entity entity = label.entity();
                Float health = entity instanceof LivingEntity living ? living.getHealth() : null;
                String text = ESPLabelText.format(entity.getName().getString(), label.distanceSquared(), health);
                entityLabelPos.set(label.x(), label.y(), label.z());
                entityLabelBatch.add(entityLabelPos, text, label.color(), entityLabelLayout, label.screenSpace());
            }
            entityLabelBatch.end(event.graphics);
        }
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
        if (drawAsTarget(entity)) return false;
        if (entity == mc.player && ignoreSelf.get()) return true;
        if (entity == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) return true;
        return !entities.get().contains(entity.getType()) && getAuraTargetRank(entity) == 0;
    }

    public boolean shouldSkip(EntityType<?> entityType) {
        return !entities.get().contains(entityType);
    }

    public Color getColor(Entity entity) {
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
