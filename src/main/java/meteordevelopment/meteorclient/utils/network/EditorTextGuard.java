/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.network;

import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.NbtContents;
import net.minecraft.network.chat.contents.SelectorContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.SignText;

import java.util.ArrayDeque;
import java.util.Deque;

public final class EditorTextGuard {
    private EditorTextGuard() {}

    // Walk the data structure without asking Minecraft to resolve or visit its text.
    public static boolean hasLocalText(Component component) {
        if (component == null) return false;
        Deque<Component> pending = new ArrayDeque<>();
        pending.push(component);

        while (!pending.isEmpty()) {
            Component current = pending.pop();
            switch (current.getContents()) {
                case TranslatableContents _, KeybindContents _ -> { return true; }
                case NbtContents nbt -> nbt.separator().ifPresent(pending::push);
                case SelectorContents selector -> selector.separator().ifPresent(pending::push);
                default -> {}
            }
            pending.addAll(current.getSiblings());
        }
        return false;
    }

    public static boolean unsafeSign(SignText text) {
        return text.getMessages(false).stream().anyMatch(EditorTextGuard::hasLocalText)
            || text.getMessages(true).stream().anyMatch(EditorTextGuard::hasLocalText);
    }

    public static boolean unsafeAnvilInput(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        if (customName != null) return hasLocalText(customName);

        // An ordinary item's built-in translated name is safe and must stay editable.
        return stack.hasNonDefault(DataComponents.ITEM_NAME) && hasLocalText(stack.get(DataComponents.ITEM_NAME));
    }

    public static void blocked(String editor) {
        MeteorClient.LOG.debug("Blocked unsafe server-supplied {} editor text", editor);
    }
}
