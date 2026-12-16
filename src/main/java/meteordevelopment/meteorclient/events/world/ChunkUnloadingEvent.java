/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.events.world;

import net.minecraft.world.level.chunk.LevelChunk;

/** The server asked the client to forget this currently loaded chunk. Fired on the client thread. */
public record ChunkUnloadingEvent(LevelChunk chunk) {}
