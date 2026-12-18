/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

public final class UnloadedBlockReportTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var chest = Blocks.CHEST.defaultBlockState();
        String label = ServerSignals.unloadedBlockLabel(chest, List.of(), true);
        check(label.equals("Server reported " + Blocks.CHEST.getName().getString() + " (chunk not loaded at receipt)"),
            "unloaded evidence identifies the reported block and missing chunk context");
        check(!label.contains("added") && !label.contains("removed"), "unknown previous state cannot imply a transition");
        check(ServerSignals.unloadedBlockLabel(chest, List.of(Blocks.STONE), true) == null,
            "a nonmatching filter hides unloaded reports");
        check(ServerSignals.unloadedBlockLabel(chest, List.of(Blocks.STONE, Blocks.CHEST), true) != null,
            "a filter matches the reported block");
        check(ServerSignals.unloadedBlockLabel(chest, List.of(), false) == null, "setting can disable unloaded reports");
        String air = ServerSignals.unloadedBlockLabel(Blocks.AIR.defaultBlockState(), List.of(), true);
        check(air != null && !air.contains("removed"), "reported air does not claim a previous block existed");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
