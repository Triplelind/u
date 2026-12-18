/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;

public final class AutoRtpLeadSelectorTest {
    public static void main(String[] args) {
        filtersWeakAndGeneratedEvidence();
        usesHorizontalDistanceAndInclusiveBoundary();
        ranksByStrengthThenDistanceAndPosition();
        copiesMutablePosition();
        handlesExtremeCoordinates();
        validatesInputs();
        randomizedReferenceComparison();
    }

    private static void filtersWeakAndGeneratedEvidence() {
        var weak = lead(0, 64, 0, 10, 4, false);
        var narrow = lead(1, 64, 0, 12, 2, false);
        var generated = lead(2, 64, 0, 15, 5, true);
        var qualified = lead(3, 64, 0, 11, 3, false);
        List<AutoRtpLeadSelector.Lead> inputs = List.of(weak, narrow, generated, qualified);
        check(qualified, select(inputs, BlockPos.ZERO, 16, 11, 3, false));
        check(generated, select(inputs, BlockPos.ZERO, 16, 11, 3, true));
        check(null, select(inputs, BlockPos.ZERO, 16, 16, 3, true));
    }

    private static void usesHorizontalDistanceAndInclusiveBoundary() {
        var edge = lead(3, -64, 4, 12, 3, false);
        var outside = lead(6, 64, 0, 16, 5, false);
        check(edge, select(List.of(edge, outside), BlockPos.ZERO, 5, 9, 3, false));
        check(null, select(List.of(edge), BlockPos.ZERO, 4, 9, 3, false));
        var sameColumn = lead(0, -500, 0, 12, 3, false);
        check(sameColumn, select(List.of(sameColumn), BlockPos.ZERO, 0, 9, 3, false));
    }

    private static void ranksByStrengthThenDistanceAndPosition() {
        var stronger = lead(9, 64, 0, 15, 3, false);
        var moreVaried = lead(5, 64, 0, 15, 4, false);
        var closer = lead(-3, 64, 0, 15, 4, false);
        var sameDistance = lead(3, 64, 0, 15, 4, false);
        check(closer, select(List.of(sameDistance, stronger, moreVaried, closer), BlockPos.ZERO, 20, 9, 3, false));
        var lowerY = lead(-3, 10, 0, 15, 4, false);
        check(lowerY, select(List.of(closer, lowerY), BlockPos.ZERO, 20, 9, 3, false));
    }

    private static void copiesMutablePosition() {
        var mutable = new BlockPos.MutableBlockPos(1, 2, 3);
        var lead = new AutoRtpLeadSelector.Lead(mutable, 10, 3, false);
        mutable.set(9, 9, 9);
        check(new BlockPos(1, 2, 3), lead.position());
    }

    private static void handlesExtremeCoordinates() {
        var far = lead(Integer.MAX_VALUE, 64, Integer.MAX_VALUE, 20, 6, false);
        var near = lead(Integer.MIN_VALUE + 1, 64, Integer.MIN_VALUE, 10, 3, false);
        var player = new BlockPos(Integer.MIN_VALUE, 0, Integer.MIN_VALUE);
        check(near, select(List.of(far, near), player, 128, 9, 3, false));
    }

    private static void validatesInputs() {
        expectIllegal(() -> select(null, BlockPos.ZERO, 1, 1, 1, false));
        expectIllegal(() -> select(List.of(), null, 1, 1, 1, false));
        expectIllegal(() -> select(List.of(), BlockPos.ZERO, -1, 1, 1, false));
        expectIllegal(() -> select(List.of(), BlockPos.ZERO, 1, -1, 1, false));
        expectIllegal(() -> select(List.of(), BlockPos.ZERO, 1, 1, -1, false));
        expectIllegal(() -> new AutoRtpLeadSelector.Lead(null, 1, 1, false));
        expectIllegal(() -> new AutoRtpLeadSelector.Lead(BlockPos.ZERO, -1, 1, false));
    }

    private static void randomizedReferenceComparison() {
        Random random = new Random(46917);
        for (int iteration = 0; iteration < 300; iteration++) {
            BlockPos player = new BlockPos(random.nextInt(100) - 50, 64, random.nextInt(100) - 50);
            int radius = random.nextInt(100);
            int minScore = 9 + random.nextInt(5);
            int minCategories = 3 + random.nextInt(3);
            boolean generated = random.nextBoolean();
            List<AutoRtpLeadSelector.Lead> leads = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                leads.add(lead(random.nextInt(300) - 150, random.nextInt(300) - 150,
                    random.nextInt(300) - 150, random.nextInt(20), random.nextInt(8), random.nextBoolean()));
            }
            var expected = leads.stream().filter(l -> l.score() >= minScore && l.categories() >= minCategories)
                .filter(l -> generated || !l.generatedNearby())
                .filter(l -> distance(player, l.position()) <= (double) radius * radius)
                .sorted(Comparator.comparingInt(AutoRtpLeadSelector.Lead::score).reversed()
                    .thenComparing(Comparator.comparingInt(AutoRtpLeadSelector.Lead::categories).reversed())
                    .thenComparingDouble(l -> distance(player, l.position()))
                    .thenComparingInt(l -> l.position().getX())
                    .thenComparingInt(l -> l.position().getY())
                    .thenComparingInt(l -> l.position().getZ()))
                .findFirst().orElse(null);
            check(expected, select(leads, player, radius, minScore, minCategories, generated));
        }
    }

    private static double distance(BlockPos a, BlockPos b) {
        return Math.pow((double) a.getX() - b.getX(), 2) + Math.pow((double) a.getZ() - b.getZ(), 2);
    }

    private static AutoRtpLeadSelector.Lead lead(int x, int y, int z, int score, int categories, boolean generated) {
        return new AutoRtpLeadSelector.Lead(new BlockPos(x, y, z), score, categories, generated);
    }

    private static AutoRtpLeadSelector.Lead select(List<AutoRtpLeadSelector.Lead> leads, BlockPos player, int radius,
                                                    int score, int categories, boolean generated) {
        return AutoRtpLeadSelector.select(leads, player, radius, score, categories, generated);
    }

    private static void expectIllegal(Runnable action) {
        try {
            action.run();
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private static void check(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
