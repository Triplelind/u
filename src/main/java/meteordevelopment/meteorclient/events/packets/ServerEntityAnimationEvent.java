/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;

/** A server entity animation packet delivered on the client thread. */
public record ServerEntityAnimationEvent(ClientboundSwingAnimationPacket packet) {}
