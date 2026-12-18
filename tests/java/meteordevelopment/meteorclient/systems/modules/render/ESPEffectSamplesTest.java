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

public final class ESPEffectSamplesTest {
    private static final Comparator<ESP.EffectSubject> NEAREST = Comparator
        .comparingDouble((ESP.EffectSubject subject) -> subject.distanceSquared()).thenComparing(ESP.EffectSubject::uuid);
    private static final ESP.EffectEntry SPEED = new ESP.EffectEntry("minecraft:speed", 0, 200);

    public static void main(String[] args) {
        matchingEntitiesAreNotHiddenByEmptySamples();
        journalStillObservesFinalEffectRemoval();
        randomizedSelectionsMatchFullSort();
    }

    private static ESP.EffectSubject subject(int id, double distance, boolean matching) {
        return new ESP.EffectSubject(new UUID(0, id), id, "Entity " + id, "player", distance, 64, 0,
            distance * distance, matching ? List.of(SPEED) : List.of());
    }

    private static void offer(ESP.EffectSamples samples, ESP.EffectSubject subject) {
        boolean baseline = samples.acceptsBaseline(subject.distanceSquared(), subject.uuid());
        boolean matching = samples.acceptsMatching(subject.distanceSquared(), subject.uuid());
        if (baseline || (matching && !subject.effects().isEmpty())) samples.offer(subject);
    }

    private static void matchingEntitiesAreNotHiddenByEmptySamples() {
        ESP.EffectSamples samples = new ESP.EffectSamples();
        samples.begin(2);
        for (ESP.EffectSubject subject : List.of(subject(1, 1, false), subject(2, 2, false),
            subject(3, 5, true), subject(4, 3, true), subject(5, 4, true))) offer(samples, subject);
        check(samples.baseline().stream().map(ESP.EffectSubject::uuid).toList().equals(List.of(new UUID(0, 1), new UUID(0, 2))),
            "journal baseline remains the nearest eligible entities");
        check(samples.matching().stream().map(ESP.EffectSubject::uuid).toList().equals(List.of(new UUID(0, 4), new UUID(0, 5))),
            "the display retains the nearest matching entities even beyond an empty baseline");
        samples.clear();
        check(!samples.acceptsBaseline(1, new UUID(0, 1)) && !samples.acceptsMatching(1, new UUID(0, 1)),
            "a cleared sample does not accept entities until restarted");
    }

    private static void journalStillObservesFinalEffectRemoval() {
        ESP.EffectSamples samples = new ESP.EffectSamples();
        ESP.EffectChangeJournal journal = new ESP.EffectChangeJournal();
        samples.begin(2);
        offer(samples, subject(1, 1, true));
        journal.update(samples.baseline(), 1, 10, 200);
        samples.begin(2);
        offer(samples, subject(1, 1, false));
        journal.update(samples.baseline(), 2, 10, 200);
        check(samples.matching().isEmpty(), "empty effects do not occupy matching slots");
        check(journal.recent().size() == 1 && journal.recent().getFirst().kind() == ESP.EffectChangeKind.Removed,
            "the journal records removal of the last matching effect");
    }

    private static void randomizedSelectionsMatchFullSort() {
        Random random = new Random(445021);
        for (int trial = 0; trial < 600; trial++) {
            int limit = 1 + random.nextInt(12);
            List<ESP.EffectSubject> all = new ArrayList<>();
            for (int id = 1, count = random.nextInt(100); id <= count; id++) {
                all.add(subject(id, random.nextInt(25), random.nextBoolean()));
            }
            java.util.Collections.shuffle(all, random);
            ESP.EffectSamples samples = new ESP.EffectSamples();
            samples.begin(limit);
            for (ESP.EffectSubject subject : all) offer(samples, subject);
            List<ESP.EffectSubject> baseline = all.stream().sorted(NEAREST).limit(limit).toList();
            List<ESP.EffectSubject> matching = all.stream().filter(s -> !s.effects().isEmpty()).sorted(NEAREST).limit(limit).toList();
            check(samples.baseline().equals(baseline), "baseline matches full sort");
            check(samples.matching().equals(matching), "matching selection matches full sort");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
