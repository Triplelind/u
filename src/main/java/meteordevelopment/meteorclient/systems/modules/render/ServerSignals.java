/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.entity.EntityRemovedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.ServerBlockActionEvent;
import meteordevelopment.meteorclient.events.packets.ServerBlockChangesEvent;
import meteordevelopment.meteorclient.events.packets.ServerEntityActivityEvent;
import meteordevelopment.meteorclient.events.packets.ServerEntityAnimationEvent;
import meteordevelopment.meteorclient.events.packets.ServerEntityDamageEvent;
import meteordevelopment.meteorclient.events.packets.ServerEntityStateEvent;
import meteordevelopment.meteorclient.events.packets.ServerLocatorChangedEvent;
import meteordevelopment.meteorclient.events.packets.ServerLightUpdateEvent;
import meteordevelopment.meteorclient.events.packets.ServerParticleEvent;
import meteordevelopment.meteorclient.events.packets.ServerSignalEvent;
import meteordevelopment.meteorclient.events.packets.ServerWorldEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.BlockPos;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.WeakHashMap;

public class ServerSignals extends Module {
    private static final Color BACKGROUND = new Color(0, 0, 0, 150);
    private static final long BREAK_UPDATE_WINDOW = 1_000_000_000L;
    private static final int LIGHT_SECTIONS_PER_TICK = 128;
    private final ServerLocatorView locatorView = new ServerLocatorView();
    private final List<LabelBounds> drawnLabels = new ArrayList<>();
    private final Map<GearSlot, Long> breaks = new HashMap<>();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgActivity = settings.createGroup("Entity Activity");
    private final SettingGroup sgBlockChanges = settings.createGroup("Block Changes");
    private final SettingGroup sgLightReports = settings.createGroup("Light Reports");
    private final Map<Entity, TrackedState> reportedEntityStates = new WeakHashMap<>();
    private final Set<Entity> newEntities = new HashSet<>();
    private final ServerSignalBuffer entityStateBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer pickupBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer equipmentBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer relationshipBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer blockChangeBuffer = ServerSignalBuffer.latestPerPosition(64);
    private final ServerSignalBuffer unloadedBlockBuffer = ServerSignalBuffer.latestPerPosition(64);
    private final ServerSignalBuffer unloadedLightBuffer = ServerSignalBuffer.latestPerPosition(64);
    private final ServerSignalBuffer projectileBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer blockActionBuffer = ServerSignalBuffer.latestPerPosition(64);
    private final ServerSignalBuffer damageBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer damageSourceBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer swingBuffer = new ServerSignalBuffer(64);

    private final Setting<Boolean> sounds = sgGeneral.add(new BoolSetting.Builder()
        .name("sounds")
        .description("Show positions of sounds reported by the server.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<SoundEvent>> soundFilter = sgGeneral.add(new SoundEventListSetting.Builder()
        .name("sound-filter")
        .description("Sounds to show. Leave empty to show all server sounds.")
        .visible(sounds::get)
        .build()
    );

    private final Setting<Boolean> explosions = sgGeneral.add(new BoolSetting.Builder()
        .name("explosions")
        .description("Show centers of explosions reported by the server.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> particles = sgGeneral.add(new BoolSetting.Builder()
        .name("particles")
        .description("Show origins of particle packets reported by the server.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<String>> particleFilter = sgGeneral.add(new StringListSetting.Builder()
        .name("particle-filter")
        .description("Particle IDs to show. Leave empty to show all server particles.")
        .visible(particles::get)
        .build()
    );

    private final Setting<Boolean> worldEvents = sgGeneral.add(new BoolSetting.Builder()
        .name("world-events")
        .description("Show block positions of world events reported by the server.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<String>> worldEventFilter = sgGeneral.add(new StringListSetting.Builder()
        .name("world-event-filter")
        .description("Numeric world event IDs to show. Leave empty to show all world events.")
        .visible(worldEvents::get)
        .build()
    );

    private final Setting<Boolean> blockActions = sgGeneral.add(new BoolSetting.Builder()
        .name("block-actions")
        .description("Show recent server block actions, such as chest lid changes and piston movement.")
        .defaultValue(false)
        .onChanged(enabled -> {
            if (!enabled) blockActionBuffer.clear();
        })
        .build()
    );

    private final Setting<List<Block>> blockActionFilter = sgGeneral.add(new BlockListSetting.Builder()
        .name("block-action-filter")
        .description("Blocks to show for block actions. Leave empty to show all block actions.")
        .visible(blockActions::get)
        .onChanged(blocks -> blockActionBuffer.clear())
        .build()
    );

    private final Setting<Boolean> blockChanges = sgBlockChanges.add(new BoolSetting.Builder()
        .name("block-changes")
        .description("Show block updates reported by the server, including batched updates.")
        .defaultValue(false)
        .onChanged(enabled -> {
            if (!enabled) {
                blockChangeBuffer.clear();
                unloadedBlockBuffer.clear();
            }
        })
        .build()
    );

    private final Setting<Boolean> unloadedBlockReports = sgBlockChanges.add(new BoolSetting.Builder()
        .name("unloaded-block-reports")
        .description("Show server-reported states outside loaded chunks. These reports do not confirm current blocks.")
        .defaultValue(true)
        .visible(blockChanges::get)
        .onChanged(enabled -> unloadedBlockBuffer.clear())
        .build()
    );

    private final Setting<Boolean> unloadedLightReports = sgLightReports.add(new BoolSetting.Builder()
        .name("unloaded-light-reports")
        .description("Sample received block light in unloaded chunks. Natural sources such as lava can also light a section.")
        .defaultValue(false)
        .onChanged(enabled -> unloadedLightBuffer.clear())
        .build()
    );

    private final Setting<List<Block>> blockChangeFilter = sgBlockChanges.add(new BlockListSetting.Builder()
        .name("block-change-filter")
        .description("Show changes where either state matches. For unloaded chunks only the reported block is known. Leave empty to show all.")
        .visible(blockChanges::get)
        .onChanged(blocks -> { blockChangeBuffer.clear(); unloadedBlockBuffer.clear(); })
        .build()
    );

    private final Setting<Boolean> stateChanges = sgBlockChanges.add(new BoolSetting.Builder()
        .name("block-state-changes")
        .description("Include changes to the same block, such as a lever switching on.")
        .defaultValue(true)
        .visible(blockChanges::get)
        .onChanged(enabled -> blockChangeBuffer.clear())
        .build()
    );

    private final Setting<Boolean> damageEvents = sgGeneral.add(new BoolSetting.Builder()
        .name("damage-events")
        .description("Show damaged tracked entities and available damage sources reported by the server.")
        .defaultValue(true)
        .onChanged(enabled -> {
            if (!enabled) {
                damageBuffer.clear();
                damageSourceBuffer.clear();
            }
        })
        .build()
    );

    private final Setting<List<String>> damageFilter = sgGeneral.add(new StringListSetting.Builder()
        .name("damage-filter")
        .description("Damage type IDs to show. Leave empty to show all damage types.")
        .visible(damageEvents::get)
        .onChanged(types -> {
            damageBuffer.clear();
            damageSourceBuffer.clear();
        })
        .build()
    );

    private final Setting<Boolean> handSwings = sgGeneral.add(new BoolSetting.Builder()
        .name("hand-swings")
        .description("Show server-reported hand swings at tracked entity positions.")
        .defaultValue(true)
        .onChanged(enabled -> {
            if (!enabled) swingBuffer.clear();
        })
        .build()
    );

    private final Setting<Boolean> locator = sgGeneral.add(new BoolSetting.Builder()
        .name("locator")
        .description("Show active locator positions, chunk outlines or bearings at the precision sent by the server.")
        .defaultValue(false)
        .onChanged(enabled -> locatorView.clear())
        .build()
    );

    private final Setting<Boolean> pickups = activitySetting("pickups", "Mark items picked up by other tracked entities.", pickupBuffer);
    private final Setting<Boolean> equipment = activitySetting("equipment", "Mark changes in equipped item types and equipment breaks.", equipmentBuffer);
    private final Setting<Boolean> mountsAndLeashes = activitySetting("mounts-and-leashes", "Mark changes in riders and leash holders.", relationshipBuffer);

    private final Setting<Boolean> projectiles = activitySetting("projectiles", "Mark where projectiles enter client tracking and show the owner when known.", projectileBuffer);

    private final Setting<List<String>> projectileFilter = sgActivity.add(new StringListSetting.Builder()
        .name("projectile-filter")
        .description("Projectile type IDs to show. Leave empty to show all projectiles.")
        .visible(projectiles::get)
        .onChanged(types -> projectileBuffer.clear())
        .build()
    );

    private final Setting<Boolean> entityStateChanges = activitySetting("tracked-state-changes",
        "Show when other tracked living entities start or stop using an item, gliding, swimming, or being invisible.", entityStateBuffer);

    private Setting<Boolean> activitySetting(String name, String description, ServerSignalBuffer target) {
        return sgActivity.add(new BoolSetting.Builder()
            .name(name)
            .description(description)
            .defaultValue(false)
            .onChanged(enabled -> {
                if (enabled) return;
                target.clear();
                if (target == equipmentBuffer) breaks.clear();
                if (target == entityStateBuffer) reportedEntityStates.clear();
            })
            .build()
        );
    }

    private final Setting<Double> lifetime = sgGeneral.add(new DoubleSetting.Builder()
        .name("lifetime")
        .description("How long event positions remain visible in seconds.")
        .defaultValue(3)
        .min(0.1)
        .sliderMax(30)
        .build()
    );

    private final Setting<Boolean> tracers = sgGeneral.add(new BoolSetting.Builder()
        .name("tracers")
        .description("Draw lines to reported positions.")
        .defaultValue(false)
        .build()
    );

    private final Setting<SettingColor> color = sgGeneral.add(new ColorSetting.Builder()
        .name("color")
        .description("Color of event markers and labels.")
        .defaultValue(new SettingColor(255, 200, 60, 255))
        .build()
    );

    private final ServerSignalBuffer buffer = new ServerSignalBuffer();
    private final ServerSignalBuffer particleBuffer = new ServerSignalBuffer(64);
    private final ServerSignalBuffer worldEventBuffer = new ServerSignalBuffer(64);
    private final List<ServerSignalBuffer> buffers = List.of(buffer, particleBuffer, worldEventBuffer, blockActionBuffer, damageBuffer, damageSourceBuffer, swingBuffer, pickupBuffer, equipmentBuffer, relationshipBuffer, blockChangeBuffer, unloadedBlockBuffer, unloadedLightBuffer, projectileBuffer, entityStateBuffer);
    private final Vector3d pos = new Vector3d();
    private final Color sideColor = new Color();
    private ClientLevel world;
    private int lightSectionsRemaining = LIGHT_SECTIONS_PER_TICK;

    public ServerSignals() {
        super(Categories.Render, "server-signals", "Marks recent activity reported by the server.");
    }

    @Override
    public void onDeactivate() {
        clearSignals();
        world = null;
    }

    private void clearSignals() {
        buffers.forEach(ServerSignalBuffer::clear);
        newEntities.clear();
        reportedEntityStates.clear();
        breaks.clear();
        locatorView.clear();
        lightSectionsRemaining = LIGHT_SECTIONS_PER_TICK;
    }

    private void syncWorld() {
        if (world != mc.level) {
            clearSignals();
            world = mc.level;
        }
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        clearSignals();
        world = null;
    }

    @EventHandler
    private void onSignal(ServerSignalEvent event) {
        syncWorld();
        if (world == null) return;

        String label;
        if (event.type() == ServerSignalEvent.Type.Sound || event.type() == ServerSignalEvent.Type.EntitySound) {
            SoundEvent sound = event.sound();
            if (!sounds.get() || sound == null || (!soundFilter.get().isEmpty() && !soundFilter.get().contains(sound))) return;
            label = (event.type() == ServerSignalEvent.Type.EntitySound ? "Entity sound (tracked position): " : "Sound: ") + sound.location();
        } else {
            if (!explosions.get()) return;
            label = "Explosion";
        }

        addSignal(buffer, label, event.x(), event.y(), event.z());
    }

    @EventHandler
    private void onParticle(ServerParticleEvent event) {
        syncWorld();
        if (world == null || !particles.get()) return;

        ClientboundLevelParticlesPacket packet = event.packet();
        String id = String.valueOf(BuiltInRegistries.PARTICLE_TYPE.getKey(packet.particle().getType()));
        if (!ServerSignalFilter.matches(particleFilter.get(), id, true)) return;
        addSignal(particleBuffer, "Particle origin: " + id, packet.x(), packet.y(), packet.z());
    }

    @EventHandler
    private void onWorldEvent(ServerWorldEvent event) {
        syncWorld();
        if (world == null || !worldEvents.get()) return;

        ClientboundLevelEventPacket packet = event.packet();
        String id = Integer.toString(packet.getType());
        if (!ServerSignalFilter.matches(worldEventFilter.get(), id, false)) return;
        BlockPos block = packet.getPos();
        String label = (packet.isGlobalEvent() ? "Global world event: " : "Level event: ") + id + " (data " + packet.getData() + ")";
        addSignal(worldEventBuffer, label, block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5);
    }

    @EventHandler
    private void onBlockAction(ServerBlockActionEvent event) {
        if (!blockActions.get()) return;
        syncWorld();
        if (world == null) return;

        ClientboundBlockEventPacket packet = event.packet();
        Block block = packet.getBlock();
        List<Block> filter = blockActionFilter.get();
        if (!filter.isEmpty() && !filter.contains(block)) return;

        String id = BuiltInRegistries.BLOCK.getKey(block).toString();
        int type = packet.getB0();
        int data = packet.getB1();
        String label = "Block action: " + id + " (type " + type + ", data " + data + ")";

        // Block action types are interpreted by each block, rather than being global event IDs.
        if (type == 1 && (block instanceof ChestBlock || block instanceof EnderChestBlock || block instanceof ShulkerBoxBlock)) {
            label = (data > 0 ? "Lid open: " : "Lid closed: ") + id;
        } else if (block instanceof PistonBaseBlock) {
            if (type == 0) label = "Piston extended: " + id;
            else if (type == 1 || type == 2) label = "Piston retracted: " + id;
        }

        BlockPos pos = packet.getPos();
        addSignal(blockActionBuffer, label, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    public boolean wantsUnloadedLightReports() {
        return isActive() && unloadedLightReports.get();
    }

    @EventHandler
    private void onLightUpdate(ServerLightUpdateEvent event) {
        if (!unloadedLightReports.get()) return;
        syncWorld();
        if (world == null || lightSectionsRemaining <= 0) return;
        ClientboundLightUpdatePacket packet = event.packet();
        if (world.getChunkSource().hasChunk(packet.x(), packet.z())) return;

        LevelLightEngine engine = world.getChunkSource().getLightEngine();
        var data = packet.lightData();
        var decoded = UnloadedLightReports.decode(data.blockYMask(), data.emptyBlockYMask(), data.blockUpdates(),
            engine.getMinLightSection(), engine.getLightSectionCount(), lightSectionsRemaining);
        lightSectionsRemaining -= decoded.sectionsUsed();
        double x = (double) packet.x() * 16 + 8, z = (double) packet.z() * 16 + 8;
        for (var section : decoded.sections()) {
            double y = (double) section.y() * 16 + 8;
            if (section.litCells() == 0) unloadedLightBuffer.removeAt(x, y, z);
            else addSignal(unloadedLightBuffer, "Block light section (max " + section.maximum() + ", " + section.litCells()
                + " lit; chunk unloaded at receipt)", x, y, z);
        }
    }

    @EventHandler
    private void onBlockChanges(ServerBlockChangesEvent event) {
        if (!blockChanges.get()) return;
        syncWorld();
        if (world == null) return;

        switch (event.packet()) {
            case ClientboundBlockUpdatePacket packet -> markBlockChange(packet.getPos(), packet.getBlockState());
            case ClientboundSectionBlocksUpdatePacket packet -> packet.runUpdates(this::markBlockChange);
            default -> {}
        }
    }

    private void markBlockChange(BlockPos pos, BlockState reported) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        if (!world.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            String label = unloadedBlockLabel(reported, blockChangeFilter.get(), unloadedBlockReports.get());
            if (label != null) {
                blockChangeBuffer.removeAt(x, y, z);
                addSignal(unloadedBlockBuffer, label, x, y, z);
            }
            return;
        }
        unloadedBlockBuffer.removeAt(x, y, z);
        BlockState previous = world.getBlockState(pos);
        if (previous == reported || (previous.isAir() && reported.isAir())) return;

        Block before = previous.getBlock();
        Block after = reported.getBlock();
        List<Block> filter = blockChangeFilter.get();
        if (!filter.isEmpty() && !filter.contains(before) && !filter.contains(after)) return;

        String label;
        if (previous.isAir()) label = "Block added: " + after.getName().getString();
        else if (reported.isAir()) label = "Block removed: " + before.getName().getString();
        else if (before != after) label = "Block replaced: " + before.getName().getString() + " → " + after.getName().getString();
        else {
            if (!stateChanges.get()) return;
            StringJoiner changes = new StringJoiner(", ");
            for (Property<?> property : reported.getProperties()) addStateDifference(property, previous, reported, changes);
            if (changes.length() == 0) return;
            label = "Block state: " + after.getName().getString() + " (" + changes + ")";
        }
        addSignal(blockChangeBuffer, label, x, y, z);
    }

    static String unloadedBlockLabel(BlockState reported, List<Block> filter, boolean enabled) {
        Block block = reported.getBlock();
        if (!enabled || (!filter.isEmpty() && !filter.contains(block))) return null;
        return "Server reported " + block.getName().getString() + " (chunk not loaded at receipt)";
    }

    private static <T extends Comparable<T>> void addStateDifference(Property<T> property, BlockState before, BlockState after, StringJoiner changes) {
        T oldValue = before.getValue(property);
        T newValue = after.getValue(property);
        if (!oldValue.equals(newValue)) changes.add(property.getName() + "=" + property.getName(oldValue) + "→" + property.getName(newValue));
    }

    @EventHandler
    private void onDamage(ServerEntityDamageEvent event) {
        if (!damageEvents.get()) return;
        syncWorld();
        if (world == null) return;

        ClientboundDamageEventPacket packet = event.packet();
        String type = packet.sourceType().unwrapKey().map(key -> key.identifier().toString()).orElse("unknown");
        if (!ServerSignalFilter.matches(damageFilter.get(), type, true)) return;

        Entity victim = world.getEntity(packet.entityId());
        Entity cause = packet.sourceCauseId() < 0 ? null : world.getEntity(packet.sourceCauseId());
        Entity direct = packet.sourceDirectId() < 0 ? null : world.getEntity(packet.sourceDirectId());
        if (victim != null) {
            String label = "Damage (tracked): " + victim.getName().getString() + " [" + type + "]";
            if (cause != null) label += " by " + cause.getName().getString();
            addEntitySignal(damageBuffer, label, victim);
        }

        packet.sourcePosition().ifPresent(source -> addSignal(damageSourceBuffer, "Damage source (reported): " + type, source.x, source.y, source.z));
        if (cause != null && cause != victim) addEntitySignal(damageSourceBuffer, "Damage cause (tracked): " + cause.getName().getString(), cause);
        if (direct != null && direct != cause && direct != victim) addEntitySignal(damageSourceBuffer, "Direct source (tracked): " + direct.getName().getString(), direct);
    }

    @EventHandler
    private void onAnimation(ServerEntityAnimationEvent event) {
        if (!handSwings.get()) return;
        ClientboundSwingAnimationPacket packet = event.packet();
        boolean mainHand = packet.hand() == InteractionHand.MAIN_HAND;
        syncWorld();
        if (world == null) return;

        Entity entity = world.getEntity(packet.entityId());
        if (entity != null) addEntitySignal(swingBuffer, (mainHand ? "Main-hand swing (tracked): " : "Off-hand swing (tracked): ") + entity.getName().getString(), entity);
    }

    @EventHandler
    private void onEntityAdded(EntityAddedEvent event) {
        syncWorld();
        if (world == null) return;
        if (equipment.get() || mountsAndLeashes.get() || entityStateChanges.get()) newEntities.add(event.entity);
        if (entityStateChanges.get() && event.entity instanceof LivingEntity living) {
            reportedEntityStates.put(living, new TrackedState(ServerEntityStateEvent.snapshot(living), null));
        }
    }

    @EventHandler
    private void onEntityRemoved(EntityRemovedEvent event) {
        reportedEntityStates.remove(event.entity);
    }

    public boolean tracksEntityStateChanges() {
        return isActive() && entityStateChanges.get();
    }

    @EventHandler
    private void onTrackedState(ServerEntityStateEvent event) {
        if (!entityStateChanges.get()) return;
        syncWorld();
        LivingEntity entity = event.entity();
        if (world == null) return;

        // A client tick can alter its local flags between server packets. Keep each reported group separate.
        TrackedState previous = reportedEntityStates.get(entity);
        int before = previous == null ? event.previous() : previous.flags();
        int after = (before & ~event.received()) | (event.current() & event.received());
        int changed = before ^ after;
        String previousItem = previous == null ? null : previous.item();
        String item = previousItem;
        if ((after & ServerEntityStateEvent.USING_ITEM) == 0) item = null;
        else if ((changed & ServerEntityStateEvent.ITEM_USE) != 0
            || (item == null && (event.received() & ServerEntityStateEvent.ITEM_USE) != 0)) {
            ItemStack held = entity.getItemInHand(handFromState(after));
            item = held.isEmpty() ? null : held.getHoverName().getString();
        }
        if (previous == null || changed != 0 || item != previousItem) {
            reportedEntityStates.put(entity, new TrackedState(after, item));
        }
        if (changed == 0 || newEntities.contains(entity)) return;

        String name = entity.getName().getString();
        if ((changed & ServerEntityStateEvent.ITEM_USE) != 0) {
            String action;
            if ((after & ServerEntityStateEvent.USING_ITEM) == 0) {
                action = " stopped using " + describeUse(previousItem, before);
            } else if ((before & ServerEntityStateEvent.USING_ITEM) != 0) {
                action = " switched to using " + describeUse(item, after);
            } else {
                action = " started using " + describeUse(item, after);
            }
            addEntitySignal(entityStateBuffer, name + action, entity);
        }
        markStateChange(entity, changed, after, ServerEntityStateEvent.GLIDING, name, " started gliding", " stopped gliding");
        markStateChange(entity, changed, after, ServerEntityStateEvent.SWIMMING, name, " started swimming", " stopped swimming");
        markStateChange(entity, changed, after, ServerEntityStateEvent.INVISIBLE, name, " became invisible", " became visible");
    }

    private static InteractionHand handFromState(int state) {
        return (state & ServerEntityStateEvent.OFF_HAND) != 0 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    private static String describeUse(String item, int state) {
        return (item == null ? "an item" : item) + (handFromState(state) == InteractionHand.OFF_HAND ? " (off hand)" : " (main hand)");
    }

    private void markStateChange(LivingEntity entity, int changed, int after, int state, String name, String started, String stopped) {
        if ((changed & state) != 0) addEntitySignal(entityStateBuffer, name + ((after & state) != 0 ? started : stopped), entity);
    }

    @EventHandler
    private void onActivity(ServerEntityActivityEvent event) {
        syncWorld();
        if (world == null) return;

        switch (event.packet()) {
            case ClientboundTakeItemEntityPacket packet when pickups.get() -> onPickup(packet);
            case ClientboundAddEntityPacket packet when projectiles.get() -> onProjectile(packet);
            case ClientboundSetEquipmentPacket packet when equipment.get() -> onEquipment(packet);
            case ClientboundEntityEventPacket packet when equipment.get() -> onEquipmentStatus(packet);
            case ClientboundSetPassengersPacket packet when mountsAndLeashes.get() -> onPassengers(packet);
            case ClientboundSetEntityLinkPacket packet when mountsAndLeashes.get() -> onLeash(packet);
            default -> {}
        }
    }

    private void onProjectile(ClientboundAddEntityPacket packet) {
        if (!(world.getEntity(packet.getId()) instanceof Projectile projectile)) return;

        String id = BuiltInRegistries.ENTITY_TYPE.getKey(packet.getType()).toString();
        if (!ServerSignalFilter.matches(projectileFilter.get(), id, true)) return;

        Entity owner = projectile.getOwner();
        String label = "Projectile tracked: " + projectile.getType().getDescription().getString()
            + (owner == null ? " (owner unknown)" : " (" + owner.getName().getString() + ")");
        addSignal(projectileBuffer, label, packet.getX(), packet.getY(), packet.getZ());
    }

    private void onPickup(ClientboundTakeItemEntityPacket packet) {
        Entity collector = world.getEntity(packet.playerId());
        if (collector == null || collector == mc.player || packet.amount() <= 0) return;
        if (!(world.getEntity(packet.itemId()) instanceof ItemEntity item) || item.getItem().isEmpty()) return;

        addEntitySignal(pickupBuffer, collector.getName().getString() + " picked up " + packet.amount()
            + " × " + item.getItem().getHoverName().getString(), item);
    }

    private void onEquipment(ClientboundSetEquipmentPacket packet) {
        if (!(world.getEntity(packet.getEntity()) instanceof LivingEntity entity) || newEntities.contains(entity)) return;

        long now = System.nanoTime();
        for (var entry : packet.getSlots()) {
            EquipmentSlot slot = entry.getFirst();
            ItemStack next = entry.getSecond();
            // The empty slot update immediately after a break describes the same action.
            Long brokenAt = breaks.isEmpty() ? null : breaks.remove(new GearSlot(entity, slot));
            if (next.isEmpty() && brokenAt != null && now - brokenAt < BREAK_UPDATE_WINDOW) continue;
            // Compare to vanilla's previous value. A repeated snapshot or durability update is not a swap.
            if (ItemStack.isSameItem(entity.getItemBySlot(slot), next)) continue;
            String action = next.isEmpty() ? " cleared " + slot.getName()
                : " equipped " + next.getHoverName().getString() + " (" + slot.getName() + ")";
            addEntitySignal(equipmentBuffer, entity.getName().getString() + action, entity);
        }
    }

    private void onEquipmentStatus(ClientboundEntityEventPacket packet) {
        Entity entity = packet.getEntity(world);
        if (entity == null) return;
        if (packet.getEventId() == EntityEvent.SWAP_HANDS) {
            addEntitySignal(equipmentBuffer, entity.getName().getString() + " swapped hands", entity);
            return;
        }
        EquipmentSlot slot = switch (packet.getEventId()) {
            case EntityEvent.MAINHAND_BREAK -> EquipmentSlot.MAINHAND;
            case EntityEvent.OFFHAND_BREAK -> EquipmentSlot.OFFHAND;
            case EntityEvent.HEAD_BREAK -> EquipmentSlot.HEAD;
            case EntityEvent.CHEST_BREAK -> EquipmentSlot.CHEST;
            case EntityEvent.LEGS_BREAK -> EquipmentSlot.LEGS;
            case EntityEvent.FEET_BREAK -> EquipmentSlot.FEET;
            case EntityEvent.BODY_BREAK -> EquipmentSlot.BODY;
            case EntityEvent.SADDLE_BREAK -> EquipmentSlot.SADDLE;
            default -> null;
        };
        if (slot != null) {
            breaks.put(new GearSlot(entity, slot), System.nanoTime());
            addEntitySignal(equipmentBuffer, entity.getName().getString() + ": gear broke (" + slot.getName() + ")", entity);
        }
    }

    private void onPassengers(ClientboundSetPassengersPacket packet) {
        Entity vehicle = world.getEntity(packet.getVehicle());
        if (vehicle == null || newEntities.contains(vehicle)) return;

        Set<Integer> incoming = new HashSet<>();
        for (int id : packet.getPassengers()) incoming.add(id);
        for (Entity rider : vehicle.getPassengers()) {
            if (!incoming.remove(rider.getId())) addRideSignal(vehicle, rider, " dismounted ");
        }
        for (int id : incoming) {
            Entity rider = world.getEntity(id);
            if (rider != null) addRideSignal(vehicle, rider, " mounted ");
        }
    }

    private void addRideSignal(Entity vehicle, Entity rider, String action) {
        addEntitySignal(relationshipBuffer, rider.getName().getString() + action + vehicle.getName().getString(), vehicle);
    }

    private void onLeash(ClientboundSetEntityLinkPacket packet) {
        Entity entity = world.getEntity(packet.getSourceId());
        if (!(entity instanceof Leashable leashable) || newEntities.contains(entity)) return;

        Leashable.LeashData data = leashable.getLeashData();
        int previousId = data == null ? 0 : data.leashHolder != null ? data.leashHolder.getId() : data.delayedLeashHolderId;
        int holderId = packet.getDestId();
        if (holderId == previousId) return;

        Entity holder = holderId == 0 ? null : world.getEntity(holderId);
        String label = holderId == 0 ? "Unleashed: " + entity.getName().getString()
            : "Leashed: " + entity.getName().getString() + (holder == null ? " (unknown holder)" : " to " + holder.getName().getString());
        addEntitySignal(relationshipBuffer, label, entity);
    }

    private void addEntitySignal(ServerSignalBuffer target, String label, Entity entity) {
        addSignal(target, label, entity.getX(), entity.getY() + entity.getBbHeight() / 2.0, entity.getZ());
    }

    private void addSignal(ServerSignalBuffer target, String label, double x, double y, double z) {
        long now = System.nanoTime();
        target.expire(now, (long) (lifetime.get() * 1_000_000_000L));
        target.add(label, x, y, z, now);
    }

    private void expireSignals() {
        long now = System.nanoTime();
        long duration = (long) (lifetime.get() * 1_000_000_000L);
        for (ServerSignalBuffer signalBuffer : buffers) signalBuffer.expire(now, duration);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        syncWorld();
        lightSectionsRemaining = LIGHT_SECTIONS_PER_TICK;
        newEntities.clear();
        long now = System.nanoTime();
        breaks.values().removeIf(brokenAt -> now - brokenAt >= BREAK_UPDATE_WINDOW);
        locatorView.invalidate(); // Player names and distance order can change independently of locator packets.
        expireSignals();
    }

    @EventHandler
    private void onLocatorChanged(ServerLocatorChangedEvent event) {
        locatorView.invalidate();
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        syncWorld();
        expireSignals();
        sideColor.set(color.get()).a(color.get().a / 5);
        renderLocator3D(event);
        for (ServerSignalBuffer signalBuffer : buffers) {
            for (ServerSignalBuffer.Signal signal : signalBuffer.signals()) {
                double x = signal.x(), y = signal.y(), z = signal.z();
                if (signalBuffer == unloadedLightBuffer) {
                    event.renderer.box(x - 8, y - 8, z - 8, x + 8, y + 8, z + 8, sideColor, color.get(), ShapeMode.Lines, 0);
                } else {
                    event.renderer.box(x - 0.2, y - 0.2, z - 0.2, x + 0.2, y + 0.2, z + 0.2, sideColor, color.get(), ShapeMode.Both, 0);
                }
                if (tracers.get()) event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, x, y, z, color.get());
            }
        }
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        syncWorld();
        drawnLabels.clear();
        for (ServerSignalBuffer signalBuffer : buffers) {
            for (ServerSignalBuffer.Signal signal : signalBuffer.signals()) {
                drawLabel(event.graphics, signal.label(), signal.x(), signal.y(), signal.z());
            }
        }
        renderLocatorLabels(event.graphics);
    }

    private boolean prepareLocatorView() {
        ClientPacketListener handler = mc.getConnection();
        if (!locator.get() || world == null || handler == null || mc.player == null) return false;
        locatorView.refresh(world, handler, mc.player);
        return true;
    }

    private void renderLocator3D(Render3DEvent event) {
        if (!prepareLocatorView()) return;
        for (ServerLocatorView.Marker marker : locatorView.markers()) {
            double x = marker.x(), z = marker.z();
            if (marker.chunk()) {
                // The server reported a horizontal area only.
                double y = mc.player.getY();
                event.renderer.box(x, y, z, x + 16, y, z + 16, sideColor, color.get(), ShapeMode.Lines, 0);
            } else {
                double y = marker.y();
                event.renderer.box(x, y, z, x + 1, y + 1, z + 1, sideColor, color.get(), ShapeMode.Both, 0);
                if (tracers.get()) event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z,
                    x + 0.5, y + 0.5, z + 0.5, color.get());
            }
        }
    }

    private void renderLocatorLabels(GuiGraphicsExtractor graphics) {
        if (!prepareLocatorView()) return;
        for (ServerLocatorView.Marker marker : locatorView.markers()) {
            if (marker.chunk()) drawLabel(graphics, marker.label(), marker.x() + 8, mc.player.getY(), marker.z() + 8);
            else drawLabel(graphics, marker.label(), marker.x() + 0.5, marker.y() + 0.5, marker.z() + 0.5);
        }
        if (locatorView.bearings().isEmpty()) return;

        TextRenderer text = TextRenderer.get();
        text.begin(graphics);
        double y = 4;
        for (String label : locatorView.bearings()) {
            text.render(label, 4, y, color.get(), true);
            y += text.getHeight(true) + 2;
        }
        text.end();
    }

    private void drawLabel(GuiGraphicsExtractor graphics, String label, double x, double y, double z) {
        pos.set(x, y + 0.3, z);
        if (!NametagUtils.to2D(pos, 1, false) || !Double.isFinite(pos.x) || !Double.isFinite(pos.y)) return;
        double scale = NametagUtils.scale;
        if (!(scale > 0) || !Double.isFinite(scale)) return;

        NametagUtils.begin(pos, graphics);
        TextRenderer text = TextRenderer.get();
        text.beginBig(graphics);
        double width = text.getWidth(label);
        double height = text.getHeight();
        double halfWidth = (width / 2 + 2) * scale;
        double left = pos.x - halfWidth;
        double right = pos.x + halfWidth;
        double bottom = pos.y + scale;
        double screenHeight = mc.getWindow().getHeight();
        if (right < 0 || left > mc.getWindow().getWidth() || bottom < 0 || bottom - (height + 2) * scale > screenHeight) {
            text.end();
            NametagUtils.end(graphics);
            return;
        }

        // Walk from bottom to top so shifting upward cannot hit a label already checked.
        double labelHeight = (height + 2) * scale;
        for (LabelBounds drawn : drawnLabels) {
            if (left < drawn.right && right > drawn.left && bottom > drawn.top && bottom - labelHeight < drawn.bottom) {
                bottom = drawn.top - 2;
            }
        }
        double top = bottom - labelHeight;
        if (top < 0) {
            text.end();
            NametagUtils.end(graphics);
            return;
        }
        int index = 0;
        while (index < drawnLabels.size() && drawnLabels.get(index).top > top) index++;
        drawnLabels.add(index, new LabelBounds(left, right, top, bottom));
        double offset = (pos.y + scale - bottom) / scale;
        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(-width / 2 - 1, -height - 1 - offset, width + 2, height + 2, BACKGROUND);
        Renderer2D.COLOR.render();
        text.render(label, -width / 2, -height - offset, color.get());
        text.end();
        NametagUtils.end(graphics);
    }

    @Override
    public String getInfoString() {
        int count = 0;
        for (ServerSignalBuffer signalBuffer : buffers) count += signalBuffer.signals().size();
        return Integer.toString(count);
    }

    private record TrackedState(int flags, String item) {}

    private record GearSlot(Entity entity, EquipmentSlot slot) {}

    private record LabelBounds(double left, double right, double top, double bottom) {}
}
