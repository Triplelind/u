/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;

/** A particle packet delivered on the client thread. */
public record ServerParticleEvent(ClientboundLevelParticlesPacket packet) {}
