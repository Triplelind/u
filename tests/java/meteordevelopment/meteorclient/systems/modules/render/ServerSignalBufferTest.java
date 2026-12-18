/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import java.util.List;

public final class ServerSignalBufferTest {
    public static void main(String[] args) {
        ServerSignalBuffer buffer = new ServerSignalBuffer();
        buffer.add("Sound: bell", 1, 2, 3, 100);
        buffer.add("Sound: bell", 1, 2, 3, 150);
        check(buffer.signals().size() == 1, "A repeated event refreshes its marker");
        buffer.expire(199, 50);
        check(buffer.signals().size() == 1, "A refreshed marker remains until its new expiration");
        buffer.expire(200, 50);
        check(buffer.signals().isEmpty(), "A marker expires at its lifetime");

        buffer.add("First", 1, 0, 0, 200);
        buffer.add("Second", 2, 0, 0, 210);
        buffer.add("First", 1, 0, 0, 220);
        buffer.expire(260, 50);
        check(buffer.signals().stream().map(ServerSignalBuffer.Signal::label).toList().equals(List.of("First")),
            "Expiration removes older events while retaining a refreshed event");
        buffer.clear();

        buffer.add("Explosion", Double.NaN, 0, 0, 0);
        buffer.add("Explosion", 0, Double.POSITIVE_INFINITY, 0, 0);
        check(buffer.signals().isEmpty(), "Invalid coordinates are ignored");

        for (int i = 0; i < 130; i++) buffer.add("Sound", i, 0, 0, i);
        check(buffer.signals().size() == 128, "Markers are bounded");
        check(buffer.signals().iterator().next().x() == 2, "The oldest markers are removed first");
        buffer.clear();
        check(buffer.signals().isEmpty(), "Clearing removes every marker");

        ServerSignalBuffer sounds = new ServerSignalBuffer();
        ServerSignalBuffer particles = new ServerSignalBuffer(2);
        sounds.add("Sound", 1, 0, 0, 0);
        for (int i = 0; i < 3; i++) particles.add("Particle", i, 0, 0, i);
        check(particles.signals().size() == 2 && particles.signals().iterator().next().x() == 1, "The configured buffer limit removes the oldest particle");
        check(sounds.signals().size() == 1, "Particle bursts do not evict sound markers");

        ServerSignalBuffer blockActions = ServerSignalBuffer.latestPerPosition(2);
        blockActions.add("Lid open", 1.5, 2.5, 3.5, 10);
        blockActions.add("Piston extended", 2.5, 2.5, 3.5, 20);
        blockActions.add("Lid closed", 1.5, 2.5, 3.5, 30);
        check(blockActions.signals().stream().map(ServerSignalBuffer.Signal::label).toList().equals(List.of("Piston extended", "Lid closed")),
            "Closing a lid replaces its earlier marker without evicting a different block");
        blockActions.expire(40, 20);
        check(blockActions.signals().size() == 1 && blockActions.signals().iterator().next().label().equals("Lid closed"),
            "Replacement receives a fresh lifetime");

        ServerSignalBuffer loaded = ServerSignalBuffer.latestPerPosition(2);
        ServerSignalBuffer unloaded = ServerSignalBuffer.latestPerPosition(2);
        loaded.add("Loaded update", 1.5, 2.5, 3.5, 10);
        loaded.add("Other loaded update", 2.5, 2.5, 3.5, 11);
        unloaded.add("Reported while unloaded", 1.5, 2.5, 3.5, 12);
        loaded.removeAt(1.5, 2.5, 3.5);
        check(loaded.signals().size() == 1 && unloaded.signals().size() == 1,
            "transition removes only the prior marker at that position");
        unloaded.add("New report", 1.5, 2.5, 3.5, 20);
        check(unloaded.signals().size() == 1 && unloaded.signals().iterator().next().label().equals("New report"),
            "repeated unloaded reports update the same position");
        unloaded.expire(30, 10);
        check(unloaded.signals().isEmpty() && loaded.signals().size() == 1,
            "unloaded report lifetime is independent from loaded updates");

        sounds.add("Different sound", 1, 0, 0, 1);
        check(sounds.signals().size() == 2, "Different sounds at the same position stay distinct");

        try {
            new ServerSignalBuffer(0);
            throw new AssertionError("Zero capacity accepted");
        } catch (IllegalArgumentException expected) {
            // A buffer must always have room for a marker.
        }

        check(ServerSignalFilter.matches(List.of(), "minecraft:flame", true), "An empty filter accepts every particle");
        check(ServerSignalFilter.matches(List.of(" "), "minecraft:flame", true), "Blank entries do not exclude events");
        check(ServerSignalFilter.matches(List.of(" flame "), "minecraft:flame", true), "Vanilla IDs may omit the namespace");
        check(ServerSignalFilter.matches(List.of("example:smoke"), "example:smoke", true), "Namespaced particle IDs are supported");
        check(!ServerSignalFilter.matches(List.of("flame"), "example:flame", true), "A vanilla shorthand does not match a different namespace");
        check(ServerSignalFilter.matches(List.of("2001"), "2001", false), "World event IDs match exactly");
        check(!ServerSignalFilter.matches(List.of("2001"), "1001", false), "Different world event IDs are excluded");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
