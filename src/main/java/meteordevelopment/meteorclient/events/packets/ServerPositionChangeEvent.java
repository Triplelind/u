/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

/** Displacement actually applied by a server player-position packet on the client thread. */
public record ServerPositionChangeEvent(double dx, double dy, double dz) {}
