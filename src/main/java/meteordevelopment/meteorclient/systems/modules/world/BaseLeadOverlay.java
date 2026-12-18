/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.StringJoiner;
import java.util.function.Supplier;

/** A bounded, periodically refreshed view of current base leads. */
final class BaseLeadOverlay {
    private static final int REFRESH_TICKS = 20;
    private List<BaseLeadClusters.Lead> leads = List.of();
    private int ticks = REFRESH_TICKS;
    private boolean previousFloorSource;
    private boolean enabled;
    private boolean dirty = true;

    void tick(boolean active, boolean floorSource, Supplier<List<BaseLeadClusters.Lead>> compute) {
        if (!active) { reset(); return; }
        if (!enabled || floorSource != previousFloorSource) {
            invalidate();
            ticks = REFRESH_TICKS;
        }
        enabled = true;
        previousFloorSource = floorSource;
        if (++ticks >= REFRESH_TICKS) {
            if (dirty || floorSource) leads = List.copyOf(compute.get());
            dirty = false;
            ticks = 0;
        }
    }

    // Keep the existing refresh deadline: repeated updates cannot postpone it forever.
    void invalidate() { leads = List.of(); dirty = true; }

    void chunkChanged(ChunkPos changed) {
        dirty = true;
        // The 5x3x5 cell neighborhood and adjacent cleared-floor probes cannot
        // affect a lead more than three chunks away in either horizontal axis.
        for (var lead : leads) {
            long dx = (long) (lead.anchor().getX() >> 4) - changed.x();
            long dz = (long) (lead.anchor().getZ() >> 4) - changed.z();
            if (Math.abs(dx) <= 3 && Math.abs(dz) <= 3) { leads = List.of(); return; }
        }
    }
    void reset() { leads = List.of(); dirty = true; ticks = REFRESH_TICKS; enabled = false; previousFloorSource = false; }
    List<BaseLeadClusters.Lead> leads() { return leads; }

    static String label(BaseLeadClusters.Lead lead, int distance) {
        StringJoiner details = new StringJoiner(" + ");
        int shown = 0;
        for (var kind : BaseLeadClusters.Kind.values()) {
            if (!lead.evidence().contains(kind)) continue;
            if (shown++ < 2) details.add(switch (kind) {
                case STORAGE -> "storage";
                case STATION -> "workstation";
                case LIGHT -> "torches";
                case BUILDING -> "building blocks";
                case REDSTONE -> "redstone";
                case FARM -> "crops";
                case CLEARING -> "cleared floor";
                case GENERATED -> "generated clue";
            });
        }
        return "Possible base | " + details + (shown > 2 ? " +" + (shown - 2) + " more" : "") + " | " + Math.max(0, distance) + "m"
            + (lead.generatedNearby() ? " | generated clue nearby" : "");
    }
}
