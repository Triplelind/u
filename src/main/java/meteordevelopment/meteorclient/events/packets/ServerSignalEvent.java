/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.sounds.SoundEvent;
import org.jetbrains.annotations.Nullable;

/** A server-reported event position, delivered on the client thread. */
public record ServerSignalEvent(Type type, double x, double y, double z, @Nullable SoundEvent sound) {
    public enum Type {
        Sound,
        EntitySound,
        Explosion
    }
}
