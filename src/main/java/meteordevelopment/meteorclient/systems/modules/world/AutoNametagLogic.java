/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class AutoNametagLogic {
    private AutoNametagLogic() {}

    static boolean usable(ItemStack stack) {
        return stack.is(Items.NAME_TAG) && stack.get(DataComponents.CUSTOM_NAME) != null;
    }

    static boolean shouldRename(Component current, Component desired, boolean allowRename) {
        return desired != null && (current == null || (allowRename && !current.equals(desired)));
    }
}
