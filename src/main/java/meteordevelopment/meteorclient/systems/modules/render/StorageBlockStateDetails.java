/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Describes visible block-state data without inferring inventory contents. */
final class StorageBlockStateDetails {
    private StorageBlockStateDetails() {}

    static boolean supports(BlockState state) {
        var block = state.getBlock();
        return block instanceof ChiseledBookShelfBlock || block instanceof BrewingStandBlock
            || block instanceof AbstractFurnaceBlock || block instanceof CampfireBlock
            || block instanceof BarrelBlock || block instanceof HopperBlock;
    }

    static String describe(BlockState state) {
        var block = state.getBlock();
        if (block instanceof ChiseledBookShelfBlock) {
            int occupied = 0;
            for (BooleanProperty slot : ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES) {
                if (!state.hasProperty(slot)) return null;
                if (state.getValue(slot)) occupied++;
            }
            return "State: " + occupied + "/6 book slots occupied";
        }
        if (block instanceof BrewingStandBlock) {
            int occupied = 0;
            for (BooleanProperty slot : BrewingStandBlock.HAS_BOTTLE) {
                if (!state.hasProperty(slot)) return null;
                if (state.getValue(slot)) occupied++;
            }
            return "State: " + occupied + "/3 bottle slots occupied";
        }
        if (block instanceof AbstractFurnaceBlock) return booleanState(state, AbstractFurnaceBlock.LIT, "lit", "unlit");
        if (block instanceof CampfireBlock) return booleanState(state, CampfireBlock.LIT, "lit", "unlit");
        if (block instanceof BarrelBlock) return booleanState(state, BarrelBlock.OPEN, "open", "closed");
        if (block instanceof HopperBlock) return booleanState(state, HopperBlock.ENABLED, "enabled", "disabled");
        return null;
    }

    static String combine(String state, String items) {
        if (state == null) return items;
        return items == null ? state : state + " · " + items;
    }

    private static String booleanState(BlockState state, BooleanProperty property, String whenTrue, String whenFalse) {
        return state.hasProperty(property) ? "State: " + (state.getValue(property) ? whenTrue : whenFalse) : null;
    }
}
