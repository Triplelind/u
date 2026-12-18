/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.player;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class DescentSafety extends Module {
    private final Setting<Integer> lookAhead = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("look-ahead").description("Maximum depth to check under the targeted floor block.")
        .defaultValue(16).range(1, 64).sliderRange(1, 64).build());
    private final Setting<Integer> minimumDrop = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("minimum-drop").description("Show a drop warning at or above this distance in blocks.")
        .defaultValue(4).range(1, 64).sliderRange(1, 64).build());
    private final Setting<Boolean> warnLava = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("warn-lava").description("Warn about lava in the descent path.").defaultValue(true).build());
    private final Setting<Boolean> warnDrops = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("warn-drops").description("Warn about drops and openings below the world floor.").defaultValue(true).build());
    private final Setting<Boolean> warnUnknown = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("warn-uncertain").description("Warn when the landing is obscured, outside the scan range, or unavailable.")
        .defaultValue(true).build());
    private final Setting<Boolean> miningOnly = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("only-while-mining").description("Show warnings only while holding the attack key.")
        .defaultValue(false).build());
    private final Setting<Boolean> sound = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("sound").description("Play a local sound when a new warning appears.").defaultValue(false).build());

    private final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
    private DescentProbe.Warning warning;
    private DescentProbe.Hazard sounded;
    private int soundCooldown;

    public DescentSafety() {
        super(Categories.Player, "descent-safety", "Warns about hazards below the floor block you are aiming at.");
    }

    @Override
    public void onDeactivate() {
        reset();
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) {
        reset();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        warning = inspect();
        if (soundCooldown > 0) soundCooldown--;
        if (warning == null) {
            sounded = null;
        } else if (sound.get() && sounded != warning.hazard() && soundCooldown == 0) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME, 0.8f, 0.65f));
            sounded = warning.hazard();
            soundCooldown = 20;
        }
    }

    private void reset() {
        warning = null;
        sounded = null;
        soundCooldown = 0;
    }

    private DescentProbe.Warning inspect() {
        if (mc.level == null || mc.player == null || mc.gui.screen() != null || !mc.player.isAlive()
            || !mc.player.onGround() || mc.player.isSpectator() || mc.getCameraEntity() != mc.player
            || Modules.get().isActive(Freecam.class) || (miningOnly.get() && !mc.options.keyAttack.isDown())) return null;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
            || hit.getDirection() != Direction.UP) return null;

        BlockPos floor = hit.getBlockPos();
        // Exact integer feet Y is the top of the block below. Fractional Y also supports slabs.
        BlockPos beneathFeet = BlockPos.containing(mc.player.getX(), Math.nextDown(mc.player.getY()), mc.player.getZ());
        if (!floor.equals(beneathFeet)) return null;

        LevelChunk chunk = mc.level.getChunkSource().getChunk(floor.getX() >> 4, floor.getZ() >> 4, ChunkStatus.FULL, false);
        if (chunk == null) return warnUnknown.get() ? new DescentProbe.Warning(DescentProbe.Hazard.UNLOADED, 0) : null;
        if (chunk.getBlockState(floor).getDestroySpeed(mc.level, floor) < 0 && !mc.player.isCreative()) return null;

        DescentProbe.Warning result = DescentProbe.inspect(floor.getY(), mc.level.getMinY(), lookAhead.get(), minimumDrop.get(),
            y -> classify(chunk, sample.set(floor.getX(), y, floor.getZ())));
        if (result == null) return null;
        boolean show = switch (result.hazard()) {
            case LAVA -> warnLava.get();
            case DROP, VOID -> warnDrops.get();
            case NO_LANDING -> (warnDrops.get() && result.depth() >= minimumDrop.get()) || warnUnknown.get();
            case UNCERTAIN, UNLOADED -> warnUnknown.get();
        };
        return show ? result : null;
    }

    private DescentProbe.Cell classify(LevelChunk chunk, BlockPos pos) {
        BlockState state = chunk.getBlockState(pos);
        if (state.getFluidState().getType() instanceof LavaFluid) return DescentProbe.Cell.LAVA;
        if (!state.getFluidState().isEmpty()) return DescentProbe.Cell.UNCERTAIN;
        VoxelShape collision = state.getCollisionShape(mc.level, pos);
        if (collision.isEmpty()) return DescentProbe.Cell.OPEN;
        // Partial blocks can be ledges or obstructions; don't claim they provide a landing.
        return Block.isShapeFullBlock(collision) ? DescentProbe.Cell.FLOOR : DescentProbe.Cell.UNCERTAIN;
    }

    @EventHandler
    private void onRender(Render2DEvent event) {
        if (warning == null || mc.gui.screen() != null || mc.gui.hud.isHidden()) return;
        int depth = warning.depth();
        String text = switch (warning.hazard()) {
            case LAVA -> "Lava below (" + depth + " blocks)";
            case DROP -> "Drop below (" + depth + " blocks)";
            case VOID -> "Opening below the world floor";
            case UNCERTAIN -> "Uncertain landing (" + depth + " blocks)";
            case NO_LANDING -> "No landing within " + depth + " blocks";
            case UNLOADED -> "Descent terrain unavailable";
        };
        int color = switch (warning.hazard()) {
            case LAVA, VOID -> 0xFFFF937F;
            case DROP -> 0xFFFFCD7F;
            case UNCERTAIN, NO_LANDING, UNLOADED -> 0xFFBDD3EC;
        };
        int width = mc.font.width(text);
        int x = (event.screenWidth - width) / 2;
        int y = event.screenHeight / 2 + 16;
        event.graphics.fill(x - 6, y - 4, x + width + 6, y + mc.font.lineHeight + 3, 0xEE181B21);
        event.graphics.fill(x - 6, y - 4, x - 4, y + mc.font.lineHeight + 3, color);
        event.graphics.text(mc.font, text, x, y, color, true);
    }
}
