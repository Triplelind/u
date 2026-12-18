/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import java.util.List;

public final class ESPMotionReviewTest {
    public static void main(String[] args) {
        var samples = List.of(
            point(0, 0, 0, 20, true, true),
            point(4, 3, 4, 20, false, false),
            point(8, 100, 4, 10, true, true),
            point(12, 104, 4, 12, true, false));
        var stats = ESP.ReviewAnalyzer.summarize(samples, 0, 3);
        check(stats.gaps() == 1 && stats.coveredTicks() == 8, "missing interval must not count as observed time");
        check(stats.distance() == 9 && stats.horizontal() == 7, "gap does not inflate travel");
        check(stats.ascent() == 4 && stats.descent() == 0, "records elevation on continuous segments");
        check(stats.takeoffs() == 1 && stats.landings() == 0, "does not infer landing across a gap");
        check(stats.healthMin() == 10 && stats.healthMax() == 20, "health comes from actual samples");
        check(stats.peakSpeed() == 25 && stats.meanSpeed() == 22.5, "speed excludes the discontinuity");

        check(ESP.ReviewAnalyzer.discontinuity(samples.get(1), samples.get(2), 4), "breaks at a large position correction");
        check(ESP.ReviewAnalyzer.discontinuity(samples.get(0), point(8, 0, 0, 20, true, false), 4),
            "breaks when more than one sample interval has elapsed");
        check(ESP.ReviewAnalyzer.interpolated(samples, 6, 0, 3) == null, "cursor disappears in an observation gap");
        var middle = ESP.ReviewAnalyzer.interpolated(samples, 2, 0, 3);
        check(middle.x() == 1.5 && middle.y() == 2, "interpolates only within continuous motion");
        check(ESP.ReviewAnalyzer.interpolated(samples, 8, 0, 3).equals(samples.get(2)), "exact frame survives a gap");

        var path = ESP.ReviewAnalyzer.path(samples, 0, 3, 12);
        check(path.size() == 2 && path.stream().noneMatch(line -> line.start() < 2 && line.end() >= 2),
            "does not render across a segment boundary");
        check(ESP.ReviewAnalyzer.path(samples, 0, 3, 1).size() == 1, "enforces the hard line budget");
        var bend = List.of(point(0, 0, 0, 20, true, true), point(4, 4, 3, 20, true, false),
            point(8, 8, 0, 20, true, false));
        check(ESP.ReviewAnalyzer.path(bend, 0, 2, 2).stream().anyMatch(line -> line.end() == 1),
            "uses available budget to retain a meaningful bend");
        check(ESP.ReviewAnalyzer.path(bend, 1, 1, 12).isEmpty(), "one frame produces no lines");
    }

    private static ESP.ReviewSample point(int tick, double x, double y, float health, boolean grounded, boolean gap) {
        return new ESP.ReviewSample(tick, x, y, 0, 1, 2, grounded, health, gap);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
