/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;

/** A world event packet delivered on the client thread. */
public record ServerWorldEvent(ClientboundLevelEventPacket packet) {}
