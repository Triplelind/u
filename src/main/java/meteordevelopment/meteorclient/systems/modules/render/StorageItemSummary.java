/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** Summarizes only items present in client-tracked block entity or item-component data. */
final class StorageItemSummary {
    private static final int MAX_STACKS = 3;
    private static final int MAX_NAME_CODE_POINTS = 32;

    private final StringBuilder text = new StringBuilder();
    private int stacks;

    static String shelf(Iterable<ItemStack> items) {
        return items(items);
    }

    static String items(Iterable<ItemStack> items) {
        StorageItemSummary summary = new StorageItemSummary();
        for (ItemStack item : items) {
            if (!item.isEmpty()) {
                if (summary.stacks < MAX_STACKS) summary.add(item.getHoverName().getString(), item.getCount());
                else summary.stacks++;
            }
        }
        return summary.finish();
    }

    static String container(ItemStack item) {
        if (item == null || item.isEmpty()) return null;
        ItemContainerContents contents = item.get(DataComponents.CONTAINER);
        if (contents == null) return null;
        StorageItemSummary summary = new StorageItemSummary();
        for (var stack : contents.nonEmptyItems()) {
            if (summary.stacks < MAX_STACKS) {
                // A component may contain an overstacked template; one item is enough to read its name.
                ItemStack named = stack.withCount(1).create();
                summary.add(named.isEmpty() ? "Item" : named.getHoverName().getString(), stack.count());
            } else summary.stacks++;
        }
        return summary.finish();
    }

    private void add(String name, int count) {
        if (stacks++ > 0) text.append(", ");
        text.append(cleanName(name));
        if (count > 1) text.append(" ×").append(count);
    }

    private String finish() {
        if (stacks == 0) return null;
        if (stacks > MAX_STACKS) {
            int extra = stacks - MAX_STACKS;
            text.append(" +").append(extra).append(extra == 1 ? " more stack" : " more stacks");
        }
        return "Received: " + text;
    }

    private static String cleanName(String name) {
        StringBuilder clean = new StringBuilder();
        int count = 0;
        boolean pendingSpace = false;
        for (int offset = 0; offset < name.length();) {
            int codePoint = name.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint) || Character.isISOControl(codePoint)) {
                pendingSpace = clean.length() > 0;
                continue;
            }
            if (count == MAX_NAME_CODE_POINTS) {
                clean.append('…');
                break;
            }
            if (pendingSpace) clean.append(' ');
            pendingSpace = false;
            clean.appendCodePoint(codePoint);
            count++;
        }
        return clean.isEmpty() ? "Item" : clean.toString();
    }
}
