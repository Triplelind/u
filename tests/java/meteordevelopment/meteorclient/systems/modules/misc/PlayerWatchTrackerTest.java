/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.misc;

import java.util.List;
import java.util.UUID;

public final class PlayerWatchTrackerTest {
    public static void main(String[] args) {
        PlayerWatchTracker players = new PlayerWatchTracker();
        PlayerWatchTracker spectators = new PlayerWatchTracker();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        check(players.observe(alice), "First tracked player alerts");
        check(!players.observe(alice), "Duplicate entries do not alert twice in the same tick");
        check(players.contains(alice), "A spectator can be identified as tracked in the same tick");
        check(spectators.observe(bob), "A spectator can be reported without a tracked location");
        check(!players.contains(bob), "A listed spectator is not automatically considered tracked");
        players.finish();
        spectators.finish();
        check(!players.observe(alice), "A player present on consecutive ticks does not alert again");
        check(!spectators.observe(bob), "An unchanged spectator does not alert again");
        players.finish();
        spectators.finish();
        players.finish();
        spectators.finish();
        check(players.observe(alice), "A player who leaves and returns alerts again");
        check(spectators.observe(bob), "A spectator who leaves and returns alerts again");
        players.finish();
        players.reset();
        check(players.observe(alice), "Reset allows alerts after changing world or reconnecting");
        players.reset();
        check(players.enter(alice), "An entity arriving between ticks alerts immediately");
        check(!players.enter(alice), "A duplicate entity arrival does not alert twice");
        check(!players.observe(alice), "The next snapshot does not repeat an event alert");
        players.finish();
        players.remove(alice);
        check(players.enter(alice), "An entity can leave and return between snapshots");
        players.remove(alice);
        check(players.enter(alice), "A short-lived entity can return within the same tick");
        players.remove(alice);
        players.finish();
        check(players.enter(alice), "A transient entity remains detectable after the next snapshot");
        check(PlayerWatchTracker.isStaff("AdminName", List.of(" adminname ")), "Staff names match without case or surrounding spaces");
        check(!PlayerWatchTracker.isStaff("AdminName", List.of("admin")), "Staff matching does not guess from partial names");
        check(!PlayerWatchTracker.isStaff("AdminName", List.of()), "No staff roles are guessed from an empty list");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
