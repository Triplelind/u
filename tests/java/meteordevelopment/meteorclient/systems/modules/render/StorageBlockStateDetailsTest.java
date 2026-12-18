/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.HopperBlock;

public final class StorageBlockStateDetailsTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var shelf = Blocks.CHISELED_BOOKSHELF.defaultBlockState();
        check(StorageBlockStateDetails.describe(shelf).equals("State: 0/6 book slots occupied"), "empty bookshelf slots");
        shelf = shelf.setValue(ChiseledBookShelfBlock.SLOT_0_OCCUPIED, true)
            .setValue(ChiseledBookShelfBlock.SLOT_5_OCCUPIED, true);
        check(StorageBlockStateDetails.describe(shelf).equals("State: 2/6 book slots occupied"), "bookshelf slot count");
        var stand = Blocks.BREWING_STAND.defaultBlockState().setValue(BrewingStandBlock.HAS_BOTTLE[1], true);
        check(StorageBlockStateDetails.describe(stand).equals("State: 1/3 bottle slots occupied"), "brewing bottle count");
        check(StorageBlockStateDetails.describe(Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.LIT, true)).equals("State: lit"), "lit furnace");
        check(StorageBlockStateDetails.describe(Blocks.SMOKER.defaultBlockState().setValue(AbstractFurnaceBlock.LIT, false)).equals("State: unlit"), "unlit smoker");
        check(StorageBlockStateDetails.describe(Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false)).equals("State: unlit"), "unlit campfire");
        check(StorageBlockStateDetails.describe(Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.OPEN, true)).equals("State: open"), "open barrel");
        check(StorageBlockStateDetails.describe(Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.ENABLED, false)).equals("State: disabled"), "disabled hopper");
        check(!StorageBlockStateDetails.supports(Blocks.CHEST.defaultBlockState()), "chest contents are not inferred");
        check(StorageBlockStateDetails.describe(Blocks.CHEST.defaultBlockState()) == null, "unknown storage has no invented state");
        check(StorageBlockStateDetails.combine("State: lit", "Received: Beef").equals("State: lit · Received: Beef"), "state and received items are shown together");
        check(StorageBlockStateDetails.combine("State: lit", null).equals("State: lit"), "missing item data is not described as empty");
        check(StorageBlockStateDetails.combine(null, "Received: Beef").equals("Received: Beef"), "items can be shown without state details");
        check(StorageBlockStateDetails.combine(null, null) == null, "missing details remain unknown");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
