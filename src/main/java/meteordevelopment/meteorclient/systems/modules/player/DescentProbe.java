/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import java.util.function.IntFunction;

final class DescentProbe {
    enum Cell { OPEN, FLOOR, LAVA, UNCERTAIN }
    enum Hazard { LAVA, DROP, VOID, UNCERTAIN, NO_LANDING, UNLOADED }
    record Warning(Hazard hazard, int depth) {}

    private DescentProbe() {}

    // Depth is measured from the top of the block the player is about to remove.
    // Stop at the first possible landing or hazard; blocks behind it can't describe this descent.
    static Warning inspect(int floorY, int minY, int depthLimit, int minDrop, IntFunction<Cell> column) {
        for (int depth = 1; depth <= depthLimit; depth++) {
            int y = floorY - depth;
            if (y < minY) return new Warning(Hazard.VOID, depth - 1);
            switch (column.apply(y)) {
                case OPEN -> { }
                case FLOOR -> { return depth >= minDrop ? new Warning(Hazard.DROP, depth) : null; }
                case LAVA -> { return new Warning(Hazard.LAVA, depth); }
                case UNCERTAIN -> { return new Warning(Hazard.UNCERTAIN, depth); }
            }
        }
        if (floorY - depthLimit == minY) return new Warning(Hazard.VOID, depthLimit);
        return new Warning(Hazard.NO_LANDING, depthLimit);
    }
}
