/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class BaseLeadSurveyFilteringTest {
    public static void main(String[] args) {
        List<BaseLeadClusters.Snapshot> snapshots = new ArrayList<>();
        for (int i = 0; i < 40; i++) snapshots.add(cluster(i * 64, true));
        snapshots.add(cluster(-128, false));
        List<BaseLeadClusters.Lead> normal = BaseLeadClusters.find(snapshots, List.of());
        check(normal.size() == 32, "normal view retains its result limit");
        check(normal.stream().noneMatch(lead -> lead.anchor().getX() < 0), "fixture must fill the normal view");
        List<BaseLeadClusters.Lead> filtered = BaseLeadClusters.find(snapshots, List.of(), lead -> lead.anchor().getX() < 0);
        check(filtered.size() == 1 && filtered.getFirst().anchor().getX() == -128,
            "nearby candidate must be filtered before the result cap");
        check(filtered.getFirst().score() == 9, "filter changed the score");

        // A filter on lead anchors must not remove evidence in neighboring cells.
        var left = new BaseLeadClusters.Accumulator();
        var right = new BaseLeadClusters.Accumulator();
        left.observe(BaseLeadClusters.Kind.STORAGE, new BlockPos(15, 0, 0));
        right.observe(BaseLeadClusters.Kind.STATION, new BlockPos(16, 0, 0));
        for (int i = 0; i < 4; i++) right.observe(BaseLeadClusters.Kind.BUILDING, new BlockPos(17 + i, 0, 0));
        var boundary = BaseLeadClusters.find(List.of(left.snapshot(), right.snapshot()), List.of(),
            lead -> lead.anchor().getX() == 15);
        check(boundary.size() == 1 && boundary.getFirst().score() == 9,
            "evidence across the filter boundary must still contribute");
        verifySurveyFilter();
        verifyTruncatedScans();
    }

    private static void verifySurveyFilter() {
        var filter = new ChunkInsights.SurveyFilter(BlockPos.ZERO, 5, 10, 3, false);
        var categories = Set.of(BaseLeadClusters.Kind.STORAGE, BaseLeadClusters.Kind.STATION, BaseLeadClusters.Kind.LIGHT);
        var boundary = new BaseLeadClusters.Lead(new BlockPos(3, -64, 4), 10, categories, false);
        check(filter.matches(boundary), "horizontal boundary should include underground leads");
        check(!filter.matches(new BaseLeadClusters.Lead(new BlockPos(6, 0, 0), 10, categories, false)), "out of range");
        check(!filter.matches(new BaseLeadClusters.Lead(BlockPos.ZERO, 9, categories, false)), "low score");
        check(!filter.matches(new BaseLeadClusters.Lead(BlockPos.ZERO, 10, Set.of(BaseLeadClusters.Kind.STORAGE), false)), "few categories");
        check(!filter.matches(new BaseLeadClusters.Lead(BlockPos.ZERO, 10, categories, true)), "generated clue");
        var permitGenerated = new ChunkInsights.SurveyFilter(BlockPos.ZERO, 5, 10, 3, true);
        check(permitGenerated.matches(new BaseLeadClusters.Lead(BlockPos.ZERO, 10, categories, true)), "opt in to generated clue");
    }

    private static void verifyTruncatedScans() {
        var complete = new BaseLeadClusters.Snapshot(List.of(), false);
        var truncated = new BaseLeadClusters.Snapshot(List.of(), true);
        check(ChunkInsights.surveyComplete(List.of(complete, complete)), "complete observations should be ready");
        check(!ChunkInsights.surveyComplete(List.of(complete, truncated)), "truncation must not be treated as full coverage");
        var mutable = new ArrayList<ChunkInsights.ObservedLead>();
        mutable.add(new ChunkInsights.ObservedLead(BlockPos.ZERO, 10, 3, false));
        var pending = ChunkInsights.surveyedLeads(true, List.of(complete), mutable);
        var ready = ChunkInsights.surveyedLeads(false, List.of(complete), mutable);
        var survey = ChunkInsights.surveyedLeads(false, List.of(truncated), mutable);
        mutable.clear();
        check(!pending.ready() && !pending.truncated() && pending.leads().size() == 1,
            "pending neighbors must not hide a completed chunk's lead");
        check(ready.ready() && !ready.truncated() && ready.leads().size() == 1,
            "all complete chunks should permit the survey to finish");
        check(survey.truncated() && !survey.ready() && survey.leads().size() == 1,
            "an incomplete survey must preserve observed leads");
    }

    private static BaseLeadClusters.Snapshot cluster(int x, boolean strong) {
        var scan = new BaseLeadClusters.Accumulator();
        scan.observe(BaseLeadClusters.Kind.STORAGE, new BlockPos(x, 0, 0));
        scan.observe(BaseLeadClusters.Kind.STATION, new BlockPos(x + 1, 0, 0));
        for (int i = 0; i < 4; i++) scan.observe(BaseLeadClusters.Kind.BUILDING, new BlockPos(x + 2 + i, 0, 0));
        if (strong) {
            scan.observe(BaseLeadClusters.Kind.LIGHT, new BlockPos(x + 6, 0, 0));
            scan.observe(BaseLeadClusters.Kind.LIGHT, new BlockPos(x + 7, 0, 0));
        }
        return scan.snapshot();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
