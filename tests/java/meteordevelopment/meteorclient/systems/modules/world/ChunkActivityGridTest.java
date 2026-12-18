/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

public final class ChunkActivityGridTest {
    public static void main(String[] args) {
        var unloaded = ChunkActivityGrid.cell(false, true, false, false, 80, 4);
        check(unloaded.state() == ChunkActivityGrid.State.UNLOADED && !unloaded.storage(), "unloaded chunks discard stale evidence");
        check(ChunkActivityGrid.text(unloaded).equals("?"), "unloaded chunks are visibly unknown");

        var replacement = ChunkActivityGrid.cell(true, false, false, false, 80, 4);
        var pending = ChunkActivityGrid.cell(true, true, true, false, 80, 4);
        var preview = ChunkActivityGrid.cell(true, true, false, true, 80, 4);
        for (var cell : new ChunkActivityGrid.Cell[] {replacement, pending}) {
            check(cell.state() == ChunkActivityGrid.State.SCANNING && !cell.storage(), "incomplete results do not appear final");
            check(ChunkActivityGrid.text(cell).equals("."), "incomplete results show a scan indicator");
        }
        check(preview.state() == ChunkActivityGrid.State.PREVIEW && preview.storage() && preview.score() == 0,
            "a current storage preview is shown without pretending the terrain scan is complete");
        check(ChunkActivityGrid.text(preview).equals("~"), "a preview has its own indicator");
        var missing = ChunkActivityGrid.cell(true, true, true, true, 0, 0);
        check(missing.state() == ChunkActivityGrid.State.SCANNING && !missing.storage(), "an empty preview remains unknown");

        var empty = ChunkActivityGrid.cell(true, true, false, false, 0, 0);
        var clues = ChunkActivityGrid.cell(true, true, false, false, 5, 2);
        check(empty.state() == ChunkActivityGrid.State.COMPLETE && ChunkActivityGrid.text(empty).equals("0"), "a completed zero score is distinct from unknown");
        check(clues.storage() && ChunkActivityGrid.text(clues).equals("5"), "completed storage and score are displayed");
        check(ChunkActivityGrid.color(empty, 3) != ChunkActivityGrid.color(clues, 3), "threshold changes the completed cell color");
        check(ChunkActivityGrid.color(clues, 6) != ChunkActivityGrid.color(clues, 5), "threshold follows the user's setting");
        check(ChunkActivityGrid.text(ChunkActivityGrid.cell(true, true, false, false, 100, 0)).equals("+"), "large scores fit the grid");
        check(ChunkActivityGrid.text(ChunkActivityGrid.cell(true, true, false, false, -1, 0)).equals("0"), "scores cannot display negative values");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
