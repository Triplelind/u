/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.events.packets;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.InteractionHand;

/** Changes observed while applying a server tracker update on the client thread. */
public record ServerEntityStateEvent(LivingEntity entity, int received, int previous, int current) {
    public static final int USING_ITEM = 1;
    public static final int GLIDING = 1 << 1;
    public static final int SWIMMING = 1 << 2;
    public static final int INVISIBLE = 1 << 3;
    public static final int OFF_HAND = 1 << 4;
    public static final int ITEM_USE = USING_ITEM | OFF_HAND;
    public static final int MOVEMENT_AND_VISIBILITY = GLIDING | SWIMMING | INVISIBLE;

    public static int snapshot(LivingEntity entity) {
        int state = 0;
        if (entity.isUsingItem()) {
            state |= USING_ITEM;
            if (entity.getUsedItemHand() == InteractionHand.OFF_HAND) state |= OFF_HAND;
        }
        if (entity.isFallFlying()) state |= GLIDING;
        if (entity.isSwimming()) state |= SWIMMING;
        if (entity.isInvisible()) state |= INVISIBLE;
        return state;
    }
}
