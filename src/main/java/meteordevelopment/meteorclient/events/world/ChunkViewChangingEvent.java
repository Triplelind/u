/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.events.world;

/** The client cache is about to change its view. Fired on the client thread. */
public record ChunkViewChangingEvent(int centerX, int centerZ, int radius) {}
