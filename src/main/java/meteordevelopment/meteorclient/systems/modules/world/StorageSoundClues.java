/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

final class StorageSoundClues {
    static final int CAPACITY = 32;

    private static final Map<Identifier, String> LABELS = Map.ofEntries(
        Map.entry(SoundEvents.CHEST_OPEN.location(), "Chest sound"),
        Map.entry(SoundEvents.CHEST_CLOSE.location(), "Chest sound"),
        Map.entry(SoundEvents.COPPER_CHEST_OPEN.location(), "Copper chest sound"),
        Map.entry(SoundEvents.COPPER_CHEST_CLOSE.location(), "Copper chest sound"),
        Map.entry(SoundEvents.ENDER_CHEST_OPEN.location(), "Ender chest sound"),
        Map.entry(SoundEvents.ENDER_CHEST_CLOSE.location(), "Ender chest sound"),
        Map.entry(SoundEvents.BARREL_OPEN.location(), "Barrel sound"),
        Map.entry(SoundEvents.BARREL_CLOSE.location(), "Barrel sound"),
        Map.entry(SoundEvents.SHULKER_BOX_OPEN.location(), "Shulker box sound"),
        Map.entry(SoundEvents.SHULKER_BOX_CLOSE.location(), "Shulker box sound")
    );

    record Clue(double x, double y, double z, String label, long time) {}

    private final LinkedHashMap<BlockPos, Clue> clues = new LinkedHashMap<>();

    void observe(Identifier sound, double x, double y, double z, long now) {
        String label = LABELS.get(sound);
        if (label == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;

        // Open and close sounds at the same spot refresh a single marker.
        BlockPos key = BlockPos.containing(x, y, z);
        clues.remove(key);
        if (clues.size() == CAPACITY) clues.pollFirstEntry();
        clues.put(key, new Clue(x, y, z, label, now));
    }

    void expire(long now, long lifetime) {
        while (!clues.isEmpty() && now - clues.firstEntry().getValue().time() >= lifetime) clues.pollFirstEntry();
    }

    Collection<Clue> newestFirst() { return clues.sequencedValues().reversed(); }
    void clear() { clues.clear(); }
}
