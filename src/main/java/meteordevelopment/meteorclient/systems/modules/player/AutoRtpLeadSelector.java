/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import net.minecraft.core.BlockPos;

import java.util.List;

/** Selects an observation, never a verified base. Horizontal distance includes underground clues. */
final class AutoRtpLeadSelector {
    record Lead(BlockPos position, int score, int categories, boolean generatedNearby) {
        Lead {
            if (position == null || score < 0 || categories < 0) throw new IllegalArgumentException("Invalid lead");
            position = position.immutable();
        }
    }

    static Lead select(List<Lead> leads, BlockPos player, int radius, int minimumScore,
                       int minimumCategories, boolean allowGenerated) {
        if (leads == null || player == null || radius < 0 || minimumScore < 0 || minimumCategories < 0) {
            throw new IllegalArgumentException("Invalid selection parameters");
        }
        Lead best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        double maxDistance = (double) radius * radius;
        for (Lead lead : leads) {
            if (lead == null || lead.score() < minimumScore || lead.categories() < minimumCategories
                || lead.generatedNearby() && !allowGenerated) continue;
            double distance = horizontalSquared(player, lead.position());
            if (distance > maxDistance) continue;
            if (best == null || lead.score() > best.score()
                || lead.score() == best.score() && lead.categories() > best.categories()
                || lead.score() == best.score() && lead.categories() == best.categories() && distance < bestDistance
                || lead.score() == best.score() && lead.categories() == best.categories() && distance == bestDistance
                    && before(lead.position(), best.position())) {
                best = lead;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static double horizontalSquared(BlockPos first, BlockPos second) {
        double dx = (double) first.getX() - second.getX();
        double dz = (double) first.getZ() - second.getZ();
        return dx * dx + dz * dz;
    }

    private static boolean before(BlockPos first, BlockPos second) {
        if (first.getX() != second.getX()) return first.getX() < second.getX();
        if (first.getY() != second.getY()) return first.getY() < second.getY();
        return first.getZ() < second.getZ();
    }

    private AutoRtpLeadSelector() {}
}
