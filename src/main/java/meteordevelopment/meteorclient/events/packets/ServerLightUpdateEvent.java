/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;

/** A light update received on the client thread, before vanilla queues it. */
public record ServerLightUpdateEvent(ClientboundLightUpdatePacket packet) {}
