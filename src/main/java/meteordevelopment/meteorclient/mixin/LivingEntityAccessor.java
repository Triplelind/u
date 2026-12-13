/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.core.Holder;
import java.util.List;
import net.minecraft.network.syncher.EntityDataAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    @Accessor("DATA_LIVING_ENTITY_FLAGS")
    static EntityDataAccessor<Byte> meteor$getLivingFlags() {
        throw new AssertionError();
    }

    @Invoker("jumpInLiquid")
    void meteor$swimUpwards(List<Holder<Fluid>> fluid);

    @Accessor("jumping")
    boolean meteor$isJumping();

    @Accessor("noJumpDelay")
    int meteor$getJumpCooldown();

    @Accessor("noJumpDelay")
    void meteor$setJumpCooldown(int cooldown);
}
