/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public final class ESPLastSeenBrowserTest {
    private static final long SECOND = 1_000_000_000L;

    public static void main(String[] args) {
        filteringAndRange();
        sortingAndTies();
        lifetimeAndClock();
        paginationAndImmutability();
        invalidAndNonFiniteValues();
        randomizedReference();
    }

    private static void filteringAndRange() {
        var entries = List.of(observation(1, "Alex", "player", 0, 0, 2, 0),
            observation(2, "Zombie", "zombie", 0, 10, 0, 0), observation(3, "Sheep", "sheep", 4, 0, 0, 0));
        check(query(entries, ESPLastSeenBrowser.Order.Nearest, "PLAYER", 0).getFirst().observation().name().equals("Alex"),
            "case-insensitive type search");
        check(query(entries, ESPLastSeenBrowser.Order.Nearest, " shE ", 0).getFirst().observation().name().equals("Sheep"),
            "trimmed name search");
        check(query(entries, ESPLastSeenBrowser.Order.Nearest, "", 3).size() == 1, "range includes vertical distance");
        check(query(entries, ESPLastSeenBrowser.Order.Nearest, "", 0).size() == 3, "zero range is unlimited");
    }

    private static void sortingAndTies() {
        var entries = List.of(observation(4, "a", "x", 1, 0, 0, 3 * SECOND),
            observation(2, "b", "x", -1, 0, 0, 3 * SECOND), observation(1, "c", "x", 9, 0, 0, SECOND));
        var nearest = query(entries, ESPLastSeenBrowser.Order.Nearest, "", 0);
        check(nearest.get(0).observation().id().equals(id(2)) && nearest.get(1).observation().id().equals(id(4)),
            "equal positions and ages use stable UUID order");
        check(query(entries, ESPLastSeenBrowser.Order.Oldest, "", 0).getFirst().observation().id().equals(id(1)), "oldest first");
        check(query(entries, ESPLastSeenBrowser.Order.Newest, "", 0).getFirst().observation().id().equals(id(2)), "newest first");
    }

    private static void lifetimeAndClock() {
        var entries = List.of(observation(1, "old", "x", 0, 0, 0, 0),
            observation(2, "new", "x", 0, 0, 0, 5 * SECOND), observation(3, "future", "x", 0, 0, 0, 20 * SECOND));
        var filtered = ESPLastSeenBrowser.filter(entries, 0, 0, 0, 10 * SECOND, 10 * SECOND,
            ESPLastSeenBrowser.Order.Newest, "", 0);
        check(filtered.size() == 2 && filtered.getFirst().ageNanos() == 0, "expiry boundary and future times");
        check(ESPLastSeenBrowser.filter(entries, 0, 0, 0, 10 * SECOND, 0,
            ESPLastSeenBrowser.Order.Newest, "", 0).size() == 3, "zero lifetime preserves existing unlimited history");
    }

    private static void paginationAndImmutability() {
        var entries = query(List.of(observation(1, "a", "x", 0, 0, 0, 0), observation(2, "b", "x", 1, 0, 0, 0),
            observation(3, "c", "x", 2, 0, 0, 0)), ESPLastSeenBrowser.Order.Nearest, "", 0);
        var page = ESPLastSeenBrowser.page(entries, 999, 2);
        check(page.pages() == 2 && page.index() == 1 && page.total() == 3 && page.entries().size() == 1, "last page clamps");
        check(ESPLastSeenBrowser.page(List.of(), -1, 2).pages() == 1, "empty pages remain usable");
        try { entries.clear(); throw new AssertionError("snapshot mutable"); }
        catch (UnsupportedOperationException expected) { }
        try { page.entries().clear(); throw new AssertionError("page mutable"); }
        catch (UnsupportedOperationException expected) { }
    }

    private static void invalidAndNonFiniteValues() {
        var values = new ArrayList<ESPLastSeenBrowser.Observation>();
        values.add(null);
        values.add(observation(1, "x", "x", Double.NaN, 0, 0, 0));
        values.add(observation(2, "x", "x", Double.POSITIVE_INFINITY, 0, 0, 0));
        values.add(observation(3, "x", "x", 0, 0, 0, 0));
        check(query(values, ESPLastSeenBrowser.Order.Nearest, "", 0).size() == 1, "invalid observed positions ignored");
        expectIllegal(() -> ESPLastSeenBrowser.page(List.of(), 0, 0));
        expectIllegal(() -> ESPLastSeenBrowser.filter(List.of(), Double.NaN, 0, 0, 0, 0, ESPLastSeenBrowser.Order.Nearest, "", 0));
        expectIllegal(() -> ESPLastSeenBrowser.filter(List.of(), 0, 0, 0, 0, -1, ESPLastSeenBrowser.Order.Nearest, "", 0));
    }

    private static void randomizedReference() {
        Random random = new Random(762511);
        for (int run = 0; run < 100; run++) {
            List<ESPLastSeenBrowser.Observation> observations = new ArrayList<>();
            for (int i = 0; i < 250; i++) {
                observations.add(observation(i, "entity", "player", random.nextInt(200) - 100,
                    random.nextInt(80) - 40, random.nextInt(200) - 100, random.nextInt(1000)));
            }
            var result = ESPLastSeenBrowser.filter(observations, 0, 0, 0, 1000, 0, ESPLastSeenBrowser.Order.Nearest, "", 0);
            var expected = observations.stream().sorted(Comparator.comparingDouble(ESPLastSeenBrowserTest::distance)
                .thenComparing(Comparator.comparingLong(ESPLastSeenBrowser.Observation::seenAt).reversed())
                .thenComparing(ESPLastSeenBrowser.Observation::id)).toList();
            check(result.stream().map(ESPLastSeenBrowser.Entry::observation).toList().equals(expected), "nearest ordering must match reference");
        }
    }

    private static ESPLastSeenBrowser.Observation observation(long id, String name, String kind, double x, double y, double z, long time) {
        return new ESPLastSeenBrowser.Observation(id(id), name, kind, x, y, z, time);
    }
    private static double distance(ESPLastSeenBrowser.Observation o) { return o.x() * o.x() + o.y() * o.y() + o.z() * o.z(); }
    private static UUID id(long value) { return new UUID(0, value); }
    private static List<ESPLastSeenBrowser.Entry> query(List<ESPLastSeenBrowser.Observation> values, ESPLastSeenBrowser.Order order, String search, int range) {
        return ESPLastSeenBrowser.filter(values, 0, 0, 0, 10 * SECOND, 0, order, search, range);
    }
    private static void expectIllegal(Runnable action) {
        try { action.run(); throw new AssertionError("expected IllegalArgumentException"); }
        catch (IllegalArgumentException expected) { }
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
