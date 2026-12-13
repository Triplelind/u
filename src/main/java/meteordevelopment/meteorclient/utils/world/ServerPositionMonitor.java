/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.world;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.ServerPositionChangeEvent;
import meteordevelopment.meteorclient.utils.PostInit;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.ClientLevel;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public final class ServerPositionMonitor {
    private static final PositionChangeHistory history = new PositionChangeHistory();
    private static ClientLevel world;

    private ServerPositionMonitor() {}

    @PostInit
    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(ServerPositionMonitor.class);
    }

    @EventHandler
    private static void onPositionChange(ServerPositionChangeEvent event) {
        if (mc.level != world) {
            history.clear();
            world = mc.level;
        }
        if (world != null) history.record(event.dx(), event.dy(), event.dz(), System.nanoTime());
    }

    @EventHandler
    private static void onJoin(GameJoinedEvent event) {
        reset();
    }

    @EventHandler
    private static void onLeave(GameLeftEvent event) {
        reset();
    }

    private static void reset() {
        history.clear();
        world = null;
    }

    public static Snapshot snapshot() {
        if (world == null || mc.level != world) return null;
        PositionChangeHistory.Snapshot value = history.snapshot(System.nanoTime());
        return value == null ? null : new Snapshot(value.dx(), value.dy(), value.dz(), value.distance(), value.ageSeconds(), value.recentCount());
    }

    public record Snapshot(double dx, double dy, double dz, double distance, double ageSeconds, int recentCount) {}
}
