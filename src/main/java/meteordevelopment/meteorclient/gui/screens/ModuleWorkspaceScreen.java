/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens;

import meteordevelopment.meteorclient.gui.menu.ModuleCatalog;
import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WView;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WFavorite;
import meteordevelopment.meteorclient.gui.widgets.pressable.WPressable;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.NbtUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.gui.Click;
import org.apache.commons.lang3.SystemUtils;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import static org.lwjgl.glfw.GLFW.*;
import static meteordevelopment.meteorclient.MeteorClient.mc;
import static meteordevelopment.meteorclient.utils.Utils.getWindowHeight;
import static meteordevelopment.meteorclient.utils.Utils.getWindowWidth;

public final class ModuleWorkspaceScreen extends TabScreen {
    private static final int BROWSE_PAGE_SIZE = 24;
    private final MeteorGuiTheme skin;
    private final Map<ModuleCatalog.Document, Module> modules = new IdentityHashMap<>();
    private ModuleCatalog catalog;
    private WTextBox search;
    private WDropdown<CategoryChoice> category;
    private WDropdown<ModuleCatalog.Status> status;
    private WDropdown<ModuleCatalog.Order> order;
    private WView results;
    private WLabel tally;
    private WButton previous, next;
    private int requestedPage;
    private ModuleCatalog.Page<ModuleCatalog.Hit> page;
    private boolean refresh, resetScroll;

    public ModuleWorkspaceScreen(MeteorGuiTheme theme) {
        super(theme, Tabs.get().getFirst());
        skin = theme;
    }

    @Override
    public void initWidgets() {
        Workspace panel = add(new Workspace()).top().centerX().marginTop(40).widget();
        panel.spacing = 5;

        WHorizontalList masthead = panel.add(theme.horizontalList()).expandX().widget();
        masthead.add(theme.label("Module workspace", true)).expandCellX();
        button(masthead, "Classic", () -> {
            skin.moduleWorkspace.set(false);
            tab.openScreen(theme);
        }).tooltip = "Switch to the draggable category grid.";

        WHorizontalList query = panel.add(theme.horizontalList()).expandX().widget();
        search = query.add(theme.textBox("", "Search modules or settings…")).expandX().widget();
        search.action = this::resetPage;
        button(query, "Clear", this::clearFilters);

        WHorizontalList filters = panel.add(theme.horizontalList()).expandX().widget();
        var categories = new ArrayList<CategoryChoice>();
        categories.add(new CategoryChoice("All categories", null));
        for (Category group : Modules.loopCategories()) categories.add(new CategoryChoice(group.name, group));
        category = filters.add(theme.dropdown(categories.toArray(CategoryChoice[]::new), categories.getFirst())).expandX().widget();
        status = filters.add(theme.dropdown(ModuleCatalog.Status.All)).expandX().widget();
        order = filters.add(theme.dropdown(ModuleCatalog.Order.Relevance)).expandX().widget();
        category.action = status.action = order.action = this::resetPage;

        results = panel.add(theme.view()).expandX().widget();
        results.spacing = 2;
        results.hasScrollBar = true;
        WHorizontalList footer = panel.add(theme.horizontalList()).expandX().widget();
        tally = footer.add(theme.label("")).expandCellX().widget();
        previous = button(footer, "Prev", () -> turnPage(-1));
        next = button(footer, "Next", () -> turnPage(1));
        rebuildCatalog();
        updateResults();
    }

    @Override
    protected void init() {
        super.init();
        if (catalog != null) rebuildCatalog();
    }

    private WButton button(WHorizontalList row, String title, Runnable action) {
        WButton button = row.add(theme.button(title)).widget();
        button.action = action;
        return button;
    }

    private void rebuildCatalog() {
        modules.clear();
        var documents = new ArrayList<ModuleCatalog.Document>();
        var hidden = Config.get().hiddenModules.get();
        for (Module module : Modules.get().getAll()) {
            if (hidden.contains(module)) continue;

            StringJoiner settings = new StringJoiner(" ");
            for (var group : module.settings) {
                settings.add(group.name);
                for (var setting : group) settings.add(setting.name).add(setting.title);
            }
            var doc = new ModuleCatalog.Document(module.name, module.category.name, module.title,
                String.join(" ", module.aliases), settings.toString(), module.description);
            doc.updateState(module.isActive(), module.favorite);
            modules.put(doc, module);
            documents.add(doc);
        }
        catalog = new ModuleCatalog(documents);
        refresh = true;
    }

    private void clearFilters() {
        search.set("");
        category.set(new CategoryChoice("All categories", null));
        status.set(ModuleCatalog.Status.All);
        order.set(ModuleCatalog.Order.Relevance);
        resetPage();
        search.setFocused(true);
    }

    private void turnPage(int direction) {
        if (page == null) return;
        int target = page.index() + direction;
        if (target < 0 || target >= page.pages()) return;
        requestedPage = target;
        resetScroll = true;
        refresh = true;
    }

    private void resetPage() {
        requestedPage = 0;
        resetScroll = true;
        refresh = true;
    }

    @Override
    protected void onRenderBefore(DrawContext graphics, float delta) {
        // Check external changes (keybinds, profiles, or the settings screen) before drawing.
        for (var entry : modules.entrySet()) {
            Module module = entry.getValue();
            if (entry.getKey().updateState(module.isActive(), module.favorite)
                && status.get() != ModuleCatalog.Status.All) refresh = true;
        }
        if (refresh) updateResults();
    }

    private void updateResults() {
        refresh = false;
        if (resetScroll) results.scrollToTop();
        resetScroll = false;

        Category selected = category.get().value();
        String query = search.get();
        var hits = catalog.search(query, selected == null ? null : selected.name, status.get(), order.get());
        if (!query.isBlank() && hits.size() > Config.get().moduleSearchCount.get()) {
            hits = hits.subList(0, Config.get().moduleSearchCount.get());
        }
        page = ModuleCatalog.page(hits, requestedPage, BROWSE_PAGE_SIZE);
        requestedPage = page.index();
        results.clear();
        if (page.entries().isEmpty()) {
            results.add(theme.label("No matching modules")).pad(8);
            var hint = results.add(theme.label("Try different filters or clear the search.")).padHorizontal(8).widget();
            hint.color(theme.textSecondaryColor());
        }
        for (var hit : page.entries()) addResult(modules.get(hit.document()));
        int start = page.total() == 0 ? 0 : page.first() + 1;
        tally.set(start + "-" + (page.first() + page.entries().size()) + " / " + page.total());
        previous.visible = page.index() > 0;
        next.visible = page.index() + 1 < page.pages();
    }

    private void addResult(Module module) {
        WHorizontalList row = results.add(theme.horizontalList()).expandX().widget();
        row.spacing = 2;

        if (theme.categoryIcons()) row.add(theme.item(module.category.icon)).padHorizontal(2);
        row.add(new ModuleRow(module)).expandX();

        WFavorite favorite = row.add(theme.favorite(module.favorite)).widget();
        favorite.tooltip = "Toggle favorite";
        favorite.action = () -> {
            module.favorite = favorite.checked;
            refresh = true;
        };

        button(row, "Settings", () -> openSettings(module)).tooltip = module.title + " settings";
    }

    @Override
    public boolean keyPressed(KeyInput key) {
        if (locked) return false;
        int shortcut = SystemUtils.IS_OS_MAC ? GLFW_MOD_SUPER : GLFW_MOD_CONTROL;
        if (key.key() == GLFW_KEY_F && (key.modifiers() & shortcut) != 0) {
            search.setFocused(true);
            search.setCursorMax();
            return true;
        }
        return super.keyPressed(key);
    }

    private void openSettings(Module module) {
        mc.setScreen(theme.moduleScreen(module));
    }

    @Override
    public boolean toClipboard() {
        return NbtUtils.toClipboard(Modules.get());
    }

    @Override
    public boolean fromClipboard() {
        boolean imported = NbtUtils.fromClipboard(Modules.get());
        if (imported) rebuildCatalog();
        return imported;
    }

    private record CategoryChoice(String label, Category value) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final class Workspace extends WVerticalList {
        private final Color top = new Color();
        private final Color bottom = new Color();

        @Override
        public void calculateSize() {
            super.calculateSize();
            // Keep fixed controls visible. The results alone scroll when the window gets short.
            double chrome = height - results.height;
            results.maxHeight = Math.max(theme.scale(22), getWindowHeight() - theme.scale(56) - chrome);
            super.calculateSize();
            width = Math.max(width, Math.min(theme.scale(660), getWindowWidth() - theme.scale(16)));
        }

        @Override
        protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
            double inset = theme.scale(6);
            var base = skin.backgroundColor.get();
            top.set(Math.min(255, base.r + 13), Math.min(255, base.g + 16), Math.min(255, base.b + 12), base.a);
            bottom.set(base.r * 4 / 5, base.g * 4 / 5, base.b * 4 / 5, base.a);
            renderer.quad(x - inset, y - inset, width + 2 * inset, height + 2 * inset, top, top, bottom, bottom);
            double rule = Math.max(1, theme.scale(1));
            renderer.quad(x - inset, y - inset, width + 2 * inset, rule, skin.favoriteColor.get());
        }
    }

    private final class ModuleRow extends WPressable {
        private final Module module;

        private ModuleRow(Module module) {
            this.module = module;
            tooltip = module.category.name + " · " + module.description;
        }

        @Override
        protected void onCalculateSize() {
            width = theme.scale(60);
            height = theme.textHeight() + theme.scale(8);
        }

        @Override
        protected void onPressed(int button) {
            if (button == GLFW_MOUSE_BUTTON_LEFT) module.toggle();
            else if (button == GLFW_MOUSE_BUTTON_RIGHT) openSettings(module);
        }

        @Override
        public boolean onMouseReleased(Click click) {
            if (!mouseOver) pressed = false;
            return super.onMouseReleased(click);
        }

        @Override
        protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
            var enabled = module.isActive();
            var marker = enabled ? skin.favoriteColor.get() : skin.textSecondaryColor.get();
            renderer.quad(this, enabled ? skin.accentColor.get() : skin.backgroundColor.get(pressed, mouseOver));
            renderer.quad(x + theme.scale(4), y + height / 2 - theme.scale(2), theme.scale(4), theme.scale(4), marker);

            double inset = theme.scale(13);
            double space = width - inset - theme.scale(4);
            String label = fit(module.title, space);
            renderer.text(label, x + inset, y + (height - theme.textHeight()) / 2, skin.textColor.get(), false);
        }

        private String fit(String text, double space) {
            if (theme.textWidth(text) <= space) return text;
            if (theme.textWidth("…") > space) return "";
            int length = text.length();
            while (length > 0 && theme.textWidth(text, length, false) + theme.textWidth("…") > space) {
                length = text.offsetByCodePoints(length, -1);
            }
            return text.substring(0, length) + "…";
        }
    }
}
