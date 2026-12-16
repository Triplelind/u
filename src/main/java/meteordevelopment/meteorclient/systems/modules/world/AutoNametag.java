/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IMultiPlayerGameMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.entity.TargetUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;

import java.util.Iterator;
import java.util.Objects;
import java.util.Set;

public class AutoNametag extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Which entities to nametag.")
        .build()
    );

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range")
        .description("The maximum range an entity can be to be nametagged.")
        .defaultValue(5)
        .min(0)
        .sliderMax(6)
        .build()
    );

    private final Setting<SortPriority> priority = sgGeneral.add(new EnumSetting.Builder<SortPriority>()
        .name("priority")
        .description("Priority sort")
        .defaultValue(SortPriority.LowestDistance)
        .build()
    );

    private final Setting<Boolean> renametag = sgGeneral.add(new BoolSetting.Builder()
        .name("renametag")
        .description("Allows already nametagged entities to be renamed.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Automatically faces towards the mob being nametagged.")
        .defaultValue(true)
        .build()
    );

    private final Object2IntMap<Entity> entityCooldowns = new Object2IntOpenHashMap<>();

    public AutoNametag() {
        super(Categories.World, "auto-nametag", "Automatically uses nametags on entities without a nametag. WILL nametag ALL entities in the specified distance.");
    }

    @Override
    public void onDeactivate() {
        entityCooldowns.clear();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        entityCooldowns.clear();
    }

    @EventHandler
    private void onTickPre(TickEvent.Pre event) {
        // Find nametag in hotbar
        FindItemResult findNametag = InvUtils.findInHotbar(AutoNametagLogic::usable);

        if (!findNametag.found()) {
            error("No named name tag in hotbar or offhand.");
            toggle();
            return;
        }

        boolean offHand = findNametag.isOffhand();
        int slot = findNametag.slot();
        ItemStack stack = offHand ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
        Component name = stack.get(DataComponents.CUSTOM_NAME);
        Entity target = TargetUtils.get(entity -> validTarget(entity, name), priority.get());
        if (target == null) return;

        if (rotate.get()) Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target), -100, () -> interact(target, slot, offHand, name));
        else interact(target, slot, offHand, name);
    }

    @EventHandler
    private void onTickPost(TickEvent.Post event) {
        for (Iterator<Entity> it = entityCooldowns.keySet().iterator(); it.hasNext(); ) {
            Entity entity = it.next();
            int cooldown = entityCooldowns.getInt(entity) - 1;

            if (cooldown <= 0) it.remove();
            else entityCooldowns.put(entity, cooldown);
        }
    }

    private boolean validTarget(Entity entity, Component name) {
        return entity instanceof LivingEntity && entity.isAlive() && entity.level() == mc.level
            && entity.getType().canSerialize() && PlayerUtils.isWithin(entity, range.get())
            && entities.get().contains(entity.getType()) && entityCooldowns.getInt(entity) <= 0
            && AutoNametagLogic.shouldRename(entity.getCustomName(), name, renametag.get());
    }

    private void interact(Entity target, int slot, boolean offHand, Component name) {
        if (!isActive() || mc.player == null || mc.level == null || mc.gameMode == null || !validTarget(target, name)) return;
        ItemStack stack = offHand ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
        if (!AutoNametagLogic.usable(stack) || !Objects.equals(stack.get(DataComponents.CUSTOM_NAME), name)) return;

        InteractionHand hand = offHand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var player = mc.player;
        var gameMode = mc.gameMode;
        int previousSlot = player.getInventory().getSelectedSlot();
        boolean switched = !offHand && previousSlot != slot;
        if (switched) {
            player.getInventory().setSelectedSlot(slot);
            ((IMultiPlayerGameMode) gameMode).meteor$syncSelected();
        }
        try {
            EntityHitResult location = new EntityHitResult(target, target.getBoundingBox().getCenter());
            gameMode.interact(player, target, location, hand);
            entityCooldowns.put(target, 20);
        } finally {
            if (switched && mc.player == player && mc.gameMode == gameMode && player.getInventory().getSelectedSlot() == slot) {
                player.getInventory().setSelectedSlot(previousSlot);
                ((IMultiPlayerGameMode) gameMode).meteor$syncSelected();
            }
        }
    }
}
