/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.misc;

import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.entity.EntityRemovedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.ServerEntityStateEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerEntity;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.GameType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PlayerWatch extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> players = sgGeneral.add(new BoolSetting.Builder()
        .name("player-alerts")
        .description("Alerts when a player enters client tracking range, including invisible players.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> spectators = sgGeneral.add(new BoolSetting.Builder()
        .name("spectator-alerts")
        .description("Alerts when the server's player list reports a new spectator. Their location may be unknown.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> invisibilityAlerts = sgGeneral.add(new BoolSetting.Builder()
        .name("invisibility-alerts")
        .description("Alerts when a tracked player becomes invisible.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<String>> staffNames = sgGeneral.add(new StringListSetting.Builder()
        .name("staff-names")
        .description("Player account names to label as staff; the server does not reliably identify staff roles.")
        .build()
    );

    private final Setting<Boolean> sound = sgGeneral.add(new BoolSetting.Builder()
        .name("sound")
        .description("Play a sound when an alert is shown.")
        .defaultValue(true)
        .build()
    );

    private final PlayerWatchTracker trackedPlayers = new PlayerWatchTracker();
    private final PlayerWatchTracker listedSpectators = new PlayerWatchTracker();
    private final Map<UUID, Boolean> reportedInvisible = new HashMap<>();
    private ClientLevel lastWorld;
    private ClientPacketListener lastConnection;

    public PlayerWatch() {
        super(Categories.Misc, "player-watch", "Alerts for tracked players and server-listed spectators.");
    }

    @Override
    public void onActivate() {
        reset();
    }

    @Override
    public void onDeactivate() {
        reset();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        reset();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!syncWorld()) return;

        for (Player player : mc.level.players()) {
            if (!isWatchedPlayer(player)) continue;
            UUID id = player.getUUID();
            boolean entered = trackedPlayers.observe(id);
            reportedInvisible.putIfAbsent(id, player.isInvisible());
            if (entered) alertPlayer(player);
        }

        reportedInvisible.keySet().removeIf(id -> !trackedPlayers.contains(id));
        for (PlayerInfo entry : mc.getConnection().getOnlinePlayers()) {
            UUID id = entry.getProfile().id();
            if (id.equals(mc.player.getUUID()) || entry.getGameMode() != GameType.SPECTATOR) continue;
            boolean entered = listedSpectators.observe(id);
            if (spectators.get() && entered) {
                String name = entry.getProfile().name();
                String location = trackedPlayers.contains(id) ? "tracked" : "location unknown";
                if (isStaff(name)) warning("Staff %s is listed as a spectator (%s).", name, location);
                else warning("%s is listed as a spectator (%s).", name, location);
                alertSound();
            }
        }
        trackedPlayers.finish();
        listedSpectators.finish();
    }

    @EventHandler
    private void onEntityAdded(EntityAddedEvent event) {
        if (!syncWorld() || !isWatchedPlayer(event.entity)) return;
        Player player = (Player) event.entity;
        boolean entered = trackedPlayers.enter(player.getUUID());
        reportedInvisible.putIfAbsent(player.getUUID(), player.isInvisible());
        if (entered) alertPlayer(player);
    }

    @EventHandler
    private void onEntityRemoved(EntityRemovedEvent event) {
        if (!syncWorld() || !isWatchedPlayer(event.entity)) return;
        trackedPlayers.remove(event.entity.getUUID());
        reportedInvisible.remove(event.entity.getUUID());
    }

    @EventHandler
    private void onTrackedState(ServerEntityStateEvent event) {
        if (!syncWorld() || !isWatchedPlayer(event.entity()) || (event.received() & ServerEntityStateEvent.INVISIBLE) == 0) return;
        Player player = (Player) event.entity();
        boolean invisible = (event.current() & ServerEntityStateEvent.INVISIBLE) != 0;
        Boolean previous = reportedInvisible.put(player.getUUID(), invisible);
        boolean wasInvisible = previous != null ? previous : (event.previous() & ServerEntityStateEvent.INVISIBLE) != 0;
        if (invisibilityAlerts.get() && invisible && !wasInvisible) {
            String name = player.getGameProfile().name();
            if (isStaff(name)) warning("Staff %s became invisible (%.0fm).", name, player.distanceTo(mc.player));
            else warning("Player %s became invisible (%.0fm).", name, player.distanceTo(mc.player));
            alertSound();
        }
    }

    public boolean tracksPlayerVisibility() {
        return isActive();
    }

    private boolean syncWorld() {
        if (mc.level == null || mc.player == null || mc.getConnection() == null) {
            reset();
            return false;
        }

        if (mc.level != lastWorld || mc.getConnection() != lastConnection) {
            reset();
            lastWorld = mc.level;
            lastConnection = mc.getConnection();
        }

        return true;
    }

    private boolean isWatchedPlayer(Entity entity) {
        return entity instanceof Player && entity != mc.player && !(entity instanceof FakePlayerEntity) && entity.level() == mc.level;
    }

    private void alertPlayer(Player player) {
        if (!players.get()) return;
        String name = player.getGameProfile().name();
        String invisible = player.isInvisible() ? ", invisible" : "";
        String distance = String.format("%.0f", player.distanceTo(mc.player));
        if (isStaff(name)) warning("Staff %s entered tracking range (%sm%s).", name, distance, invisible);
        else warning("Player %s entered tracking range (%sm%s).", name, distance, invisible);
        alertSound();
    }

    private boolean isStaff(String name) {
        return PlayerWatchTracker.isStaff(name, staffNames.get());
    }

    private void alertSound() {
        if (sound.get()) mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 3.0F, 1.0F);
    }

    private void reset() {
        trackedPlayers.reset();
        listedSpectators.reset();
        reportedInvisible.clear();
        lastWorld = null;
        lastConnection = null;
    }
}
