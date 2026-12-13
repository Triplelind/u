/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

final class ESPDistance {
    private ESPDistance() {}

    static double fadeAlpha(double distanceSquared, double fadeDistance) {
        if (fadeDistance <= 0 || distanceSquared >= fadeDistance * fadeDistance) return 1;

        double alpha = Math.sqrt(distanceSquared) / fadeDistance;
        return alpha <= 0.075 ? 0 : alpha;
    }
}
