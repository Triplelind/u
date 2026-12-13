/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;

/** A single or batched server block update, before vanilla applies it on the client thread. */
public record ServerBlockChangesEvent(Packet<ClientGamePacketListener> packet) {}
