/*
 * Reconstructed from the user's U 26.3 client, based on Raven-SPlus Phase
 * modes (GPL-3.0): https://github.com/Raven-SPlus/Raven-SPlus/tree/master/src/main/java/keystrokesmod/module/impl/movement/phase
 */

package meteordevelopment.meteorclient.systems.modules.movement;

import java.util.Locale;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.CollisionShapeEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixin.LocalPlayerAccessor;
import meteordevelopment.meteorclient.mixin.ServerboundMovePlayerPacketAccessor;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

public class Phase extends Module {
    private final SettingGroup sgGeneral = this.settings.getDefaultGroup();
    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Experimental phase method. Server behavior varies.")
        .defaultValue(Mode.Vanilla)
        .onChanged(_ -> resetMode())
        .build()
    );
    private final Setting<Boolean> blink = this.sgGeneral
        .add(
            new BoolSetting.Builder()
                .name("blink")
                .description("Temporarily suspend movement updates while the mode is active.")
                .defaultValue(true)
                .visible(() -> this.mode.get() == Phase.Mode.Watchdog || this.mode.get() == Phase.Mode.WatchdogAuto || this.mode.get() == Phase.Mode.GrimAC)
                .build()
        );
    private final Setting<Boolean> keepGround = this.sgGeneral
        .add(
            new BoolSetting.Builder()
                .name("keep-ground")
                .description("Keep collisions beneath your feet in Watchdog mode.")
                .defaultValue(false)
                .visible(() -> this.mode.get() == Phase.Mode.Watchdog)
                .build()
        );
    private final Setting<Boolean> waitForBreak = this.sgGeneral
        .add(
            new BoolSetting.Builder()
                .name("wait-for-break")
                .description("Begin Watchdog phase after a block-breaking attempt.")
                .defaultValue(false)
                .visible(() -> this.mode.get() == Phase.Mode.Watchdog)
                .build()
        );
    private final Setting<Integer> duration = this.sgGeneral
        .add(
            new IntSetting.Builder()
                .name("auto-disable-ticks")
                .description("Disable Watchdog after this many active ticks; zero keeps it enabled.")
                .defaultValue(0)
                .min(0)
                .sliderMax(40)
                .visible(() -> this.mode.get() == Phase.Mode.Watchdog)
                .build()
        );
    private final Setting<Double> launchMotion = this.sgGeneral
        .add(
            new DoubleSetting.Builder()
                .name("join-motion")
                .description("Upward velocity during the first ticks after joining in GrimAC mode.")
                .defaultValue(3.9)
                .range(1.0, 10.0)
                .sliderRange(1.0, 10.0)
                .visible(() -> this.mode.get() == Phase.Mode.GrimAC)
                .build()
        );
    private final Setting<Boolean> murderOnly = this.sgGeneral
        .add(
            new BoolSetting.Builder()
                .name("murder-mystery-only")
                .description("Only apply GrimAC movement and collision changes when the sidebar says Murder.")
                .defaultValue(false)
                .visible(() -> this.mode.get() == Phase.Mode.GrimAC)
                .build()
        );
    private final Setting<Boolean> vulcanFast = this.sgGeneral
        .add(
            new BoolSetting.Builder()
                .name("fast")
                .description("Increase horizontal speed while inside a block in Vulcan mode.")
                .defaultValue(false)
                .visible(() -> this.mode.get() == Phase.Mode.Vulcan)
                .build()
        );
    private final Setting<Boolean> cancelVelocity = this.sgGeneral
        .add(
            new BoolSetting.Builder()
                .name("cancel-velocity")
                .description("Ignore your velocity packets while inside a block in Vulcan mode.")
                .defaultValue(true)
                .visible(() -> this.mode.get() == Phase.Mode.Vulcan)
                .build()
        );
    private boolean ownsBlink;
    private boolean vanillaPhasing;
    private boolean vanillaOffset;
    private boolean sawBreaking;
    private boolean enteredVulcan;
    private volatile boolean activePhase;
    private volatile boolean insideBlock;
    private volatile boolean corrected;
    private int activeTicks;
    private int autoTicks;
    private int grimTicks;
    private volatile int insideTicks;

    public Phase() {
        super(Categories.Movement, "phase", "Experimental collision and movement methods.");
    }

    @Override
    public void onActivate() {
        this.resetMode();
    }

    @Override
    public void onDeactivate() {
        this.releaseBlink();
        this.activePhase = this.vanillaPhasing = this.vanillaOffset = this.insideBlock = this.corrected = false;
    }

    private void resetMode() {
        if (this.isActive() && Utils.canUpdate()) {
            this.releaseBlink();
            this.activePhase = this.vanillaPhasing = this.vanillaOffset = this.insideBlock = this.corrected = this.sawBreaking = this.enteredVulcan = false;
            this.activeTicks = this.autoTicks = this.insideTicks = 0;
            this.grimTicks = 10;
            if (this.mode.get() == Phase.Mode.GrimAC && this.mc.player.tickCount < 10) {
                this.startGrim();
            }

            if (this.mode.get() == Phase.Mode.Vulcan) {
                if (!this.mc.player.onGround()) {
                    this.warning("Vulcan phase requires you to be on the ground.");
                } else {
                    this.mc.player.setPos(this.mc.player.getX(), this.mc.player.getY() - 1.0, this.mc.player.getZ());
                    this.mc.player.setDeltaMovement(Vec3.ZERO);
                    this.activePhase = true;
                }
            }
        }
    }

    private void startGrim() {
        this.grimTicks = 0;
        if (this.grimAllowed()) {
            Vec3 velocity = this.mc.player.getDeltaMovement();
            this.mc.player.setDeltaMovement(velocity.x, this.launchMotion.get(), velocity.z);
        }

        this.startBlink();
    }

    private boolean grimAllowed() {
        if (!this.murderOnly.get()) {
            return true;
        } else {
            Scoreboard scoreboard = this.mc.level.getScoreboard();
            Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (objective == null) {
                return false;
            } else {
                return objective.getDisplayName().getString().toUpperCase(Locale.ROOT).contains("MURDER")
                    ? true
                    : scoreboard.listPlayerScores(objective).stream().anyMatch(entry -> {
                        PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
                        String text = PlayerTeam.formatNameForTeam(team, entry.ownerName()).getString();
                        return text.toUpperCase(Locale.ROOT).contains("MURDER");
                    });
            }
        }
    }

    private void startBlink() {
        if (this.blink.get() && !this.ownsBlink) {
            Blink module = Modules.get().get(Blink.class);
            if (!module.isActive()) {
                module.enable();
                this.ownsBlink = true;
            }
        }
    }

    private void releaseBlink() {
        if (this.ownsBlink) {
            this.ownsBlink = false;
            Blink module = Modules.get().get(Blink.class);
            if (module.isActive()) {
                module.disable();
            }
        }
    }

    @EventHandler
    private void onJoin(GameJoinedEvent event) {
        if (this.mode.get() == Phase.Mode.GrimAC && Utils.canUpdate()) {
            this.releaseBlink();
            this.startGrim();
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (Utils.canUpdate()) {
            if (this.ownsBlink && !Modules.get().get(Blink.class).isActive()) {
                this.ownsBlink = false;
            } else if (this.ownsBlink && !this.blink.get()) {
                this.releaseBlink();
            }

            this.insideBlock = this.mc.level.getBlockCollisions(null, this.mc.player.getBoundingBox().deflate(0.001)).iterator().hasNext();
            switch ((Phase.Mode)this.mode.get()) {
                case Vanilla:
                    this.vanillaPhasing = false;
                    this.vanillaOffset = false;
                    Vec3 forward = Vec3.directionFromRotation(0.0F, this.mc.player.getYRot());
                    if (this.mc.player.horizontalCollision) {
                        this.mc.player.setPos(this.mc.player.getX() + forward.x * 0.005, this.mc.player.getY(), this.mc.player.getZ() + forward.z * 0.005);
                        this.vanillaPhasing = true;
                    } else if (this.insideBlock) {
                        this.vanillaOffset = true;
                        ((LocalPlayerAccessor)this.mc.player).meteor$setPositionReminder(20);
                        Vec3 velocity = this.mc.player.getDeltaMovement();
                        this.mc.player.setDeltaMovement(velocity.x * 0.3, velocity.y, velocity.z * 0.3);
                        this.vanillaPhasing = true;
                    }
                    break;
                case Watchdog:
                    boolean breaking = this.mc.gameMode.isDestroying();
                    if (breaking) {
                        this.sawBreaking = true;
                    }

                    if (!this.waitForBreak.get() || this.sawBreaking && !breaking) {
                        this.activePhase = true;
                    }

                    if (this.activePhase) {
                        this.startBlink();
                        this.activeTicks++;
                        if (this.duration.get() > 0 && this.activeTicks > this.duration.get()) {
                            this.disable();
                        }
                    }
                    break;
                case WatchdogAuto:
                    if (this.activePhase && this.autoTicks++ < 80) {
                        this.startBlink();
                    } else {
                        this.releaseBlink();
                    }
                    break;
                case GrimAC:
                    if (this.grimTicks < 10) {
                        this.grimTicks++;
                    } else {
                        this.releaseBlink();
                    }
                    break;
                case Vulcan:
                    if (!this.activePhase) {
                        return;
                    }

                    if (this.insideBlock) {
                        this.enteredVulcan = true;
                        this.insideTicks++;
                    }

                    if (this.corrected && this.enteredVulcan && !this.insideBlock) {
                        this.warning("Phase ended after the server corrected your position.");
                        this.disable();
                    } else if (this.insideBlock && this.mc.options.keyShift.isDown()) {
                        Vec3 velocity = this.mc.player.getDeltaMovement();
                        this.mc.player.setDeltaMovement(velocity.x, -0.4, velocity.z);
                    } else if (this.insideBlock && this.mc.options.keyJump.isDown() && this.mc.player.hurtTime > 0) {
                        Vec3 velocity = this.mc.player.getDeltaMovement();
                        this.mc.player.setDeltaMovement(velocity.x, 0.99, velocity.z);
                    }

                    if (this.insideBlock && this.vulcanFast.get()) {
                        double speed = 0.306;
                        if (this.mc.player.hasEffect(MobEffects.SPEED)) {
                            speed += 0.0765 * (this.mc.player.getEffect(MobEffects.SPEED).getAmplifier() + 1);
                        }

                        Vec3 horizontal = PlayerUtils.getHorizontalVelocity(speed * 20.0);
                        this.mc.player.setDeltaMovement(horizontal.x, this.mc.player.getDeltaMovement().y, horizontal.z);
                    }
            }
        }
    }

    @EventHandler
    private void onCollision(CollisionShapeEvent event) {
        if (event.entity == this.mc.player && this.mc.player != null) {
            switch ((Phase.Mode)this.mode.get()) {
                case Vanilla:
                    if (this.vanillaPhasing && event.state.isAir() && event.pos.getY() < this.mc.player.getY()) {
                        event.shape = Shapes.box(-15.0, -1.0, -15.0, 15.0, 1.0, 15.0);
                    }
                    break;
                case Watchdog:
                    if (this.activePhase && (!this.keepGround.get() || event.pos.getY() >= this.mc.player.getY())) {
                        event.cancel();
                    }
                    break;
                case WatchdogAuto:
                    if (this.activePhase && (event.state.is(Blocks.GLASS) || event.state.getBlock() instanceof StainedGlassBlock)) {
                        event.cancel();
                    }
                    break;
                case GrimAC:
                    if (this.grimTicks < 10 && this.grimAllowed()) {
                        event.cancel();
                    }
                    break;
                case Vulcan:
                    if (!this.activePhase
                        || !this.insideBlock
                        || !(event.pos.getY() >= this.mc.player.getY()) && !this.mc.options.keyShift.isDown() && !this.mc.options.keyJump.isDown()) {
                        if (this.activePhase
                            && !this.insideBlock
                            && !this.corrected
                            && event.state.isAir()
                            && !this.mc.options.keyShift.isDown()
                            && event.pos.getY() < this.mc.player.getY()) {
                            event.shape = Shapes.box(-15.0, -1.0, -15.0, 15.0, 1.0, 15.0);
                        }
                    } else {
                        event.cancel();
                    }
            }
        }
    }

    @EventHandler
    private void onMessage(ReceiveMessageEvent event) {
        if (this.mode.get() == Phase.Mode.WatchdogAuto) {
            String message = event.getMessage().getString();
            if (message.contains("Cages opened! FIGHT!")) {
                this.activePhase = false;
                this.releaseBlink();
            } else if (message.contains("The game starts in 3 seconds!") || message.contains("Cages open in: 3 seconds!")) {
                this.activePhase = true;
                this.autoTicks = 0;
            }
        }
    }

    @EventHandler
    private void onPacket(PacketEvent.Receive event) {
        if (this.mode.get() == Phase.Mode.Vulcan && this.activePhase) {
            if (event.packet instanceof ClientboundPlayerPositionPacket) {
                this.corrected = true;
            } else if (this.cancelVelocity.get()
                && this.insideBlock
                && event.packet instanceof ClientboundSetEntityMotionPacket packet
                && this.mc.player != null
                && packet.id() == this.mc.player.getId()) {
                event.cancel();
            }
        }
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (this.mc.player == null) return;
        if (this.mode.get() == Phase.Mode.Vanilla && this.vanillaOffset && event.packet instanceof ServerboundMovePlayerPacket packet && packet.hasPosition()) {
            Vec3 forward = Vec3.directionFromRotation(0.0F, this.mc.player.getYRot());
            ServerboundMovePlayerPacketAccessor accessor = (ServerboundMovePlayerPacketAccessor)packet;
            accessor.meteor$setX(packet.getX(0.0) + forward.x * 1.5);
            accessor.meteor$setZ(packet.getZ(0.0) + forward.z * 1.5);
            accessor.meteor$setOnGround(false);
            this.vanillaOffset = false;
        } else if (this.mode.get() == Phase.Mode.Vulcan
            && this.activePhase
            && this.insideBlock
            && this.insideTicks > 25
            && event.packet instanceof ServerboundMovePlayerPacket packet) {
            ((ServerboundMovePlayerPacketAccessor)packet).meteor$setOnGround(false);
        }
    }

    public boolean blocksPushOut() {
        return this.isActive() && this.mode.get() == Phase.Mode.Vulcan && this.activePhase;
    }

    @Override
    public String getInfoString() {
        return this.mode.get().toString();
    }

    public enum Mode {
        Vanilla,
        Watchdog,
        WatchdogAuto,
        GrimAC,
        Vulcan;
    }
}
