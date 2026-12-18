/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;
import java.util.List;

public final class StorageIndividualBeamsTest {
    public static void main(String[] args) {
        var selection = new StorageIndividualBeams(2);
        var mutable = new BlockPos.MutableBlockPos(2, 0, 0);
        selection.offer(mutable, 4, 12);
        mutable.set(200, 0, 0);
        selection.offer(new BlockPos(-1, 0, 0), 1, 23);
        selection.offer(new BlockPos(1, 0, 0), 1, 34);
        selection.offer(new BlockPos(0, 0, 0), Double.NaN, 45);
        var beams = selection.nearest();
        check(beams.size() == 2 && beams.get(0).pos().getX() == -1 && beams.get(1).pos().getX() == 1,
            "the closest positions win, with stable ties");
        check(beams.get(0).color() == 23, "colors follow their selected positions");
        selection.clear();
        selection.offer(mutable.set(2, 0, 0), 4, 12);
        mutable.set(100, 0, 0);
        check(selection.nearest().equals(List.of(new StorageIndividualBeams.Beam(new BlockPos(2, 0, 0), 4, 12))),
            "a single position is kept as an immutable snapshot");
        selection.clear();
        selection.offer(new BlockPos(0, 0, 0), Double.POSITIVE_INFINITY, 1);
        selection.offer(new BlockPos(0, 0, 0), -1, 1);
        check(selection.nearest().isEmpty(), "invalid distances are ignored");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
