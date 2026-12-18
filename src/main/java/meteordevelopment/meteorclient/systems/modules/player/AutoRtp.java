/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.meteorclient.systems.modules.world.ChunkInsights;
import meteordevelopment.meteorclient.systems.waypoints.Waypoint;
import meteordevelopment.meteorclient.systems.waypoints.Waypoints;
import meteordevelopment.meteorclient.utils.world.Dimension;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.Level;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.UUID;

public final class AutoRtp extends Module {
    private final Setting<Integer> interval = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("interval-seconds").description("Seconds of eligible gameplay between trips.")
        .defaultValue(60).range(15, 600).sliderRange(15, 180).build());
    private final Setting<Boolean> startImmediately = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("start-immediately").description("Begin the first trip as soon as it is safe to request.")
        .defaultValue(false).build());
    private final Setting<Integer> radius = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("radius").description("Maximum distance on each horizontal axis from your current position.")
        .defaultValue(512).range(16, 2048).sliderRange(16, 2048).build());
    private final Setting<Integer> tripLimit = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("trip-limit").description("Automatically stop after this many successful trips.")
        .defaultValue(10).range(1, 100).sliderRange(1, 30).build());
    private final Setting<Integer> minHealth = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("minimum-hearts").description("Pause below this many hearts. Zero allows any health while alive.")
        .defaultValue(6).range(0, 10).sliderRange(0, 10).build());

    private final Setting<Boolean> stopOnLead = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("stop-on-base-lead").description("Wait for nearby loaded chunks to scan and stop at a matching possible base.")
        .defaultValue(false).build());
    private final Setting<Integer> leadRadius = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("lead-radius").description("Maximum horizontal distance to a possible base lead.")
        .defaultValue(64).range(16, 128).sliderRange(16, 128).visible(stopOnLead::get).build());
    private final Setting<Integer> leadScore = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("lead-minimum-score").description("Minimum heuristic score; it is not a probability.")
        .defaultValue(11).range(9, 17).sliderRange(9, 17).visible(stopOnLead::get).build());
    private final Setting<Integer> leadCategories = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("lead-minimum-categories").description("Require this many different evidence categories.")
        .defaultValue(3).range(3, 7).sliderRange(3, 7).visible(stopOnLead::get).build());
    private final Setting<Boolean> allowGenerated = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("allow-generated-clues").description("Allow leads near recognized generated structure clues.")
        .defaultValue(false).visible(stopOnLead::get).build());

    // Replacing the token cancels work queued by a previous activation.
    private volatile Object session;
    private final AutoRtpTimer timer = new AutoRtpTimer();
    private final AutoRtpJournal journal = new AutoRtpJournal(100);
    private WeakReference<IntegratedServer> journalServer = new WeakReference<>(null);
    private BlockPos awaitingArrival;
    private boolean surveyReady;
    private int surveyTicks;
    private boolean pending;
    private int trips;
    private String status = "Waiting for world";

    public AutoRtp() {
        super(Categories.Player, "auto-rtp", "Periodically relocates you in a private single-player Overworld with commands enabled.");
    }

    @Override
    public void onActivate() {
        session = new Object();
        timer.reset(startImmediately.get());
        journal.clear();
        journalServer = new WeakReference<>(mc.getSingleplayerServer());
        awaitingArrival = null;
        surveyReady = false;
        surveyTicks = 0;
        trips = 0;
        status = "Waiting for world";
        pending = false;
    }

    @Override
    public void onDeactivate() {
        session = null;
        pending = false;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onLeave(GameLeftEvent event) {
        session = null;
        journal.clear();
        journalServer.clear();
        awaitingArrival = null;
        disable();
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = super.toTag();
        if (tag != null) tag.putBoolean("active", false);
        return tag;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || server.isPublished()) {
            stop("Auto RTP requires a private single-player world.");
            return;
        }
        if (mc.player == null || mc.level == null) {
            status = "Waiting for world";
            return;
        }
        if (!mc.player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            stop("Enable commands in this world to use Auto RTP.");
            return;
        }
        if (trips >= tripLimit.get()) {
            stop("Trip limit reached.");
            return;
        }
        if (pending) {
            status = progress() + " | relocating";
            return;
        }
        String pause = pauseReason();
        if (pause != null) {
            status = progress() + " | " + pause;
            return;
        }
        if (stopOnLead.get()) {
            if (--surveyTicks <= 0) {
                surveyTicks = 20;
                surveyReady = checkNearbyLeads();
                if (!isActive()) return;
            }
            if (!surveyReady) return;
        } else {
            surveyReady = false;
            surveyTicks = 0;
            awaitingArrival = null;
        }
        if (!timer.tick(true, interval.get() * 20)) {
            status = progress() + " | " + timer.remainingSeconds(interval.get() * 20) + "s";
            return;
        }
        // A block update or unload can invalidate a lead between periodic checks.
        if (stopOnLead.get() && !checkNearbyLeads()) {
            if (isActive()) timer.interrupted();
            surveyReady = false;
            return;
        }
        pending = true;
        status = progress() + " | relocating";
        Object token = session;
        UUID id = mc.player.getUUID();
        int range = radius.get();
        int health = minHealth.get() * 2;
        try {
            server.execute(() -> {
                try {
                    relocate(server, token, id, range, health);
                } catch (RuntimeException exception) {
                    MeteorClient.LOG.error("Auto RTP relocation failed", exception);
                    finish(token, "Relocation failed unexpectedly; Auto RTP stopped.", false);
                }
            });
        } catch (RuntimeException exception) {
            MeteorClient.LOG.error("Auto RTP could not schedule relocation", exception);
            stop("Could not schedule relocation; Auto RTP stopped.");
        }
    }

    private void relocate(IntegratedServer server, Object token, UUID id, int range, int health) {
        if (token == null || session != token) return;
        if (server.isPublished() || !server.isRunning()) {
            finish(token, "Auto RTP requires a private single-player world.", false);
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null || !server.isSingleplayerOwner(new NameAndId(player.getGameProfile()))
            || !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            finish(token, "Auto RTP requires the local world owner and command permission.", false);
            return;
        }
        if (player.level().dimension() != Level.OVERWORLD || !player.isAlive() || player.isSpectator()
            || !player.onGround() || player.isPassenger() || player.isInLava() || player.isOnFire() || player.getHealth() < health) {
            finish(token, null, false);
            return;
        }

        // Keep the entire spread square away from the world border, including the rounded landing block.
        int boundedRange = (int) Math.min(range, Math.floor(player.level().getWorldBorder().getDistanceToBorder(player)) - 2);
        if (boundedRange < 1) {
            finish(token, "Move away from the world border before using Auto RTP.", false);
            return;
        }
        if (session != token) return;
        // Execute directly on this integrated server, as its owner, with no permission elevation.
        // @s selects that one player. This is never sent to a multiplayer connection.
        BlockPos origin = player.blockPosition().immutable();
        boolean[] success = {false};
        var source = player.createCommandSourceStack().withCallback((ok, count) -> success[0] = ok && count == 1);
        server.getCommands().performPrefixedCommand(source, "spreadplayers ~ ~ 0 " + boundedRange + " false @s");
        BlockPos destination = success[0] ? player.blockPosition().immutable() : null;
        finish(token, success[0] ? null : "Minecraft could not complete the relocation.", success[0], origin, destination);
    }

    private void finish(Object token, String failure, boolean success) {
        finish(token, failure, success, null, null);
    }

    private void finish(Object token, String failure, boolean success, BlockPos origin, BlockPos destination) {
        mc.execute(() -> {
            if (session != token) return;
            pending = false;
            if (failure != null) stop(failure);
            else if (success) {
                trips++;
                if (origin != null && destination != null && journalServer.get() != null && journalServer.get() == mc.getSingleplayerServer()) {
                    journal.add(new AutoRtpJournal.Trip(trips, origin, destination));
                    awaitingArrival = destination;
                }
                surveyReady = false;
                surveyTicks = 0;
                if (trips >= tripLimit.get()) stop("Trip limit reached.");
            } else timer.interrupted();
        });
    }

    private boolean checkNearbyLeads() {
        if (awaitingArrival != null) {
            BlockPos current = mc.player.blockPosition();
            if ((current.getX() >> 4) != (awaitingArrival.getX() >> 4)
                || (current.getZ() >> 4) != (awaitingArrival.getZ() >> 4)) {
                status = progress() + " | waiting for arrival";
                return false;
            }
            awaitingArrival = null;
        }
        ChunkInsights insights = Modules.get().get(ChunkInsights.class);
        if (insights == null) {
            status = progress() + " | Chunk Insights unavailable";
            return false;
        }
        var survey = insights.surveyBaseLeads(mc.player.blockPosition(), leadRadius.get(), leadScore.get(),
            leadCategories.get(), allowGenerated.get());
        if (!survey.available()) {
            status = progress() + " | enable Chunk Insights and Base Leads";
            return false;
        }
        List<AutoRtpLeadSelector.Lead> leads = survey.leads().stream()
            .map(lead -> new AutoRtpLeadSelector.Lead(lead.position(), lead.score(), lead.categories(), lead.generatedNearby()))
            .toList();
        var best = AutoRtpLeadSelector.select(leads, mc.player.blockPosition(), leadRadius.get(), leadScore.get(),
            leadCategories.get(), allowGenerated.get());
        if (best != null) {
            String coverage = survey.truncated() ? " Some chunks were sampled."
                : !survey.ready() ? " Nearby chunks are still scanning." : "";
            stop("Possible base at %s (score %d, %d evidence categories).%s Inspect the lead in Chunk Insights."
                .formatted(best.position().toShortString(), best.score(), best.categories(), coverage));
            return false;
        }
        if (!survey.ready()) {
            status = progress() + (survey.truncated() ? " | dense chunk scan incomplete" : " | scanning loaded chunks");
            return false;
        }
        return true;
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        list.add(theme.label("Trip journal for this activation; positions are recorded by the local server."));
        list.add(theme.label("Base leads are clues, and loaded chunks may not reveal every location."));
        WTable table = list.add(theme.table()).widget();
        int[] page = {0};
        fillJournal(theme, table, page);
        var controls = list.add(theme.horizontalList()).widget();
        var previous = controls.add(theme.button("Previous")).widget();
        previous.action = () -> { page[0] = Math.max(0, page[0] - 1); fillJournal(theme, table, page); };
        var next = controls.add(theme.button("Next")).widget();
        next.action = () -> { page[0]++; fillJournal(theme, table, page); };
        var refresh = controls.add(theme.button("Refresh")).widget();
        refresh.action = () -> fillJournal(theme, table, page);
        return list;
    }

    private void fillJournal(GuiTheme theme, WTable table, int[] page) {
        table.clear();
        List<AutoRtpJournal.Trip> entries = journal.newestFirst();
        IntegratedServer menuServer = journalServer.get();
        if (menuServer == null || menuServer != mc.getSingleplayerServer() || mc.level == null || entries.isEmpty()) {
            page[0] = 0;
            table.add(theme.label("No recorded trips in this world."));
            return;
        }
        int pages = (entries.size() + 4) / 5;
        page[0] = Math.max(0, Math.min(page[0], pages - 1));
        table.add(theme.label("Page " + (page[0] + 1) + " of " + pages));
        table.row();
        int start = page[0] * 5;
        for (AutoRtpJournal.Trip trip : entries.subList(start, Math.min(start + 5, entries.size()))) {
            table.add(theme.label("Trip " + trip.number() + " | " + trip.destination().toShortString()
                + " | " + Math.round(trip.horizontalDistance()) + " blocks horizontal"));
            var save = table.add(theme.button("Save waypoint")).widget();
            save.action = () -> saveTrip(trip, menuServer);
            var copy = table.add(theme.button("Copy XYZ")).widget();
            copy.action = () -> copyTrip(trip, menuServer);
            table.row();
        }
    }

    private boolean tripStillAvailable(AutoRtpJournal.Trip trip, IntegratedServer menuServer) {
        return menuServer != null && menuServer == journalServer.get() && menuServer == mc.getSingleplayerServer()
            && mc.level != null && journal.contains(trip);
    }

    private void saveTrip(AutoRtpJournal.Trip trip, IntegratedServer menuServer) {
        if (!tripStillAvailable(trip, menuServer)) {
            warning("That trip is no longer available; refresh the journal.");
            return;
        }
        String name = "Auto RTP trip " + trip.number();
        for (Waypoint waypoint : Waypoints.get()) {
            if (waypoint.dimension.get() == Dimension.Overworld && waypoint.pos.get().equals(trip.destination())
                && waypoint.name.get().equals(name)) {
                info("This trip is already saved.");
                return;
            }
        }
        Waypoint waypoint = new Waypoint.Builder().name(name).pos(trip.destination()).dimension(Dimension.Overworld)
            .icon("diamond").build();
        waypoint.opposite.set(false);
        Waypoints.get().add(waypoint);
        info("Saved trip %d at %s.", trip.number(), trip.destination().toShortString());
    }

    private void copyTrip(AutoRtpJournal.Trip trip, IntegratedServer menuServer) {
        if (!tripStillAvailable(trip, menuServer)) {
            warning("That trip is no longer available; refresh the journal.");
            return;
        }
        BlockPos pos = trip.destination();
        mc.keyboardHandler.setClipboard("X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ() + " (Overworld)");
        info("Copied trip %d coordinates.", trip.number());
    }

    private String pauseReason() {
        if (mc.isPaused() || mc.gui.screen() != null) return "menu open";
        if (Modules.get().isActive(Freecam.class)) return "freecam";
        if (mc.level.dimension() != Level.OVERWORLD) return "not in Overworld";
        if (!mc.player.isAlive() || mc.player.isSpectator()) return "not alive or spectator";
        if (mc.player.isPassenger()) return "in vehicle";
        if (mc.player.isInLava() || mc.player.isOnFire()) return "lava or fire";
        if (mc.player.getHealth() < 2 * minHealth.get()) return "low health";
        if (!mc.player.onGround()) return "airborne";
        return null;
    }

    private String progress() {
        return trips + "/" + tripLimit.get();
    }

    @Override
    public String getInfoString() {
        return status;
    }

    private void stop(String reason) {
        info(reason);
        disable();
    }
}
