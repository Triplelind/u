/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class AutoNametagLogicTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // A standalone fixture lacks the loaded world's bound default components.
        Items.NAME_TAG.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        Items.PAPER.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        ItemStack tag = new ItemStack(Items.NAME_TAG);
        check(!AutoNametagLogic.usable(tag), "unnamed tags cannot rename mobs");
        tag.set(DataComponents.ITEM_NAME, Component.literal("Display only"));
        check(!AutoNametagLogic.usable(tag), "item name alone is not the custom name component");
        Component buddy = Component.literal("Buddy");
        tag.set(DataComponents.CUSTOM_NAME, buddy);
        check(AutoNametagLogic.usable(tag), "named tag should be usable");
        ItemStack other = new ItemStack(Items.PAPER);
        other.set(DataComponents.CUSTOM_NAME, buddy);
        check(!AutoNametagLogic.usable(other), "named non-tag is not usable");
        check(AutoNametagLogic.shouldRename(null, buddy, false), "unnamed target");
        check(!AutoNametagLogic.shouldRename(Component.literal("Old"), buddy, false), "rename disabled");
        check(AutoNametagLogic.shouldRename(Component.literal("Old"), buddy, true), "rename enabled");
        check(!AutoNametagLogic.shouldRename(Component.literal("Buddy"), buddy, true), "identical names");
        check(!AutoNametagLogic.shouldRename(null, null, true), "missing tag name");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
