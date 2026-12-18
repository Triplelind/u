/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.vehicle.boat.AbstractChestBoat;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecartContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Storage data carried by tracked entities, rather than by block entities. */
final class StorageEntityData {
    enum Kind { CHEST_VEHICLE, HOPPER_VEHICLE, SHULKER_ITEM, FILLED_SHULKER_ITEM }

    static Kind classify(Entity entity, boolean vehicles, boolean shulkerItems) {
        if (vehicles) {
            if (entity instanceof AbstractChestBoat) return Kind.CHEST_VEHICLE;
            if (entity instanceof MinecartHopper) return Kind.HOPPER_VEHICLE;
            if (entity instanceof AbstractMinecartContainer) return Kind.CHEST_VEHICLE;
        }
        if (!shulkerItems) return null;

        ItemStack stack = displayedItem(entity);

        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem item) || !(item.getBlock() instanceof ShulkerBoxBlock)) return null;
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        return contents != null && contents.nonEmptyItems().iterator().hasNext() ? Kind.FILLED_SHULKER_ITEM : Kind.SHULKER_ITEM;
    }

    static ItemStack displayedItem(Entity entity) {
        if (entity instanceof ItemEntity item) return item.getItem();
        if (entity instanceof ItemFrame frame) return frame.getItem();
        if (entity instanceof Display.ItemDisplay display) return display.getItemStack();
        return ItemStack.EMPTY;
    }

    static AABB displayBounds(Display.BlockDisplay display, float tickDelta, float cameraYaw, float cameraPitch) {
        Display.RenderState state = display.renderState();
        if (state == null) return null;

        float yaw = switch (state.billboardConstraints()) {
            case FIXED, HORIZONTAL -> display.getYRot(tickDelta);
            case VERTICAL, CENTER -> cameraYaw - 180;
        };
        float pitch = switch (state.billboardConstraints()) {
            case FIXED, VERTICAL -> display.getXRot(tickDelta);
            case HORIZONTAL, CENTER -> -cameraPitch;
        };

        // The entity's culling box is unrelated to the visible model's transformation.
        float progress = display.calculateInterpolationProgress(tickDelta);
        Matrix4f matrix = new Matrix4f()
            .rotation(new Quaternionf().rotationYXZ((float) Math.toRadians(-yaw), (float) Math.toRadians(pitch), 0))
            .mul(state.transformation().get(progress).getMatrix());
        Vector3f min = new Vector3f();
        Vector3f max = new Vector3f();
        matrix.transformAab(0, 0, 0, 1, 1, 1, min, max);
        if (!min.isFinite() || !max.isFinite()) return null;

        Vec3 position = display.getPosition(tickDelta);
        return new AABB(min.x, min.y, min.z, max.x, max.y, max.z).move(position);
    }
}
