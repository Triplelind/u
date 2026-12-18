/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public final class ESPMotionSelectionTest {
    public static void main(String[] args) {
        nearestEntitiesWinRegardlessOfOrder();
        retentionLimitsChurnButAllowsCloserEntities();
        equalDistancesAreDeterministic();
        invalidCoordinatesAndDuplicatesDoNotConsumeSlots();
        fullHistoryAdmitsNewSelectionImmediately();
        randomizedSelectionMatchesReference();
    }

    private static void nearestEntitiesWinRegardlessOfOrder() {
        var selector = new ESPMotionSelection<Integer>(128);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 300; i++) order.add(i);
        Collections.shuffle(order, new Random(141));
        for (int i : order) selector.offer(id(i), i, (double) i * i, false);
        Set<UUID> expected = new HashSet<>();
        for (int i = 0; i < 128; i++) expected.add(id(i));
        check(selector.ids().equals(expected), "closest 128 must be selected");
        selector.clear();
        Collections.reverse(order);
        for (int i : order) selector.offer(id(i), i, (double) i * i, false);
        check(selector.ids().equals(expected), "selection must not depend on iteration order");
    }

    private static void retentionLimitsChurnButAllowsCloserEntities() {
        var selector = new ESPMotionSelection<String>(1);
        selector.offer(id(1), "existing", 100, true);
        selector.offer(id(2), "new", 81, false);
        check(selector.ids().contains(id(1)), "one-block difference should retain the existing trail");
        selector.clear();
        selector.offer(id(1), "existing", 100, true);
        selector.offer(id(2), "new", 49, false);
        check(selector.ids().contains(id(2)), "a substantially closer entity must replace the old trail");
    }

    private static void equalDistancesAreDeterministic() {
        var selector = new ESPMotionSelection<Integer>(2);
        selector.offer(id(3), 3, 100, false);
        selector.offer(id(2), 2, 100, false);
        selector.offer(id(1), 1, 100, false);
        check(selector.ids().equals(Set.of(id(1), id(2))), "UUID breaks equal-distance ties");
    }

    private static void invalidCoordinatesAndDuplicatesDoNotConsumeSlots() {
        var selector = new ESPMotionSelection<Integer>(2);
        selector.offer(null, 1, 1, false);
        selector.offer(id(1), null, 1, false);
        selector.offer(id(1), 1, Double.NaN, false);
        selector.offer(id(1), 1, Double.POSITIVE_INFINITY, false);
        selector.offer(id(1), 1, -1, false);
        check(selector.ids().isEmpty(), "invalid candidates must be ignored");
        selector.offer(id(1), 1, 1, false);
        selector.offer(id(1), 1, 1, false);
        selector.offer(id(2), 2, 4, false);
        check(selector.ids().equals(Set.of(id(1), id(2))), "duplicate ID must not occupy a second slot");
    }

    private static void fullHistoryAdmitsNewSelectionImmediately() {
        var history = new ESPMotionHistory();
        history.beginUpdate(0, 1_000_000_000L);
        for (int i = 0; i < 128; i++) history.observe(id(i), i, 0, 0);
        history.endUpdate();
        var selector = new ESPMotionSelection<Integer>(128);
        for (int i = 1; i < 128; i++) selector.offer(id(i), i, (double) i * i, history.contains(id(i)));
        selector.offer(id(200), 200, 0, history.contains(id(200)));
        history.beginUpdate(50_000_000L, 1_000_000_000L);
        history.retain(selector.ids());
        for (var selected : selector.entries()) history.observe(selected.id(), selected.value(), 0, 0);
        history.endUpdate();
        check(history.contains(id(200)), "new tracked entity must be admitted in the same update");
        check(!history.contains(id(0)), "entity outside the selected set must be removed");
        history.clear();
        check(!history.contains(id(200)), "world reset must discard trails");
    }

    private record Candidate(UUID id, double distance, boolean tracked) {}

    private static void randomizedSelectionMatchesReference() {
        Random random = new Random(39261);
        for (int iteration = 0; iteration < 100; iteration++) {
            var selector = new ESPMotionSelection<Integer>(17);
            List<Candidate> candidates = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                double distance = random.nextInt(30);
                candidates.add(new Candidate(id(i), distance, random.nextBoolean()));
            }
            Collections.shuffle(candidates, random);
            for (Candidate candidate : candidates) {
                selector.offer(candidate.id(), 1, candidate.distance() * candidate.distance(), candidate.tracked());
            }
            Set<UUID> expected = new HashSet<>();
            candidates.stream().sorted(Comparator
                .comparingDouble((Candidate c) -> Math.max(0, c.distance() - (c.tracked() ? 2 : 0)))
                .thenComparingDouble(Candidate::distance).thenComparing(Candidate::id))
                .limit(17).map(Candidate::id).forEach(expected::add);
            check(selector.ids().equals(expected), "bounded selection must match sorted reference");
        }
    }

    private static UUID id(long n) { return new UUID(0, n); }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
