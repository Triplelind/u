/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;

/** An activity packet on the client thread, before vanilla applies it. */
public record ServerEntityActivityEvent(Packet<ClientGamePacketListener> packet) {}
