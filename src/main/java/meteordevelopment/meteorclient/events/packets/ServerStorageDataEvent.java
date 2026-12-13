/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;

/** A server block-entity data packet observed on the client thread. */
public record ServerStorageDataEvent(ClientboundBlockEntityDataPacket packet) {}
