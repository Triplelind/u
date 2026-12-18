/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.movement;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.pathing.PathManagers;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.AutoRtp;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.lang.ref.WeakReference;
import java.util.List;

public final class WaypointWalker extends Module {
    private static final Input FORWARD = new Input(true, false, false, false, false, false, false);
    private static final Input JUMP_FORWARD = new Input(true, false, false, false, true, false, false);
    private static final Input CAREFUL_FORWARD = new Input(true, false, false, false, false, true, false);
    private static final Color ROUTE_COLOR = new Color(115, 229, 210, 230);
    private final Setting<Boolean> autoFollow = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("auto-follow").description("Start walking as soon as a route from the waypoint menu is ready.")
        .defaultValue(false).build());
    private final Setting<Integer> range = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("leg-range").description("Maximum search radius for each leg, in blocks.")
        .defaultValue(40).range(8, 96).sliderRange(8, 96).build());
    private final Setting<Integer> budget = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("search-budget").description("Maximum priority queue entries examined per leg.")
        .defaultValue(4096).range(256, 8192).sliderRange(256, 8192).build());
    private final Setting<Boolean> stopOnDamage = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("stop-on-damage").description("Give back control if your health plus absorption decreases while following a route.")
        .defaultValue(true).build());
    private final Setting<Boolean> showRoute = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("show-route").description("Draw the remaining route on the terrain.")
        .defaultValue(true).build());

    private final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
    private final WalkingWatchdog watchdog = new WalkingWatchdog();
    // A finished walk deactivates the module. Keep the point, but never retain its world.
    private WeakReference<ClientLevel> returnLevel = new WeakReference<>(null);
    private BlockPos returnPoint;
    private Object respawnRequest;
    private ClientLevel level;
    private LocalPlayer routePlayer;
    private WalkingRoute.Step goal, planningFrom;
    private WalkingRoute search;
    private WalkingRoute.Result route;
    private boolean following, jumpIssued, paused;
    private int next;
    private float lastHealth;
    private String status = "Choose a waypoint";

    public WaypointWalker() {
        super(Categories.Movement, "waypoint-walker", "Plans and walks a route to a saved waypoint in private single-player.");
    }

    public boolean available() {
        var server = mc.getSingleplayerServer();
        return server != null && !server.isPublished();
    }

    public void choose(BlockPos destination) {
        if (!available() || mc.level == null || mc.player == null) return;
        respawnRequest = null;
        reset();
        enable();
        level = mc.level;
        routePlayer = mc.player;
        goal = step(destination);
        status = "Planning";
        following = autoFollow.get();
        lastHealth = health();
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        var list = theme.verticalList();
        var button = list.add(theme.button("Follow Planned Route")).widget();
        button.action = () -> {
            if (!available() || !isActive() || level != mc.level || goal == null || mc.player != routePlayer || mc.player == null) {
                info("Use Plan in the Waypoints menu first.");
                return;
            }
            following = true;
            watchdog.progress();
            lastHealth = health();
            if (route == null && search == null) status = "Planning";
            mc.gui.setScreen(null);
        };
        var pointLabel = list.add(theme.label(returnPointText())).widget();
        var controls = list.add(theme.horizontalList()).widget();
        var mark = controls.add(theme.button("Mark Return Point")).widget();
        mark.action = () -> {
            ClientLevel current = mc.level;
            var player = mc.player;
            if (!available() || current == null || player == null || !player.isAlive()
                || !readyForMovement() || !player.onGround()
                || !WalkingRoute.standable(at -> cell(current, at), step(player.blockPosition()))) {
                info("Stand on walkable ground in a private world to mark a return point.");
                return;
            }
            returnLevel = new WeakReference<>(current);
            returnPoint = player.blockPosition();
            pointLabel.set(returnPointText());
        };
        var back = controls.add(theme.button("Plan Return")).widget();
        back.action = () -> {
            if (!available() || !hasReturnPoint() || mc.player == null || !mc.player.isAlive()) {
                info("Mark a return point in this world and dimension first.");
                return;
            }
            choose(returnPoint);
            mc.gui.setScreen(null);
        };
        var clear = controls.add(theme.button("Clear")).widget();
        clear.action = () -> {
            returnPoint = null;
            returnLevel.clear();
            pointLabel.set(returnPointText());
        };
        var recovery = list.add(theme.horizontalList()).widget();
        var save = recovery.add(theme.button("Save Return as Waypoint")).widget();
        save.action = this::saveReturnWaypoint;
        var respawn = recovery.add(theme.button("Plan to Respawn Marker")).widget();
        respawn.action = () -> planToSpawn(false);
        var spawn = list.add(theme.button("Plan to World Spawn")).widget();
        spawn.action = () -> planToSpawn(true);
        return list;
    }

    private void saveReturnWaypoint() {
        if (!available() || !hasReturnPoint() || mc.player == null) {
            info("Mark a return point in this world and dimension first.");
            return;
        }
        var key = mc.level.dimension();
        if (key != Level.OVERWORLD && key != Level.NETHER && key != Level.END) {
            info("Saved waypoints do not support this dimension.");
            return;
        }
        var dimension = PlayerUtils.getDimension();
        String name = "Walker Return";
        var waypoints = Waypoints.get();
        for (Waypoint waypoint : waypoints) {
            if (waypoint.dimension.get() == dimension && waypoint.pos.get().equals(returnPoint) && name.equals(waypoint.name.get())) {
                info("This return point is already saved.");
                return;
            }
        }
        var waypoint = new Waypoint.Builder().pos(returnPoint).name(name).icon("diamond").dimension(dimension).build();
        waypoint.opposite.set(false);
        waypoints.add(waypoint);
        info("Saved return point in Waypoints.");
    }

    private void planToSpawn(boolean worldSpawn) {
        var server = mc.getSingleplayerServer();
        ClientLevel world = mc.level;
        LocalPlayer player = mc.player;
        if (server == null || server.isPublished() || world == null || player == null || !player.isAlive()) {
            info("A spawn route requires a private single-player world.");
            return;
        }
        var screen = mc.gui.screen();
        var playerId = player.getUUID();
        Object request = new Object();
        respawnRequest = request;
        // Read the authoritative saved marker on the integrated server thread. The respawn
        // routine itself would have side effects, so only read the stored configuration.
        server.execute(() -> {
            var local = server.isPublished() ? null : server.getPlayerList().getPlayer(playerId);
            var config = local == null || worldSpawn ? null : local.getRespawnConfig();
            var marker = worldSpawn && local != null ? server.getRespawnData() : config == null ? null : config.respawnData();
            mc.execute(() -> {
                if (respawnRequest != request) return;
                respawnRequest = null;
                if (!available() || mc.getSingleplayerServer() != server || mc.level != world || mc.player != player
                    || !player.isAlive() || mc.gui.screen() != screen) return;
                if (marker == null) {
                    info(worldSpawn ? "The world spawn marker is unavailable." : "Minecraft has no personal respawn marker for this player.");
                    return;
                }
                if (!world.dimension().equals(marker.dimension())) {
                    info(worldSpawn ? "World spawn is in another dimension." : "Your respawn marker is in another dimension.");
                    return;
                }
                choose(marker.pos());
                mc.gui.setScreen(null);
            });
        });
    }

    private boolean hasReturnPoint() {
        return returnPoint != null && mc.level != null && returnLevel.get() == mc.level;
    }

    private String returnPointText() {
        return hasReturnPoint() ? "Return point: " + returnPoint.toShortString() : "No return point in this world and dimension.";
    }

    @Override
    public String getInfoString() { return status; }

    @Override
    public void onDeactivate() { reset(); }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onLeave(GameLeftEvent event) { disable(); }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = super.toTag();
        if (tag != null) tag.putBoolean("active", false);
        return tag;
    }

    private void reset() {
        respawnRequest = null;
        level = null;
        routePlayer = null;
        goal = null;
        search = null;
        route = null;
        following = false;
        paused = false;
        watchdog.progress();
        status = "Choose a waypoint";
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (goal == null) return;
        if (!available() || level != mc.level || routePlayer != mc.player || mc.player == null || !mc.player.isAlive()) {
            stop("Route ended because the world or player changed.");
            return;
        }
        float health = health();
        if (following && stopOnDamage.get() && health < lastHealth) {
            stop("Stopped because health or absorption decreased.");
            return;
        }
        lastHealth = health;
        if (mc.isPaused() || mc.gui.screen() != null) {
            paused = true;
            return;
        }
        if (paused) {
            paused = false;
            discardPlan();
        }
        if (following && competingMovement()) {
            stop("Stopped because another movement controller is active.");
            return;
        }
        WalkingRoute.Step here = step(mc.player.blockPosition());
        if (route != null && !following && !here.equals(route.steps().getFirst())) {
            // A preview is tied to its starting position; walking manually invalidates it.
            discardPlan();
        }
        if (route != null) return;
        if (!readyForMovement()) {
            if (following) stop("Stopped: walking conditions changed.");
            else status = "Waiting for walkable conditions";
            return;
        }
        if (!mc.player.onGround()) {
            if (watchdog.landingTimedOut()) stop("Stopped: could not start from solid ground.");
            else status = "Waiting to land";
            return;
        }
        watchdog.clearLanding();
        if (search == null || !here.equals(planningFrom)) {
            planningFrom = here;
            search = new WalkingRoute(here, goal, this::cell, range.get(), budget.get());
            status = "Planning";
        }
        var result = search.advance(96);
        if (result == null) return;
        search = null;
        if (result.steps().isEmpty()) {
            stop(result.budgetReached() ? "Search budget reached." : "No walkable route in loaded terrain.");
        } else if (result.steps().size() == 1) {
            stop("Already at the waypoint.");
        } else {
            route = result;
            next = 1;
            watchdog.resetStep();
            jumpIssued = false;
            status = following ? "Walking" : result.destination() ? "Preview ready" : "First leg ready";
        }
    }

    private WalkingRoute.Cell cell(WalkingRoute.Step at) {
        return cell(level, at);
    }

    private WalkingRoute.Cell cell(ClientLevel level, WalkingRoute.Step at) {
        sample.set(at.x(), at.y(), at.z());
        if (level.isOutsideBuildHeight(sample) || !level.getWorldBorder().isWithinBounds(sample)) return WalkingRoute.Cell.UNKNOWN;
        var chunk = level.getChunkSource().getChunk(at.x() >> 4, at.z() >> 4, ChunkStatus.FULL, false);
        if (chunk == null) return WalkingRoute.Cell.UNKNOWN;
        var state = chunk.getBlockState(sample);
        // Prefer a predictable full floor and empty clearance. Do not infer safety from
        // collision alone: liquids, fire, plants, and interactive blocks can be non-solid.
        if (state.isAir()) return WalkingRoute.Cell.OPEN;
        if (state.getFluidState().isEmpty() && !state.is(Blocks.MAGMA_BLOCK)
            && Block.isShapeFullBlock(state.getCollisionShape(level, sample))) return WalkingRoute.Cell.SUPPORT;
        return WalkingRoute.Cell.BLOCKED;
    }

    /** Supplies intent for this single input tick; never holds a key mapping. */
    public Input drive(Input manual) {
        if (!isActive() || !following || goal == null || level != mc.level || !available()
            || routePlayer != mc.player || mc.player == null || !mc.player.isAlive() || mc.isPaused() || mc.gui.screen() != null) return manual;
        if (manual.forward() || manual.backward() || manual.left() || manual.right() || manual.jump() || manual.shift() || manual.sprint()) {
            stop("Manual movement took over.");
            return manual;
        }
        if (route == null || competingMovement()) return manual;
        if (!readyForMovement()) {
            stop("Stopped: walking conditions changed.");
            return manual;
        }

        List<WalkingRoute.Step> steps = route.steps();
        var from = steps.get(next - 1);
        var to = steps.get(next);
        double dx = to.x() + 0.5 - mc.player.getX(), dz = to.z() + 0.5 - mc.player.getZ();
        double distance = Math.hypot(dx, dz);
        boolean grounded = mc.player.onGround();
        if (!grounded && mc.player.getY() < Math.min(from.y(), to.y()) - 0.25) {
            stop("Stopped: fell below the planned step.");
            return manual;
        }
        var here = step(mc.player.blockPosition());
        if (watchdog.stepTimedOut() || !WalkingRoute.canStep(this::cell, from, to)
            || (grounded && !here.equals(from) && !here.equals(to))) {
            replan(true);
            return manual;
        }
        if (grounded && distance < 0.22 && Math.abs(mc.player.getY() - to.y()) < 0.1) {
            next++;
            jumpIssued = false;
            watchdog.progress();
            if (next == steps.size()) {
                if (route.destination()) stop("Reached the waypoint area.");
                else replan(false);
                return manual;
            }
            // Continue into the next instruction without stopping at each block on a straight run.
            return drive(manual);
        }
        if (distance < 0.18) return manual; // Wait for the landing without pushing past the center.

        // Other living entities can move after a route is planned. Pause near them,
        // then relinquish control if the path stays occupied.
        double reach = Math.min(0.5, distance) / distance;
        var ahead = mc.player.getBoundingBox().expandTowards(dx * reach, 0, dz * reach).inflate(0.05, 0, 0.05);
        boolean occupied = !level.getEntities(mc.player, ahead,
            entity -> entity instanceof LivingEntity living && living.isAlive() && !living.isSpectator() && living.isPickable()).isEmpty();
        if (occupied) {
            if (watchdog.blocked()) stop("Stopped: another entity is blocking the route.");
            else status = "Waiting for entity";
            return manual;
        }
        watchdog.clearObstacle();
        status = "Walking";

        float desired = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float turn = Mth.wrapDegrees(desired - mc.player.getYRot());
        mc.player.setYRot(mc.player.getYRot() + Math.clamp(turn, -16f, 16f));
        if (Math.abs(turn) > 24) return manual;
        if (to.y() > from.y() && grounded && here.equals(from) && !jumpIssued) {
            jumpIssued = true;
            return JUMP_FORWARD;
        }
        // Slow down near the center on level ground to avoid overshooting turns.
        boolean straight = next + 1 < steps.size() && WalkingRoute.continuesStraight(from, to, steps.get(next + 1));
        return grounded && !straight && distance < 0.45 && from.y() == to.y() ? CAREFUL_FORWARD : FORWARD;
    }

    private void replan(boolean interrupted) {
        discardPlan();
        if (!interrupted) watchdog.progress();
        else if (!watchdog.retry()) {
            stop("Stopped after three route retries.");
            return;
        }
    }

    private void discardPlan() {
        route = null;
        search = null;
        status = "Replanning";
    }

    private float health() { return mc.player.getHealth() + mc.player.getAbsorptionAmount(); }

    private boolean readyForMovement() {
        return !mc.player.isSpectator() && !mc.player.getAbilities().flying && !mc.player.isFallFlying()
            && !mc.player.isPassenger() && !mc.player.isInWater() && !mc.player.isInLava();
    }

    private boolean competingMovement() {
        Modules modules = Modules.get();
        return modules.isActive(Freecam.class) || modules.isActive(AutoWalk.class) || modules.isActive(AutoRtp.class)
            || modules.isActive(Flight.class) || PathManagers.get().isPathing();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!showRoute.get() || route == null || level != mc.level || !available()) return;
        var steps = route.steps();
        for (int i = next; i < Math.min(steps.size(), next + 96); i++) {
            var start = steps.get(i - 1);
            var end = steps.get(i);
            event.depthRenderer.line(start.x() + 0.5, start.y() + 0.05, start.z() + 0.5,
                end.x() + 0.5, end.y() + 0.05, end.z() + 0.5, ROUTE_COLOR);
        }
    }

    private static WalkingRoute.Step step(BlockPos pos) { return new WalkingRoute.Step(pos.getX(), pos.getY(), pos.getZ()); }

    private void stop(String reason) {
        disable();
        info(reason);
    }
}
