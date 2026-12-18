/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

public final class ReceivedItemJournalTest {
    private static final ReceivedItemFinder.Source SHELF = ReceivedItemFinder.Source.Shelf;
    private static final ReceivedItemFinder.Source CAMPFIRE = ReceivedItemFinder.Source.Campfire;
    private static final long SECOND = 1_000_000_000L;

    public static void main(String[] args) {
        baselineAndCountChanges();
        missingDoesNotMeanEmpty();
        incompleteSamplesRebaseline();
        resetAndGaps();
        boundedAndExpiredHistory();
        duplicateStacksAreAggregated();
        filtersAndLocations();
        csvEscaping();
        inputValidation();
    }

    private static void baselineAndCountChanges() {
        var journal = new ReceivedItemJournal();
        var one = entry(SHELF, 2, "minecraft:diamond", "Diamond", 3);
        check(journal.observe(sample(SECOND, one), 20, 30 * SECOND).state() == ReceivedItemJournal.State.Baseline,
            "first complete sample establishes a baseline");
        check(journal.size() == 0, "existing items do not generate alerts");
        var added = entry(CAMPFIRE, 5, "minecraft:beef", "Beef", 1);
        var eight = entry(SHELF, 2, "minecraft:diamond", "Diamond", 8);
        check(journal.observe(sample(2 * SECOND, eight, added), 20, 30 * SECOND).newEvents() == 2,
            "new source and changed count create events");
        var events = journal.newestFirst(ReceivedItemJournal.Filter.All, "");
        check(events.get(0).kind() == ReceivedItemJournal.Kind.NewlyObserved, "new match is labelled as observed");
        check(events.get(1).kind() == ReceivedItemJournal.Kind.CountIncreased, "increase is classified");
        check(events.get(1).before() == 3 && events.get(1).after() == 8, "before and after counts are correct");
        journal.observe(sample(3 * SECOND, one, added), 20, 30 * SECOND);
        check(journal.newestFirst(ReceivedItemJournal.Filter.All, "").getFirst().kind()
            == ReceivedItemJournal.Kind.CountDecreased, "decrease is classified");
        check(journal.observe(sample(4 * SECOND, one, added), 20, 30 * SECOND).newEvents() == 0,
            "unchanged observations are not repeated");
    }

    private static void missingDoesNotMeanEmpty() {
        var journal = new ReceivedItemJournal();
        var entry = entry(SHELF, -2, "minecraft:diamond", "Diamond", 1);
        journal.observe(sample(SECOND, entry), 10, 30 * SECOND);
        check(journal.observe(sample(2 * SECOND), 10, 30 * SECOND).newEvents() == 0,
            "unloaded or missing sources do not generate removal claims");
        check(journal.observe(sample(3 * SECOND, entry), 10, 30 * SECOND).newEvents() == 1,
            "a returning source is newly observed, not claimed as created");
        check(journal.newestFirst(ReceivedItemJournal.Filter.All, "").getFirst().kind()
            == ReceivedItemJournal.Kind.NewlyObserved, "return is correctly labelled");
    }

    private static void incompleteSamplesRebaseline() {
        var journal = new ReceivedItemJournal();
        var old = entry(SHELF, 1, "minecraft:iron_ingot", "Iron", 5);
        var changed = entry(SHELF, 1, "minecraft:iron_ingot", "Iron", 7);
        journal.observe(sample(SECOND, old), 10, 30 * SECOND);
        var partial = new ReceivedItemFinder.Snapshot(List.of(changed), 512, 0, true, 2 * SECOND);
        check(journal.observe(partial, 10, 30 * SECOND).state() == ReceivedItemJournal.State.Incomplete,
            "partial source scan suspends comparisons");
        check(journal.observe(sample(3 * SECOND, changed), 10, 30 * SECOND).newEvents() == 0,
            "first complete sample after partial establishes baseline");
        var limited = new ReceivedItemFinder.Snapshot(List.of(old), 3, 1, false, 4 * SECOND);
        check(journal.observe(limited, 10, 30 * SECOND).state() == ReceivedItemJournal.State.Incomplete,
            "omitted matches also suspend comparisons");
        check(journal.observe(sample(5 * SECOND, old), 10, 30 * SECOND).newEvents() == 0,
            "limited result cannot cause a later false change");
    }

    private static void resetAndGaps() {
        var journal = new ReceivedItemJournal();
        var old = entry(SHELF, 1, "minecraft:diamond", "Diamond", 1);
        var changed = entry(SHELF, 1, "minecraft:diamond", "Diamond", 4);
        journal.observe(sample(SECOND, old), 10, 90 * SECOND);
        check(journal.observe(sample(12 * SECOND, changed), 10, 90 * SECOND).state() == ReceivedItemJournal.State.Baseline,
            "a long observation gap forces a new baseline");
        journal.suspend();
        check(journal.state() == ReceivedItemJournal.State.Waiting, "suspension reports waiting");
        check(journal.observe(sample(13 * SECOND, old), 10, 90 * SECOND).newEvents() == 0,
            "resumption does not invent a count change");
        journal.observe(sample(14 * SECOND, changed), 10, 90 * SECOND);
        journal.clearEvents();
        check(journal.size() == 0, "event clear is bounded");
        check(journal.observe(sample(15 * SECOND, old), 10, 90 * SECOND).newEvents() == 1,
            "clearing events does not destroy the current baseline");
        journal.clear();
        check(journal.state() == ReceivedItemJournal.State.Waiting && journal.size() == 0, "full clear resets state");
    }

    private static void boundedAndExpiredHistory() {
        var journal = new ReceivedItemJournal();
        var previous = entry(SHELF, 1, "minecraft:stone", "Stone", 1);
        journal.observe(sample(SECOND, previous), 2, 10 * SECOND);
        for (int i = 2; i <= 5; i++) {
            journal.observe(sample(i * SECOND, entry(SHELF, 1, "minecraft:stone", "Stone", i)), 2, 10 * SECOND);
        }
        check(journal.size() == 2, "history limit evicts oldest events");
        journal.prune(14 * SECOND, 2, 10 * SECOND);
        check(journal.size() == 1, "age limit removes events at the cutoff");
        journal.prune(15 * SECOND, 2, 10 * SECOND);
        check(journal.size() == 0, "age expiry removes the last event");
    }

    private static void duplicateStacksAreAggregated() {
        var journal = new ReceivedItemJournal();
        var a = entry(SHELF, 1, "minecraft:diamond", "Diamond", 2);
        var b = entry(SHELF, 1, "minecraft:diamond", "Diamond", 4);
        journal.observe(sample(SECOND, a, b), 10, 30 * SECOND);
        var total = entry(SHELF, 1, "minecraft:diamond", "Diamond", 6);
        check(journal.observe(sample(2 * SECOND, total), 10, 30 * SECOND).newEvents() == 0,
            "rearranged stacks with the same total do not create a change");
        check(journal.observe(sample(3 * SECOND, a, total), 10, 30 * SECOND).newEvents() == 1,
            "aggregate count change is captured");
        check(journal.newestFirst(ReceivedItemJournal.Filter.All, "").getFirst().after() == 8,
            "event stores the aggregate observed count");
    }

    private static void filtersAndLocations() {
        var journal = new ReceivedItemJournal();
        journal.observe(sample(SECOND), 10, 30 * SECOND);
        var iron = entry(SHELF, 1, "minecraft:iron_ingot", "Iron Ingot", 1);
        var gold = entry(SHELF, 1, "minecraft:gold_ingot", "Gold Ingot", 2);
        var cooked = entry(CAMPFIRE, 3, "minecraft:cooked_beef", "Cooked Beef", 1);
        journal.observe(sample(2 * SECOND, iron, gold, cooked), 10, 30 * SECOND);
        journal.observe(sample(3 * SECOND, entry(SHELF, 1, "minecraft:iron_ingot", "Iron Ingot", 3), gold, cooked), 10, 30 * SECOND);
        check(journal.newestFirst(ReceivedItemJournal.Filter.New, "").size() == 3, "new-only filter");
        check(journal.newestFirst(ReceivedItemJournal.Filter.CountChanges, "iron").size() == 1, "count and search filter");
        var locations = journal.locations(ReceivedItemJournal.Filter.All, "");
        check(locations.size() == 2 && locations.getFirst().events().size() == 3,
            "events group by source location with newest first");
        var event = journal.newestFirst(ReceivedItemJournal.Filter.All, "").getFirst();
        check(journal.contains(event) && journal.remove(event) && !journal.contains(event), "forget removes only the selected event");
        try {
            locations.getFirst().events().clear();
            throw new AssertionError("location events must be immutable");
        } catch (UnsupportedOperationException expected) {
            // A menu snapshot cannot change journal history.
        }
    }

    private static void csvEscaping() {
        var journal = new ReceivedItemJournal();
        journal.observe(sample(SECOND), 10, 30 * SECOND);
        journal.observe(sample(2 * SECOND, entry(SHELF, 1, "minecraft:paper", " =formula,\"quoted\"", 1)), 10, 30 * SECOND);
        String csv = ReceivedItemJournalCsv.build("minecraft:overworld",
            journal.newestFirst(ReceivedItemJournal.Filter.All, ""), 3 * SECOND);
        check(csv.contains("\"'=formula,\"\"quoted\"\"\""), "CSV escapes quotes and spreadsheet formulas");
        check(csv.endsWith(",0,1,1\r\n"), "CSV reports counts and observation age");
        check(csv.indexOf('\n') != csv.lastIndexOf('\n'), "header and observation are present");
    }

    private static void inputValidation() {
        var journal = new ReceivedItemJournal();
        expectInvalid(() -> journal.observe(null, 1, SECOND));
        expectInvalid(() -> journal.observe(sample(0), 0, SECOND));
        expectInvalid(() -> journal.observe(sample(0), ReceivedItemJournal.MAX_HISTORY + 1, SECOND));
        expectInvalid(() -> journal.observe(sample(0), 1, 0));
        expectInvalid(() -> journal.newestFirst(null, ""));
        expectInvalid(() -> ReceivedItemJournalCsv.build("minecraft:overworld", null, 0));
        var tooMany = new ArrayList<ReceivedItemJournal.Event>();
        for (int i = 0; i <= ReceivedItemJournal.MAX_HISTORY; i++) tooMany.add(null);
        expectInvalid(() -> ReceivedItemJournalCsv.build("minecraft:overworld", tooMany, 0));
    }

    private static ReceivedItemFinder.Entry entry(ReceivedItemFinder.Source source, int x, String id, String name, int count) {
        return new ReceivedItemFinder.Entry(source, new BlockPos(x, 64, 0), id, name, count, x * (double) x);
    }

    private static ReceivedItemFinder.Snapshot sample(long now, ReceivedItemFinder.Entry... entries) {
        return new ReceivedItemFinder.Snapshot(List.of(entries), entries.length, 0, false, now);
    }

    private static void expectInvalid(Runnable action) {
        try {
            action.run();
            throw new AssertionError("expected invalid input rejection");
        } catch (IllegalArgumentException expected) {
            // Invalid inputs should be rejected before changing journal state.
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
