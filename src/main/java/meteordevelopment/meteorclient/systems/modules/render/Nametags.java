/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntMaps;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.NameProtect;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.misc.Names;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector2d;

import java.util.*;

public class Nametags extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPlayers = settings.createGroup("Players");
    private final SettingGroup sgItems = settings.createGroup("Items");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // General

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Select entities to draw nametags on.")
        .defaultValue(EntityTypes.PLAYER, EntityTypes.ITEM)
        .build()
    );

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale")
        .description("The scale of the nametag.")
        .defaultValue(1.1)
        .min(0.1)
        .build()
    );

    private final Setting<Integer> maxNameLength = sgGeneral.add(new IntSetting.Builder()
        .name("max-name-length")
        .description("Maximum displayed name length; 0 shows complete names.")
        .defaultValue(32).range(0, 256).sliderRange(0, 64).build());

    private final Setting<Boolean> ignoreSelf = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-self")
        .description("Ignore yourself when in third person or freecam.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> ignoreFriends = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-friends")
        .description("Ignore rendering nametags for friends.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> ignoreBots = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-bots")
        .description("Only render non-bot nametags.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> offscreenPlayers = sgGeneral.add(new BoolSetting.Builder()
        .name("offscreen-players")
        .description("Shows players outside the camera view at the screen edge. Players in the same direction share a count.")
        .defaultValue(true)
        .build()
    );

    //Players

    private final Setting<Boolean> displayHealth = sgPlayers.add(new BoolSetting.Builder()
        .name("health")
        .description("Shows the player's health.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> displayPrefix = sgPlayers.add(new BoolSetting.Builder()
        .name("use-display-name")
        .description("Uses the players server display name instead of their account name.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> displayGameMode = sgPlayers.add(new BoolSetting.Builder()
        .name("gamemode")
        .description("Shows the player's GameMode.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> displayDistance = sgPlayers.add(new BoolSetting.Builder()
        .name("distance")
        .description("Shows the distance between you and the player.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> displayPing = sgPlayers.add(new BoolSetting.Builder()
        .name("ping")
        .description("Shows the player's ping.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> displayItems = sgPlayers.add(new BoolSetting.Builder()
        .name("items")
        .description("Displays armor and hand items above the name tags.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> itemSpacing = sgPlayers.add(new DoubleSetting.Builder()
        .name("item-spacing")
        .description("The spacing between items.")
        .defaultValue(2)
        .range(0, 10)
        .visible(displayItems::get)
        .build()
    );

    private final Setting<Boolean> ignoreEmpty = sgPlayers.add(new BoolSetting.Builder()
        .name("ignore-empty-slots")
        .description("Doesn't add spacing where an empty item stack would be.")
        .defaultValue(true)
        .visible(displayItems::get)
        .build()
    );

    private final Setting<Durability> itemDurability = sgPlayers.add(new EnumSetting.Builder<Durability>()
        .name("durability")
        .description("Displays item durability as either a total, percentage, or neither.")
        .defaultValue(Durability.None)
        .visible(displayItems::get)
        .build()
    );

    private final Setting<Boolean> displayEnchants = sgPlayers.add(new BoolSetting.Builder()
        .name("display-enchants")
        .description("Displays item enchantments on the items.")
        .defaultValue(false)
        .visible(displayItems::get)
        .build()
    );

    private final Setting<Set<ResourceKey<Enchantment>>> shownEnchantments = sgPlayers.add(new EnchantmentListSetting.Builder()
        .name("shown-enchantments")
        .description("The enchantments that are shown on nametags.")
        .visible(() -> displayItems.get() && displayEnchants.get())
        .defaultValue(
            Enchantments.PROTECTION,
            Enchantments.BLAST_PROTECTION,
            Enchantments.FIRE_PROTECTION,
            Enchantments.PROJECTILE_PROTECTION
        )
        .build()
    );

    private final Setting<Position> enchantPos = sgPlayers.add(new EnumSetting.Builder<Position>()
        .name("enchantment-position")
        .description("Where the enchantments are rendered.")
        .defaultValue(Position.Above)
        .visible(() -> displayItems.get() && displayEnchants.get())
        .build()
    );

    private final Setting<Integer> enchantLength = sgPlayers.add(new IntSetting.Builder()
        .name("enchant-name-length")
        .description("The length enchantment names are trimmed to.")
        .defaultValue(3)
        .range(1, 5)
        .sliderRange(1, 5)
        .visible(() -> displayItems.get() && displayEnchants.get())
        .build()
    );

    private final Setting<Double> enchantTextScale = sgPlayers.add(new DoubleSetting.Builder()
        .name("enchant-text-scale")
        .description("The scale of the enchantment text.")
        .defaultValue(1)
        .range(0.1, 2)
        .sliderRange(0.1, 2)
        .visible(() -> displayItems.get() && displayEnchants.get())
        .build()
    );

    //Items

    private final Setting<Boolean> itemCount = sgItems.add(new BoolSetting.Builder()
        .name("show-count")
        .description("Displays the number of items in the stack.")
        .defaultValue(true)
        .build()
    );

    // Render

    private final Setting<SettingColor> background = sgRender.add(new ColorSetting.Builder()
        .name("background-color")
        .description("The color of the nametag background.")
        .defaultValue(new SettingColor(0, 0, 0, 75))
        .build()
    );

    private final Setting<SettingColor> nameColor = sgRender.add(new ColorSetting.Builder()
        .name("name-color")
        .description("The color of the nametag names.")
        .defaultValue(new SettingColor())
        .build()
    );

    private final Setting<SettingColor> pingColor = sgRender.add(new ColorSetting.Builder()
        .name("ping-color")
        .description("The color of the nametag ping.")
        .defaultValue(new SettingColor(20, 170, 170))
        .visible(displayPing::get)
        .build()
    );

    private final Setting<SettingColor> gamemodeColor = sgRender.add(new ColorSetting.Builder()
        .name("gamemode-color")
        .description("The color of the nametag gamemode.")
        .defaultValue(new SettingColor(232, 185, 35))
        .visible(displayGameMode::get)
        .build()
    );

    private final Setting<DistanceColorMode> distanceColorMode = sgRender.add(new EnumSetting.Builder<DistanceColorMode>()
        .name("distance-color-mode")
        .description("The mode to color the nametag distance with.")
        .defaultValue(DistanceColorMode.Gradient)
        .visible(displayDistance::get)
        .build()
    );

    private final Setting<SettingColor> distanceColor = sgRender.add(new ColorSetting.Builder()
        .name("distance-color")
        .description("The color of the nametag distance.")
        .defaultValue(new SettingColor(150, 150, 150))
        .visible(() -> displayDistance.get() && distanceColorMode.get() == DistanceColorMode.Flat)
        .build()
    );

    private final Color WHITE = new Color(255, 255, 255);
    private final Color RED = new Color(255, 25, 25);
    private final Color AMBER = new Color(255, 105, 25);
    private final Color GREEN = new Color(25, 252, 25);
    private final Color GOLD = new Color(232, 185, 35);

    private final Vector3d pos = new Vector3d();
    private final double[] itemWidths = new double[6];
    private final ItemStack[] equipment = new ItemStack[6];
    private final int[] enchantCounts = new int[6];

    private final List<Entity> entityList = new ArrayList<>();
    private static final int EDGE_SLOTS = 5;
    private static final int EDGE_INSET = 12;
    private final int[] edgeCounts = new int[4 * EDGE_SLOTS];
    private final Player[] edgePlayers = new Player[edgeCounts.length];
    private final Vector2d edgeAnchor = new Vector2d();
    private final Vector2d edgeDirection = new Vector2d();
    private int renderedCount;

    public Nametags() {
        super(Categories.Render, "nametags", "Displays customizable nametags above players, items and other entities.");
    }

    private static String ticksToTime(int ticks) {
        if (ticks > 20 * 3600) {
            int h = ticks / 20 / 3600;
            return h + " h";
        } else if (ticks > 20 * 60) {
            int m = ticks / 20 / 60;
            return m + " m";
        } else {
            int s = ticks / 20;
            int ms = (ticks % 20) / 2;
            return s + "." + ms + " s";
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        entityList.clear();

        boolean freecamNotActive = !Modules.get().isActive(Freecam.class);
        boolean notThirdPerson = mc.options.getCameraType().isFirstPerson();
        Vec3 cameraPos = mc.gameRenderer.mainCamera().position();

        for (Entity entity : mc.level.entitiesForRendering()) {
            EntityType<?> type = entity.getType();
            if (!entities.get().contains(type)) continue;

            if (type == EntityTypes.PLAYER) {
                if ((ignoreSelf.get() || (freecamNotActive && notThirdPerson)) && entity == mc.player) continue;
                if (ignoreBots.get() && EntityUtils.getGameMode((Player) entity) == null) continue;
                if (ignoreFriends.get() && Friends.get().isFriend((Player) entity)) continue;
            }

            entityList.add(entity);
        }

        entityList.sort(Comparator.<Entity>comparingDouble(e -> e.distanceToSqr(cameraPos)).thenComparingInt(Entity::getId));
    }

    @Override
    public void onDeactivate() {
        entityList.clear();
        Arrays.fill(equipment, null);
        Arrays.fill(edgePlayers, null);
        renderedCount = 0;
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        renderedCount = 0;
        boolean shadow = Config.get().customFont.get();
        double tagScale = scale.get();
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        boolean drawEdges = offscreenPlayers.get();
        Arrays.fill(edgeCounts, 0);
        Arrays.fill(edgePlayers, null);

        for (int i = entityList.size() - 1; i >= 0; i--) {
            Entity entity = entityList.get(i);
            if (entity.isRemoved() || entity.level() != mc.level) continue;
            if (entity instanceof ItemFrame frame && frame.getItem().isEmpty()) continue;
            if (entity instanceof ItemEntity item && item.getItem().isEmpty()) continue;

            Utils.set(pos, entity, event.tickDelta);
            pos.add(0, getHeight(entity), 0);
            double worldX = pos.x, worldY = pos.y, worldZ = pos.z;
            boolean projected = NametagUtils.to2D(pos, tagScale) && Double.isFinite(pos.x) && Double.isFinite(pos.y);

            if (drawEdges && entity instanceof Player player
                && (!projected || pos.x < 0 || pos.x > width || pos.y < 0 || pos.y > height)) {
                if (NametagUtils.to2DPointEdge(projected, pos, worldX, worldY, worldZ, EDGE_INSET, edgeAnchor, edgeDirection)) {
                    collectEdgePlayer(player, width, height);
                }
            } else if (projected) drawTag(event, entity, shadow);
        }

        if (drawEdges) drawEdgePlayers(event, width, height, shadow);
    }

    private void collectEdgePlayer(Player player, int width, int height) {
        double horizontal = Math.abs(edgeDirection.x) / (width / 2.0 - EDGE_INSET);
        double vertical = Math.abs(edgeDirection.y) / (height / 2.0 - EDGE_INSET);
        boolean side = horizontal >= vertical;
        int edge = side ? (edgeDirection.x < 0 ? 0 : 1) : (edgeDirection.y < 0 ? 2 : 3);
        double along = side ? edgeAnchor.y / height : edgeAnchor.x / width;
        int slot = edge * EDGE_SLOTS + Math.clamp((int) (along * EDGE_SLOTS), 0, EDGE_SLOTS - 1);
        if (edgeCounts[slot]++ == 0) edgePlayers[slot] = player;
    }

    private void drawEdgePlayers(Render2DEvent event, int width, int height, boolean shadow) {
        TextRenderer text = TextRenderer.get();
        for (int slot = 0; slot < edgeCounts.length; slot++) {
            int count = edgeCounts[slot];
            if (count == 0) continue;

            int edge = slot / EDGE_SLOTS;
            double along = (slot % EDGE_SLOTS + 0.5) / EDGE_SLOTS;
            String label = switch (edge) {
                case 0 -> "< ";
                case 1 -> "> ";
                case 2 -> "^ ";
                default -> "v ";
            };
            label += count == 1 ? NametagText.shorten(edgePlayers[slot].getName().getString(), maxNameLength.get()) : count + " players";

            text.beginBig(event.graphics);
            double labelWidth = text.getWidth(label, shadow);
            double labelHeight = text.getHeight(shadow);
            double x = switch (edge) {
                case 0 -> EDGE_INSET;
                case 1 -> width - EDGE_INSET - labelWidth;
                default -> Math.clamp(width * along - labelWidth / 2, EDGE_INSET, Math.max(EDGE_INSET, width - EDGE_INSET - labelWidth));
            };
            double y = switch (edge) {
                case 2 -> EDGE_INSET;
                case 3 -> height - EDGE_INSET - labelHeight;
                default -> height * along - labelHeight / 2;
            };

            pos.set(x, y, 0);
            NametagUtils.scale = 1;
            NametagUtils.begin(pos, event.graphics);
            drawBg(0, 0, labelWidth, labelHeight);
            text.render(label, 0, 0, nameColor.get(), shadow);
            text.end();
            NametagUtils.end(event.graphics);
            renderedCount += count;
        }
    }

    private void drawTag(Render2DEvent event, Entity entity, boolean shadow) {
        switch (entity) {
            case Player player -> renderNametagPlayer(event, player, shadow);
            case ItemEntity item -> renderNametagItem(event.graphics, item.getItem(), shadow);
            case ItemFrame itemFrame -> renderNametagItem(event.graphics, itemFrame.getItem(), shadow);
            case PrimedTnt tnt -> renderTntNametag(event.graphics, ticksToTime(tnt.getFuse()), shadow);
            case MinecartTNT minecartTNT -> renderTntNametag(event.graphics, ticksToTime(minecartTNT.getFuse()), shadow);
            case LivingEntity living -> renderGenericLivingNametag(event.graphics, living, shadow);
            default -> renderGenericNametag(event.graphics, entity, shadow);
        }
        renderedCount++;
    }

    @Override
    public String getInfoString() {
        return Integer.toString(renderedCount);
    }

    private double getHeight(Entity entity) {
        double height = entity.getEyeHeight(entity.getPose());

        if (entity.getType() == EntityTypes.ITEM || entity.getType() == EntityTypes.ITEM_FRAME || entity.getType() == EntityTypes.GLOW_ITEM_FRAME)
            height += 0.2;
        else height += 0.5;

        return height;
    }

    private void renderNametagPlayer(Render2DEvent event, Player player, boolean shadow) {
        TextRenderer text = TextRenderer.get();
        NametagUtils.begin(pos, event.graphics);

        String gmText = null;
        if (displayGameMode.get()) {
            GameType gm = EntityUtils.getGameMode(player);
            gmText = gm == null ? "[BOT] " : switch (gm) {
                case SPECTATOR -> "[Sp] ";
                case SURVIVAL -> "[S] ";
                case CREATIVE -> "[C] ";
                case ADVENTURE -> "[A] ";
            };
        }

        String name;
        Color nameColor = PlayerUtils.getPlayerColor(player, this.nameColor.get());
        if (player == mc.player) name = Modules.get().get(NameProtect.class).getName(player.getName().getString());
        else name = (displayPrefix.get() ? player.getDisplayName() : player.getName()).getString();
        name = NametagText.shorten(name, maxNameLength.get());

        String healthText = null;
        Color healthColor = GREEN;
        if (displayHealth.get()) {
            float absorption = player.getAbsorptionAmount();
            int health = Math.round(player.getHealth() + absorption);
            double percentage = health / (player.getMaxHealth() + absorption);
            healthText = " " + health;
            if (percentage <= 0.333) healthColor = RED;
            else if (percentage <= 0.666) healthColor = AMBER;
        }

        String pingText = displayPing.get() ? " [" + EntityUtils.getPing(player) + "ms]" : null;
        String distText = null;
        if (displayDistance.get() && (player != mc.getCameraEntity() || Modules.get().isActive(Freecam.class))) {
            double dist = Math.round(PlayerUtils.distanceToCamera(player) * 10.0) / 10.0;
            distText = " " + dist + "m";
        }

        text.beginBig(event.graphics);
        double width = text.getWidth(name, shadow);
        if (gmText != null) width += text.getWidth(gmText, shadow);
        if (healthText != null) width += text.getWidth(healthText, shadow);
        if (pingText != null) width += text.getWidth(pingText, shadow);
        if (distText != null) width += text.getWidth(distText, shadow);

        double widthHalf = width / 2;
        double heightDown = text.getHeight(shadow);

        drawBg(-widthHalf, -heightDown, width, heightDown);

        // Render texts
        double hX = -widthHalf;
        double hY = -heightDown;

        if (gmText != null) hX = text.render(gmText, hX, hY, gamemodeColor.get(), shadow);
        hX = text.render(name, hX, hY, nameColor, shadow);

        if (healthText != null) hX = text.render(healthText, hX, hY, healthColor, shadow);
        if (pingText != null) hX = text.render(pingText, hX, hY, pingColor.get(), shadow);
        if (distText != null) {
            switch (distanceColorMode.get()) {
                case Flat -> text.render(distText, hX, hY, distanceColor.get(), shadow);
                case Gradient -> text.render(distText, hX, hY, EntityUtils.getColorFromDistance(player), shadow);
            }
        }

        text.end();

        if (displayItems.get()) {
            // Item calc
            boolean hasItems = false;
            boolean skipEmpty = ignoreEmpty.get();
            boolean showEnchants = displayEnchants.get();

            for (int i = 0; i < 6; i++) {
                ItemStack itemStack = getItem(player, i);
                equipment[i] = itemStack;
                boolean empty = itemStack.isEmpty();
                itemWidths[i] = skipEmpty && empty ? 0 : 32 + itemSpacing.get();
                enchantCounts[i] = 0;
                if (empty) continue;

                hasItems = true;
                if (showEnchants) {
                    ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(itemStack);

                    text.begin(event.graphics, 0.5 * enchantTextScale.get(), true, true);
                    int size = 0;
                    for (Holder<Enchantment> enchantment : enchantments.keySet()) {
                        if (enchantment.unwrapKey().isPresent() && !shownEnchantments.get().contains(enchantment.unwrapKey().get()))
                            continue;
                        String enchantName = Utils.getEnchantSimpleName(enchantment, enchantLength.get()) + " " + enchantments.getLevel(enchantment);
                        itemWidths[i] = Math.max(itemWidths[i], text.getWidth(enchantName, shadow));
                        size++;
                    }
                    text.end();

                    enchantCounts[i] = size;
                }
            }

            double itemsHeight = (hasItems ? 32 : 0);
            double itemWidthTotal = 0;
            for (double w : itemWidths) itemWidthTotal += w;
            double itemWidthHalf = itemWidthTotal / 2;

            double y = -heightDown - 7 - itemsHeight;
            double x = -itemWidthHalf;

            // Rendering items and enchants
            for (int i = 0; i < 6; i++) {
                ItemStack stack = equipment[i];
                if (stack.isEmpty()) {
                    x += itemWidths[i];
                    continue;
                }

                RenderUtils.drawItem(event.graphics, stack, (int) x, (int) y, 2, true, null, false);

                if (stack.isDamageableItem() && itemDurability.get() != Durability.None) {
                    text.begin(event.graphics, 0.75, false, true);

                    String damageText = switch (itemDurability.get()) {
                        case Percentage ->
                            String.format("%.0f%%", ((stack.getMaxDamage() - stack.getDamageValue()) * 100f) / stack.getMaxDamage());
                        case Total -> Integer.toString(stack.getMaxDamage() - stack.getDamageValue());
                        default -> "err";
                    };
                    Color damageColor = new Color(stack.getBarColor());

                    text.render(damageText, (int) x, (int) y, damageColor.a(255), true);
                    text.end();
                }

                if (enchantCounts[i] > 0) {
                    text.begin(event.graphics, 0.5 * enchantTextScale.get(), false, true);

                    ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack);
                    Object2IntMap<Holder<Enchantment>> enchantmentsToShow = new Object2IntOpenHashMap<>();

                    for (Holder<Enchantment> enchantment : enchantments.keySet()) {
                        if (enchantment.is(shownEnchantments.get()::contains)) {
                            enchantmentsToShow.put(enchantment, enchantments.getLevel(enchantment));
                        }
                    }

                    double aW = itemWidths[i];
                    double enchantY = 0;

                    double addY = switch (enchantPos.get()) {
                        case Above -> -((enchantmentsToShow.size() + 1) * text.getHeight(shadow));
                        case OnTop -> (itemsHeight - enchantmentsToShow.size() * text.getHeight(shadow)) / 2;
                    };

                    double enchantX;

                    for (Object2IntMap.Entry<Holder<Enchantment>> entry : Object2IntMaps.fastIterable(enchantmentsToShow)) {
                        String enchantName = Utils.getEnchantSimpleName(entry.getKey(), enchantLength.get()) + " " + entry.getIntValue();

                        Color enchantColor = WHITE;
                        if (entry.getKey().is(EnchantmentTags.CURSE)) enchantColor = RED;

                        enchantX = switch (enchantPos.get()) {
                            case Above -> x + (aW / 2) - (text.getWidth(enchantName, shadow) / 2);
                            case OnTop -> x + (aW - text.getWidth(enchantName, shadow)) / 2;
                        };

                        text.render(enchantName, enchantX, y + addY + enchantY, enchantColor, shadow);

                        enchantY += text.getHeight(shadow);
                    }

                    text.end();
                }

                x += itemWidths[i];
            }
        } else if (displayEnchants.get()) displayEnchants.set(false);

        NametagUtils.end(event.graphics);
    }

    private void renderNametagItem(GuiGraphicsExtractor graphics, ItemStack stack, boolean shadow) {
        if (stack.isEmpty()) return;

        TextRenderer text = TextRenderer.get();
        NametagUtils.begin(pos, graphics);

        String name = NametagText.shorten(Names.get(stack), maxNameLength.get());
        String count = " x" + stack.getCount();

        text.beginBig(graphics);
        double nameWidth = text.getWidth(name, shadow);
        double countWidth = text.getWidth(count, shadow);
        double heightDown = text.getHeight(shadow);

        double width = nameWidth;
        if (itemCount.get()) width += countWidth;
        double widthHalf = width / 2;

        drawBg(-widthHalf, -heightDown, width, heightDown);

        double hX = -widthHalf;
        double hY = -heightDown;

        hX = text.render(name, hX, hY, nameColor.get(), shadow);
        if (itemCount.get()) text.render(count, hX, hY, GOLD, shadow);
        text.end();

        NametagUtils.end(graphics);
    }

    private void renderGenericLivingNametag(GuiGraphicsExtractor graphics, LivingEntity entity, boolean shadow) {
        TextRenderer text = TextRenderer.get();
        NametagUtils.begin(pos, graphics);

        //Name
        String nameText = NametagText.shorten(entity.getType().getDescription().getString(), maxNameLength.get());
        nameText += " ";

        //Health
        float absorption = entity.getAbsorptionAmount();
        int health = Math.round(entity.getHealth() + absorption);
        double healthPercentage = health / (entity.getMaxHealth() + absorption);

        String healthText = String.valueOf(health);
        Color healthColor;

        if (healthPercentage <= 0.333) healthColor = RED;
        else if (healthPercentage <= 0.666) healthColor = AMBER;
        else healthColor = GREEN;

        text.beginBig(graphics);
        double nameWidth = text.getWidth(nameText, shadow);
        double healthWidth = text.getWidth(healthText, shadow);
        double heightDown = text.getHeight(shadow);

        double width = nameWidth + healthWidth;
        double widthHalf = width / 2;

        drawBg(-widthHalf, -heightDown, width, heightDown);

        double hX = -widthHalf;
        double hY = -heightDown;

        hX = text.render(nameText, hX, hY, nameColor.get(), shadow);
        text.render(healthText, hX, hY, healthColor, shadow);
        text.end();

        NametagUtils.end(graphics);
    }

    private void renderGenericNametag(GuiGraphicsExtractor graphics, Entity entity, boolean shadow) {
        TextRenderer text = TextRenderer.get();
        NametagUtils.begin(pos, graphics);

        //Name
        String nameText = NametagText.shorten(entity.getType().getDescription().getString(), maxNameLength.get());

        text.beginBig(graphics);
        double nameWidth = text.getWidth(nameText, shadow);
        double heightDown = text.getHeight(shadow);
        double widthHalf = nameWidth / 2;

        drawBg(-widthHalf, -heightDown, nameWidth, heightDown);

        double hX = -widthHalf;
        double hY = -heightDown;

        text.render(nameText, hX, hY, nameColor.get(), shadow);
        text.end();

        NametagUtils.end(graphics);
    }

    private void renderTntNametag(GuiGraphicsExtractor graphics, String fuseText, boolean shadow) {
        TextRenderer text = TextRenderer.get();
        NametagUtils.begin(pos, graphics);

        text.beginBig(graphics);
        double width = text.getWidth(fuseText, shadow);
        double heightDown = text.getHeight(shadow);

        double widthHalf = width / 2;

        drawBg(-widthHalf, -heightDown, width, heightDown);

        double hX = -widthHalf;
        double hY = -heightDown;

        text.render(fuseText, hX, hY, nameColor.get(), shadow);
        text.end();

        NametagUtils.end(graphics);
    }

    private ItemStack getItem(Player entity, int index) {
        return switch (index) {
            case 0 -> entity.getMainHandItem();
            case 1 -> entity.getItemBySlot(EquipmentSlot.HEAD);
            case 2 -> entity.getItemBySlot(EquipmentSlot.CHEST);
            case 3 -> entity.getItemBySlot(EquipmentSlot.LEGS);
            case 4 -> entity.getItemBySlot(EquipmentSlot.FEET);
            case 5 -> entity.getOffhandItem();
            default -> ItemStack.EMPTY;
        };
    }

    private void drawBg(double x, double y, double width, double height) {
        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(x - 1, y - 1, width + 2, height + 2, background.get());
        Renderer2D.COLOR.render();
    }

    public enum Position {
        Above,
        OnTop
    }

    public enum Durability {
        None,
        Total,
        Percentage
    }

    public enum DistanceColorMode {
        Gradient,
        Flat
    }

    public boolean excludeBots() {
        return ignoreBots.get();
    }

    public boolean playerNametags() {
        return isActive() && entities.get().contains(EntityTypes.PLAYER);
    }
}
