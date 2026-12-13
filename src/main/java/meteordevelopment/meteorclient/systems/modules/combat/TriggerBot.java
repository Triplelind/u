/*
 * Reconstructed from the user's U 26.3 client; based on TriggerBot by
 * FSOracle/SetsunaClient, licensed under GPL-3.0:
 * https://github.com/FSOracle/SetsunaClient/blob/main/src/main/java/com/setsuna/module/modules/combat/TriggerBot.java
 */

package meteordevelopment.meteorclient.systems.modules.combat;

import java.util.concurrent.ThreadLocalRandom;
import meteordevelopment.meteorclient.events.Cancellable;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixin.MinecraftAccessor;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.Multitask;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerEntity;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult.Type;

public class TriggerBot extends Module {
    private final SettingGroup general = this.settings.getDefaultGroup();
    private final SettingGroup targeting = this.settings.createGroup("Targeting");
    private final SettingGroup timing = this.settings.createGroup("Timing");
    private final SettingGroup items = this.settings.createGroup("Items");
    private final Setting<Boolean> players = this.bool(this.targeting, "players", "Target players.", true);
    private final Setting<Boolean> mobs = this.bool(this.targeting, "mobs", "Target hostile mobs.", false);
    private final Setting<Boolean> peaceful = this.bool(this.targeting, "peaceful", "Target peaceful mobs.", false);
    private final Setting<Boolean> neutral = this.bool(this.targeting, "neutral", "Target neutral mobs.", false);
    private final Setting<Boolean> ignoreNaked = this.bool(this.targeting, "ignore-naked", "Ignore players without armor.", false);
    private final Setting<Boolean> ignoreInvisible = this.bool(this.targeting, "ignore-invisible", "Ignore invisible targets.", false);
    private final Setting<Boolean> ignoreBehindWalls = this.bool(this.targeting, "ignore-behind-walls", "Require a clear line of sight from the player.", false);
    private final Setting<Boolean> shieldCheck = this.bool(this.targeting, "shield-check", "Ignore players blocking with a shield.", false);
    private final Setting<Boolean> selectFirstHit = this.bool(this.targeting, "select-first-hit", "Wait until you take damage while looking at a target.", false);
    private final Setting<Double> extraDelayMin = this.decimal(this.timing, "extra-delay-min", "Minimum extra cooldown delay in ticks.");
    private final Setting<Double> extraDelayMax = this.decimal(this.timing, "extra-delay-max", "Maximum extra cooldown delay in ticks.");
    private final Setting<Integer> mouseOverDelayMin = this.integer(
        this.timing, "mouse-over-delay-min", "Minimum time looking at a target in milliseconds.", 200
    );
    private final Setting<Integer> mouseOverDelayMax = this.integer(
        this.timing, "mouse-over-delay-max", "Maximum time looking at a target in milliseconds.", 200
    );
    private final Setting<Integer> targetMissChance = this.integer(
        this.timing, "target-miss-chance", "Chance to queue a missed swing after an attack input.", 100
    );
    private final Setting<Integer> earlyHitChance = this.integer(
        this.timing, "early-hit-chance", "Chance to use a slightly earlier cooldown threshold for the next automated swing after an attack input.", 100
    );
    private final Setting<Integer> strikeJitter = this.timing
        .add(
            new IntSetting.Builder()
                .name("strike-jitter")
                .description("Maximum random delay in milliseconds once a strike is ready. Zero attacks immediately.")
                .defaultValue(5)
                .range(0, 25)
                .sliderRange(0, 25)
                .build()
        );
    private final Setting<Boolean> requireMouseDown = this.bool(this.general, "require-mouse-down", "Only trigger while the attack key is held.", false);
    private final Setting<Boolean> ignoreActivationClick = this.general
        .add(
            new BoolSetting.Builder()
                .name("ignore-activation-click")
                .description("Suppress the first attack-key press when the attack is not ready or points at empty space.")
                .defaultValue(false)
                .visible(this.requireMouseDown::get)
                .build()
        );
    private final Setting<Boolean> airCrits = this.bool(this.general, "air-crits", "While airborne, wait until falling before triggering.", false);
    private final Setting<Boolean> limitToItems = this.bool(this.items, "limit-to-items", "Only attack with selected held item categories.", false);
    private final Setting<Boolean> swords = this.item("swords");
    private final Setting<Boolean> axes = this.item("axes");
    private final Setting<Boolean> maces = this.item("maces");
    private final Setting<Boolean> spears = this.item("spears");
    private final Setting<Boolean> pickaxes = this.item("pickaxes");
    private final Setting<Boolean> shovels = this.item("shovels");
    private final Setting<Boolean> hoes = this.item("hoes");
    private final Setting<Boolean> otherItems = this.item("other-items");
    private Entity hovered;
    private Entity selected;
    private long hoverSince;
    private long hoverDelay;
    private long activationUntil;
    private long lostSince;
    private int lastHurtTime;
    private int earlyTicks;
    private boolean attackHeld;
    private boolean waitingForHit;
    private boolean missPending;
    private Entity pendingTarget;
    private long pendingDeadline;
    private float pendingOffset;
    private boolean pending;
    private boolean pendingMiss;

    public TriggerBot() {
        super(Categories.Combat, "triggerbot", "Attacks eligible entities under your crosshair.");
    }

    private Setting<Boolean> bool(SettingGroup group, String name, String description, boolean value) {
        return group.add(new BoolSetting.Builder().name(name).description(description).defaultValue(value).build());
    }

    private Setting<Boolean> item(String name) {
        return this.items
            .add(new BoolSetting.Builder().name(name).description("Allow " + name + ".").defaultValue(false).visible(this.limitToItems::get).build());
    }

    private Setting<Double> decimal(SettingGroup group, String name, String description) {
        return group.add(new DoubleSetting.Builder().name(name).description(description).defaultValue(0.0).range(-20.0, 20.0).sliderRange(-20.0, 20.0).build());
    }

    private Setting<Integer> integer(SettingGroup group, String name, String description, int max) {
        return group.add(new IntSetting.Builder().name(name).description(description).defaultValue(0).range(0, max).sliderRange(0, max).build());
    }

    @Override
    public void onActivate() {
        this.reset();
        this.activationUntil = System.nanoTime() + 50000000L;
    }

    @Override
    public void onDeactivate() {
        this.reset();
    }

    private void reset() {
        this.hovered = this.selected = null;
        this.hoverSince = this.hoverDelay = this.lostSince = this.activationUntil = 0L;
        this.lastHurtTime = this.mc.player == null ? 0 : this.mc.player.hurtTime;
        this.earlyTicks = 0;
        this.attackHeld = this.waitingForHit = this.missPending = false;
        this.cancelPending();
    }

    @EventHandler
    private void onKey(KeyInputEvent event) {
        if (this.mc.options.keyAttack.matches(event.input)) {
            this.onAttackInput(event.action, event);
        }
    }

    @EventHandler
    private void onMouse(MouseClickEvent event) {
        if (this.mc.options.keyAttack.matchesMouse(event.click)) {
            this.onAttackInput(event.action, event);
        }
    }

    private void onAttackInput(KeyAction action, Cancellable event) {
        if (action == KeyAction.Release) {
            this.attackHeld = false;
            this.selected = null;
            this.waitingForHit = false;
            if (this.requireMouseDown.get()) {
                this.cancelPending();
            }
        } else if (action == KeyAction.Press && this.mc.player != null && this.mc.level != null && this.mc.gameMode != null && this.mc.gui.screen() == null) {
            this.cancelPending();
            if (this.requireMouseDown.get() && !this.attackHeld) {
                this.attackHeld = true;
                if (this.ignoreActivationClick.get()
                    && (this.mc.hitResult == null || this.mc.hitResult.getType() == Type.MISS || !this.ready(0.0F, this.mc.hitResult instanceof EntityHitResult))) {
                    event.setCancelled(true);
                }
            } else {
                this.activationUntil = System.nanoTime() + 50000000L;
                this.earlyTicks = chance(this.earlyHitChance.get()) ? 2 + ThreadLocalRandom.current().nextInt(2) : 0;
                this.missPending = this.mc.hitResult instanceof EntityHitResult hit && this.valid(hit.getEntity()) && chance(this.targetMissChance.get());
            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.AfterPick event) {
        if (this.mc.player != null && this.mc.level != null && this.mc.gameMode != null) {
            int hurt = this.mc.player.hurtTime;
            boolean newlyHurt = this.lastHurtTime <= 0 && hurt > 0;
            this.lastHurtTime = hurt;
            long now = System.nanoTime();
            if (this.mc.gui.screen() == null && this.mc.gui.overlay() == null && !this.mc.isPaused() && this.mc.isWindowActive()) {
                if (this.mc.player.isAlive()
                    && !this.mc.player.isSpectator()
                    && (!this.requireMouseDown.get() || this.attackHeld)
                    && (!this.limitToItems.get() || this.allowed(this.mc.player.getMainHandItem()))) {
                    if (now < this.activationUntil) {
                        this.cancelPending();
                    } else {
                        Entity target = this.mc.hitResult instanceof EntityHitResult hit ? hit.getEntity() : null;
                        if (this.pending
                            && (
                                this.pendingMiss
                                    ? target != null || this.mc.hitResult == null || this.mc.hitResult.getType() != Type.MISS
                                    : target != this.pendingTarget
                            )) {
                            this.cancelPending();
                        }

                        if (target != null && this.valid(target)) {
                            if (this.hovered != target) {
                                this.hovered = target;
                                this.hoverSince = now;
                                this.hoverDelay = randomInt(this.mouseOverDelayMin.get(), this.mouseOverDelayMax.get()) * 1000000L;
                            }

                            if (!this.selectFirstHit.get()) {
                                this.selected = null;
                                this.waitingForHit = false;
                            } else {
                                if (this.selected != target) {
                                    this.selected = target;
                                    this.waitingForHit = true;
                                }

                                this.lostSince = 0L;
                                if (newlyHurt) {
                                    this.waitingForHit = false;
                                }

                                if (this.waitingForHit) {
                                    return;
                                }
                            }

                            if (now - this.hoverSince >= this.hoverDelay && this.canSwing()) {
                                float offset = this.pending ? this.pendingOffset : this.cooldownOffset();
                                if (!this.ready(offset, true)) {
                                    this.cancelPending();
                                } else {
                                    this.queueSwing(target, false, now, offset);
                                }
                            } else {
                                this.cancelPending();
                            }
                        } else {
                            this.hovered = null;
                            if (target != null || this.mc.hitResult == null || this.mc.hitResult.getType() != Type.MISS) {
                                this.cancelPending();
                            }

                            if (this.selected != null && this.selectFirstHit.get()) {
                                if (this.lostSince == 0L) {
                                    this.lostSince = now;
                                } else if (now - this.lostSince >= 1000000000L) {
                                    this.selected = null;
                                    this.waitingForHit = false;
                                }
                            }

                            if (target == null
                                && this.mc.hitResult != null
                                && this.mc.hitResult.getType() == Type.MISS
                                && this.missPending
                                && (!this.selectFirstHit.get() || this.selected == null || !this.waitingForHit)
                                && this.canSwing()) {
                                float offset = this.pending ? this.pendingOffset : this.cooldownOffset();
                                if (this.ready(offset, false)) {
                                    this.queueSwing(null, true, now, offset);
                                } else {
                                    this.cancelPending();
                                }
                            }
                        }
                    }
                } else {
                    this.hovered = null;
                    this.cancelPending();
                }
            } else {
                this.hovered = this.selected = null;
                this.attackHeld = this.waitingForHit = this.missPending = false;
                this.cancelPending();
            }
        } else {
            this.reset();
        }
    }

    private void queueSwing(Entity target, boolean miss, long now, float offset) {
        if (!this.pending) {
            this.pending = true;
            this.pendingTarget = target;
            this.pendingMiss = miss;
            this.pendingOffset = offset;
            int jitter = this.strikeJitter.get();
            this.pendingDeadline = now + (jitter == 0 ? 0L : ThreadLocalRandom.current().nextLong(jitter * 1000000L + 1L));
        }

        this.tryPending(now);
    }

    @EventHandler
    private void onRender(Render2DEvent event) {
        if (this.pending) {
            this.tryPending(System.nanoTime());
        }
    }

    private void tryPending(long now) {
        if (this.pending) {
            if (this.mc.player != null
                && this.mc.level != null
                && this.mc.gameMode != null
                && this.mc.gui.screen() == null
                && this.mc.gui.overlay() == null
                && !this.mc.isPaused()
                && this.mc.isWindowActive()
                && this.mc.player.isAlive()
                && !this.mc.player.isSpectator()
                && (!this.requireMouseDown.get() || this.attackHeld)
                && (!this.limitToItems.get() || this.allowed(this.mc.player.getMainHandItem()))
                && now >= this.activationUntil) {
                Entity target = this.mc.hitResult instanceof EntityHitResult hit ? hit.getEntity() : null;
                boolean validPick = this.pendingMiss
                    ? target == null
                        && this.mc.hitResult != null
                        && this.mc.hitResult.getType() == Type.MISS
                        && this.missPending
                        && (!this.selectFirstHit.get() || this.selected == null || !this.waitingForHit)
                    : target == this.pendingTarget
                        && target != null
                        && this.hovered == target
                        && this.valid(target)
                        && (!this.selectFirstHit.get() || this.selected == target && !this.waitingForHit)
                        && now - this.hoverSince >= this.hoverDelay;
                if (!validPick || !this.canSwing() || !this.ready(this.pendingOffset, !this.pendingMiss)) {
                    this.cancelPending();
                } else if (now - this.pendingDeadline >= 0L) {
                    boolean missed = this.pendingMiss;
                    this.cancelPending();
                    this.swing();
                    if (missed) {
                        this.missPending = false;
                    }
                }
            } else {
                this.cancelPending();
            }
        }
    }

    private void cancelPending() {
        this.pending = false;
        this.pendingTarget = null;
        this.pendingMiss = false;
    }

    private void swing() {
        this.earlyTicks = 0;
        ((MinecraftAccessor)this.mc).meteor$leftClick();
    }

    private boolean canSwing() {
        return (!this.mc.player.isUsingItem() || Modules.get().get(Multitask.class).attackingEntities())
            && (!this.airCrits.get() || this.mc.player.onGround() || this.isFalling());
    }

    private boolean isFalling() {
        return !this.mc.player.onGround() && this.mc.player.fallDistance > 0.0 && this.mc.player.getDeltaMovement().y < 0.0;
    }

    private boolean ready(float offset, boolean hasTarget) {
        ItemStack held = this.mc.player.getMainHandItem();
        if (this.mc.player.cannotAttackWithItem(held, 0)) {
            return false;
        } else {
            return hasTarget && held.getItem() instanceof MaceItem && this.isFalling() && MaceItem.canSmashAttack(this.mc.player)
                ? true
                : this.mc.player.getAttackStrengthScale(offset) >= 1.0F;
        }
    }

    private float cooldownOffset() {
        double low = Math.min(this.extraDelayMin.get(), this.extraDelayMax.get());
        double high = Math.max(this.extraDelayMin.get(), this.extraDelayMax.get());
        return (float)(-(low == high ? low : ThreadLocalRandom.current().nextDouble(low, high))) + this.earlyTicks;
    }

    private boolean valid(Entity entity) {
        if (!(
            entity instanceof LivingEntity living
                && entity != this.mc.player
                && entity != this.mc.getCameraEntity()
                && !(entity instanceof ArmorStand)
                && !entity.isRemoved()
                && entity.isAlive()
                && !living.isDeadOrDying()
                && entity.isPickable()
                && !entity.isSpectator()
                && this.mc.level.getEntity(entity.getId()) == entity
                && this.mc.player.isWithinAttackRange(this.mc.player.getMainHandItem(), entity.getBoundingBox(), 0.0)
        )) {
            return false;
        } else if (this.ignoreInvisible.get() && entity.isInvisible()) {
            return false;
        } else if (this.ignoreBehindWalls.get() && !this.mc.player.hasLineOfSight(entity)) {
            return false;
        } else if (entity instanceof OwnableEntity owned && owned.getOwner() == this.mc.player) {
            return false;
        } else if (entity instanceof Player player) {
            return this.players.get()
                && !player.isCreative()
                && !player.isSpectator()
                && Friends.get().shouldAttack(player)
                && !(player instanceof FakePlayerEntity fake && fake.noHit)
                && (!this.ignoreNaked.get() || player.getArmorValue() > 0)
                && (!this.shieldCheck.get() || !player.isBlocking());
        } else if (entity instanceof NeutralMob) {
            return this.neutral.get();
        } else if (entity instanceof Animal || entity instanceof Villager) {
            return this.peaceful.get();
        } else {
            return entity instanceof Enemy ? this.mobs.get() : this.peaceful.get();
        }
    }

    private boolean allowed(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        } else if (stack.is(ItemTags.SWORDS)) {
            return this.swords.get();
        } else if (stack.is(ItemTags.AXES)) {
            return this.axes.get();
        } else if (stack.getItem() instanceof MaceItem) {
            return this.maces.get();
        } else if (stack.is(ItemTags.SPEARS)) {
            return this.spears.get();
        } else if (stack.is(ItemTags.PICKAXES)) {
            return this.pickaxes.get();
        } else if (stack.is(ItemTags.SHOVELS)) {
            return this.shovels.get();
        } else {
            return stack.is(ItemTags.HOES) ? this.hoes.get() : this.otherItems.get();
        }
    }

    private static boolean chance(int percent) {
        return percent > 0 && ThreadLocalRandom.current().nextInt(100) < percent;
    }

    private static int randomInt(int a, int b) {
        int min = Math.min(a, b);
        int max = Math.max(a, b);
        return min == max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }
}
