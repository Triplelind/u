/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrialSpawnerBlock;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Describes only the block state received by the client, not player-specific vault eligibility. */
final class TrialChamberInfo {
    private TrialChamberInfo() {}

    static boolean isTrialSpawner(BlockState state) { return state.is(Blocks.TRIAL_SPAWNER); }
    static boolean isVault(BlockState state) { return state.is(Blocks.VAULT); }

    static String label(BlockState state, boolean expert) {
        if (isTrialSpawner(state)) {
            String name = state.getValue(TrialSpawnerBlock.OMINOUS) ? "Ominous trial spawner" : "Trial spawner";
            return expert ? name + ": " + state.getValue(TrialSpawnerBlock.STATE).getSerializedName().replace('_', ' ') : name;
        }
        if (isVault(state)) {
            String name = state.getValue(VaultBlock.OMINOUS) ? "Ominous vault" : "Vault";
            return expert ? name + ": " + state.getValue(VaultBlock.STATE).getSerializedName().replace('_', ' ') : name;
        }
        return null;
    }

    static String withPreview(String label, String name, int count) {
        if (name == null || name.isBlank() || count <= 0) return label;
        String safe = name.replaceAll("\\p{Cntrl}", " ").strip();
        if (safe.isEmpty()) return label;
        if (safe.codePointCount(0, safe.length()) > 40) safe = safe.substring(0, safe.offsetByCodePoints(0, 40)) + "…";
        return label + " | Preview: " + safe + (count > 1 ? " x" + count : "");
    }
}
