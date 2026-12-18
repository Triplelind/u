/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares successive complete finder samples. A missing source is never treated
 * as an empty inventory: it may have moved, unloaded, or left the scan range.
 */
final class ReceivedItemJournal {
    static final int MAX_HISTORY = 128;
    static final long MAX_SAMPLE_GAP_NANOS = 10_000_000_000L;

    enum Kind {
        NewlyObserved("Newly observed"),
        CountIncreased("Observed count increased"),
        CountDecreased("Observed count decreased");

        final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    enum Filter {
        All,
        New,
        CountChanges;

        boolean accepts(Kind kind) {
            return switch (this) {
                case All -> true;
                case New -> kind == Kind.NewlyObserved;
                case CountChanges -> kind != Kind.NewlyObserved;
            };
        }
    }

    enum State {
        Waiting,
        Baseline,
        Comparing,
        Incomplete;

        String label() {
            return switch (this) {
                case Waiting -> "Waiting for a finder sample";
                case Baseline -> "Baseline captured";
                case Comparing -> "Comparing complete samples";
                case Incomplete -> "Sample incomplete; waiting for a new baseline";
            };
        }
    }

    record Key(ReceivedItemFinder.Source source, BlockPos pos, String itemId) {
        Key {
            if (source == null || pos == null || itemId == null || itemId.isBlank()) {
                throw new IllegalArgumentException("Invalid observation key");
            }
            pos = pos.immutable();
        }
    }

    record Observation(Key key, String itemName, long count) {
        Observation {
            if (key == null || itemName == null || itemName.isBlank() || count <= 0) {
                throw new IllegalArgumentException("Invalid item observation");
            }
        }
    }

    record Event(long sequence, Kind kind, Observation observation, long before, long observedAt) {
        Event {
            if (sequence <= 0 || kind == null || observation == null || before < 0) {
                throw new IllegalArgumentException("Invalid journal event");
            }
        }

        long after() {
            return observation.count();
        }

        long difference() {
            return after() - before;
        }
    }

    record Update(int newEvents, State state) {}

    private final Map<Key, Observation> previous = new LinkedHashMap<>();
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private boolean hasBaseline;
    private long baselineAt;
    private long nextSequence;
    private State state = State.Waiting;

    void clear() {
        previous.clear();
        events.clear();
        hasBaseline = false;
        baselineAt = 0;
        nextSequence = 0;
        state = State.Waiting;
    }

    void clearEvents() {
        events.clear();
    }

    void suspend() {
        previous.clear();
        hasBaseline = false;
        state = State.Waiting;
    }

    State state() {
        return state;
    }

    int size() {
        return events.size();
    }

    Update observe(ReceivedItemFinder.Snapshot sample, int limit, long lifetimeNanos) {
        if (sample == null || limit < 1 || limit > MAX_HISTORY || lifetimeNanos <= 0) {
            throw new IllegalArgumentException("Invalid journal sample");
        }
        long now = sample.observedAt();
        prune(now, limit, lifetimeNanos);

        if (sample.partial() || sample.omittedMatches() > 0) {
            // An incomplete nearest sample can omit an arbitrary source or stack.
            previous.clear();
            hasBaseline = false;
            state = State.Incomplete;
            return new Update(0, state);
        }

        Map<Key, Observation> current = aggregate(sample.entries());
        long elapsed = now - baselineAt;
        if (!hasBaseline || elapsed < 0 || elapsed >= MAX_SAMPLE_GAP_NANOS) {
            previous.clear();
            previous.putAll(current);
            hasBaseline = true;
            baselineAt = now;
            state = State.Baseline;
            return new Update(0, state);
        }

        int generated = 0;
        for (Observation observed : current.values()) {
            Observation old = previous.get(observed.key());
            Kind kind;
            if (old == null) {
                kind = Kind.NewlyObserved;
            } else if (observed.count() > old.count()) {
                kind = Kind.CountIncreased;
            } else if (observed.count() < old.count()) {
                kind = Kind.CountDecreased;
            } else {
                continue;
            }
            events.addLast(new Event(++nextSequence, kind, observed, old == null ? 0 : old.count(), now));
            generated++;
        }
        previous.clear();
        previous.putAll(current);
        baselineAt = now;
        state = State.Comparing;
        prune(now, limit, lifetimeNanos);
        return new Update(generated, state);
    }

    private static Map<Key, Observation> aggregate(List<ReceivedItemFinder.Entry> entries) {
        Map<Key, Observation> grouped = new LinkedHashMap<>();
        for (ReceivedItemFinder.Entry entry : entries) {
            if (entry == null || entry.source() == null || entry.pos() == null || entry.itemId() == null
                || entry.itemId().isBlank() || entry.count() <= 0) continue;
            Key key = new Key(entry.source(), entry.pos(), entry.itemId());
            Observation previous = grouped.get(key);
            long count = previous == null ? entry.count() : saturatedAdd(previous.count(), entry.count());
            String name = previous == null ? ReceivedItemFinder.clean(entry.itemName(), ReceivedItemFinder.MAX_NAME_LENGTH)
                : previous.itemName();
            grouped.put(key, new Observation(key, name, count));
        }
        return grouped;
    }

    private static long saturatedAdd(long value, int amount) {
        return value > Long.MAX_VALUE - amount ? Long.MAX_VALUE : value + amount;
    }

    void prune(long now, int limit, long lifetimeNanos) {
        int maximum = Math.clamp(limit, 1, MAX_HISTORY);
        long lifetime = Math.max(1, lifetimeNanos);
        events.removeIf(event -> {
            long age = now - event.observedAt();
            return age < 0 || age >= lifetime;
        });
        while (events.size() > maximum) events.removeFirst();
    }

    boolean contains(Event event) {
        return event != null && events.contains(event);
    }

    boolean remove(Event event) {
        return event != null && events.remove(event);
    }

    List<Event> newestFirst(Filter filter, String search) {
        if (filter == null) throw new IllegalArgumentException("Missing journal filter");
        var query = new ReceivedItemFinder.Query(search);
        List<Event> result = new ArrayList<>();
        for (var iterator = events.descendingIterator(); iterator.hasNext();) {
            Event event = iterator.next();
            Observation observation = event.observation();
            if (!filter.accepts(event.kind())) continue;
            if (!query.matches(observation.key().itemId(), observation.itemName())) continue;
            result.add(event);
        }
        return List.copyOf(result);
    }

    List<Location> locations(Filter filter, String search) {
        Map<LocationKey, List<Event>> grouped = new LinkedHashMap<>();
        for (Event event : newestFirst(filter, search)) {
            Key key = event.observation().key();
            LocationKey location = new LocationKey(key.source(), key.pos());
            grouped.computeIfAbsent(location, ignored -> new ArrayList<>()).add(event);
        }
        List<Location> result = new ArrayList<>(grouped.size());
        for (var entry : grouped.entrySet()) {
            List<Event> items = List.copyOf(entry.getValue());
            result.add(new Location(entry.getKey(), items, items.getFirst().observedAt()));
        }
        result.sort(Comparator.comparingLong(Location::newestAt).reversed()
            .thenComparingInt(location -> location.key().pos().getX())
            .thenComparingInt(location -> location.key().pos().getY())
            .thenComparingInt(location -> location.key().pos().getZ())
            .thenComparing(location -> location.key().source()));
        return List.copyOf(result);
    }

    record LocationKey(ReceivedItemFinder.Source source, BlockPos pos) {
        LocationKey {
            if (source == null || pos == null) throw new IllegalArgumentException("Invalid location");
            pos = pos.immutable();
        }
    }

    record Location(LocationKey key, List<Event> events, long newestAt) {
        Location {
            if (key == null || events == null || events.isEmpty()) throw new IllegalArgumentException("Empty location");
            events = List.copyOf(events);
        }
    }
}
