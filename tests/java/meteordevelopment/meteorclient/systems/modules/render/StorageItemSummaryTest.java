package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.List;

public final class StorageItemSummaryTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Items.PAPER.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        Items.SHULKER_BOX.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
        ItemStack diamond = named("Diamond", 12);
        ItemStack book = named("Book\n and quill", 1);
        ItemStack gold = named("Gold", 4);
        ItemStack extra = named("Extra", 3);
        check(StorageItemSummary.shelf(List.of(ItemStack.EMPTY, diamond, book, gold))
            .equals("Received: Diamond ×12, Book and quill, Gold ×4"), "shelf shows tracked items and counts");
        check(StorageItemSummary.items(List.of(ItemStack.EMPTY, diamond)).equals("Received: Diamond ×12"),
            "campfire items use the same bounded summary");
        check(StorageItemSummary.shelf(List.of(ItemStack.EMPTY)) == null, "empty shelf is not described as confirmed empty");
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        check(StorageItemSummary.container(shulker) == null, "missing component is unknown");
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(diamond, book, gold, extra)));
        check(StorageItemSummary.container(shulker).equals("Received: Diamond ×12, Book and quill, Gold ×4 +1 more stack"),
            "container detail is bounded and counts extra received stacks");
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        check(StorageItemSummary.container(shulker) == null, "empty component adds no unsupported claim");
        check(StorageItemSummary.shelf(List.of(named("😀".repeat(33), 1))).equals("Received: " + "😀".repeat(32) + "…"),
            "long names are shortened without splitting Unicode");
    }

    private static ItemStack named(String name, int count) {
        ItemStack stack = new ItemStack(Items.PAPER, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
