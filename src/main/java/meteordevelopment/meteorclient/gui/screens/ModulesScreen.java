/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens;

import com.mojang.datafixers.util.Pair;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.gui.themes.meteor.widgets.pressable.WMeteorButton;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.gui.utils.Cell;
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer;
import meteordevelopment.meteorclient.gui.widgets.containers.WSection;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WWindow;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.NbtUtils;
import meteordevelopment.meteorclient.utils.misc.input.Input;
import meteordevelopment.meteorclient.utils.render.DisplayItemUtils;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.item.Items;
import org.apache.commons.lang3.SystemUtils;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.mojang.blaze3d.platform.InputConstants.*;
import static meteordevelopment.meteorclient.utils.Utils.getWindowHeight;
import static meteordevelopment.meteorclient.utils.Utils.getWindowWidth;

public class ModulesScreen extends TabScreen {
    private WCategoryController controller;
    private WWindow searchWindow;
    private WTextBox searchTextBox;

    public ModulesScreen(GuiTheme theme) {
        super(theme, Tabs.get().getFirst());
    }

    @Override
    public boolean showTopBar() {
        return !(theme instanceof MeteorGuiTheme);
    }

    @Override
    public void initWidgets() {
        controller = add(new WCategoryController()).top().widget();

        // Help
        if (theme.modulesHelpText()) {
            WVerticalList help = add(theme.verticalList()).pad(4).bottom().widget();
            help.add(theme.label("Left click - Toggle module"));
            help.add(theme.label("Right click - Open module settings"));
        }
    }

    @Override
    protected void init() {
        super.init();
        controller.refresh();
    }

    // Category

    protected WWindow createCategory(WContainer c, Category category, List<Module> moduleList) {
        WWindow w = theme.window(category.name);
        w.id = showTopBar() ? category.name : "classic-panel-" + category.name;
        w.compactHeader = !showTopBar();
        w.padding = 0;
        w.spacing = 0;

        if (theme.categoryIcons()) {
            w.beforeHeaderInit = wContainer -> wContainer.add(theme.item(category.icon.get())).pad(2);
        }

        c.add(w);
        w.view.scrollOnlyWhenMouseOver = true;
        w.view.hasScrollBar = true;
        w.view.spacing = 0;

        for (Module module : moduleList) {
            w.add(theme.module(module)).expandX();
        }

        return w;
    }

    private WWindow createHub(WContainer c, MeteorGuiTheme skin) {
        WWindow w = theme.window("Hub");
        w.id = "navigation-hub";
        w.compactHeader = true;
        w.padding = 0;
        w.spacing = 0;
        c.add(w);
        w.view.spacing = 0;
        w.view.scrollOnlyWhenMouseOver = true;
        for (Tab destination : Tabs.get()) {
            var button = w.add(navigationButton(destination.name)).expandX().widget();
            button.action = () -> destination.openScreen(theme);
        }
        var palette = w.add(navigationButton("Classic colors")).expandX().widget();
        palette.tooltip = "Apply the blue and charcoal menu colors.";
        palette.action = skin::applyClassicPalette;
        var reset = w.add(navigationButton("Reset layout")).expandX().widget();
        reset.tooltip = "Restore the category panel positions.";
        reset.action = () -> {
            for (WWindow window : controller.windows) {
                if (window.id == null) continue;
                var config = theme.getWindowConfig(window.id);
                config.x = -1;
                config.y = -1;
            }
            tab.openScreen(theme);
        };
        var workspace = w.add(navigationButton("Workspace")).expandX().widget();
        workspace.action = () -> {
            skin.classicPanels.set(false);
            tab.openScreen(theme);
        };
        return w;
    }

    private WMeteorButton navigationButton(String title) {
        return new WMeteorButton(title, null) {
            @Override
            public double pad() {
                return theme.scale(1);
            }
        };
    }

    // Search

    protected void createSearchW(WContainer w, String text) {
        if (!text.isEmpty()) {
            // Titles
            List<Pair<Module, String>> modules = Modules.get().searchTitles(text);

            if (!modules.isEmpty()) {
                WSection section = w.add(theme.section("Modules")).expandX().widget();
                section.spacing = 0;

                int count = 0;
                for (Pair<Module, String> p : modules) {
                    if (count >= Config.get().moduleSearchCount.get() || count >= modules.size()) break;
                    section.add(theme.module(p.getFirst(), p.getSecond())).expandX();
                    count++;
                }
            }

            // Settings
            Set<Module> settings = Modules.get().searchSettingTitles(text);

            if (!settings.isEmpty()) {
                WSection section = w.add(theme.section("Settings")).expandX().widget();
                section.spacing = 0;

                int count = 0;
                for (Module module : settings) {
                    if (count >= Config.get().moduleSearchCount.get() || count >= settings.size()) break;
                    section.add(theme.module(module)).expandX();
                    count++;
                }
            }
        }
    }

    protected WWindow createSearch(WContainer c) {
        WWindow w = theme.window("Search");
        w.id = showTopBar() ? "search" : "classic-panel-search";
        w.compactHeader = !showTopBar();
        searchWindow = w;

        if (theme.categoryIcons()) {
            w.beforeHeaderInit = wContainer -> wContainer.add(theme.item(DisplayItemUtils.toStack(Items.COMPASS))).pad(2);
        }

        c.add(w);
        w.view.scrollOnlyWhenMouseOver = true;
        w.view.hasScrollBar = false;
        w.view.maxHeight -= 20;

        WVerticalList l = theme.verticalList();

        WTextBox text = w.add(theme.textBox("", "Search modules...")).minWidth(140).expandX().widget();
        text.setFocused(true);
        searchTextBox = text;
        text.action = () -> {
            l.clear();
            createSearchW(l, text.get());
        };

        w.add(l).expandX();
        createSearchW(l, text.get());

        return w;
    }

    @Override
    public boolean keyPressed(@NonNull KeyEvent input) {
        if (locked) return false;

        boolean ctrl = SystemUtils.IS_OS_MAC
            ? Input.modsMatch(input.modifiers(), MOD_SUPER)
            : Input.modsMatch(input.modifiers(), MOD_CONTROL);

        if (ctrl && input.key() == KEY_F) {
            if (searchWindow != null) searchWindow.setExpanded(true);
            if (searchTextBox != null) {
                searchTextBox.setFocused(true);
                searchTextBox.setCursorMax();
            }

            return true;
        }

        return super.keyPressed(input);
    }

    // Favorites

    protected Cell<WWindow> createFavorites(WContainer c) {
        boolean hasFavorites = Modules.get().getAll().stream().anyMatch(module -> module.favorite);
        if (!hasFavorites) return null;

        WWindow w = theme.window("Favorites");
        w.id = showTopBar() ? "favorites" : "classic-panel-favorites";
        w.compactHeader = !showTopBar();
        w.padding = 0;
        w.spacing = 0;

        if (theme.categoryIcons()) {
            w.beforeHeaderInit = wContainer -> wContainer.add(theme.item(DisplayItemUtils.toStack(Items.NETHER_STAR))).pad(2);
        }

        Cell<WWindow> cell = c.add(w);
        w.view.scrollOnlyWhenMouseOver = true;
        w.view.hasScrollBar = false;
        w.view.spacing = 0;

        createFavoritesW(w);
        return cell;
    }

    protected boolean createFavoritesW(WWindow w) {
        List<Module> modules = new ArrayList<>();

        for (Module module : Modules.get().getAll()) {
            if (module.favorite) {
                modules.add(module);
            }
        }

        modules.sort((o1, o2) -> String.CASE_INSENSITIVE_ORDER.compare(o1.name, o2.name));

        for (Module module : modules) {
            w.add(theme.module(module)).expandX();
        }

        return !modules.isEmpty();
    }

    @Override
    public boolean toClipboard() {
        return NbtUtils.toClipboard(Modules.get());
    }

    @Override
    public boolean fromClipboard() {
        return NbtUtils.fromClipboard(Modules.get());
    }

    @Override
    public void reload() {
    }

    // Stuff

    protected class WCategoryController extends WContainer {
        public final List<WWindow> windows = new ArrayList<>();
        private Cell<WWindow> favorites;
        private int columns = 1;
        private double columnWidth;

        @Override
        public void init() {
            List<Module> moduleList = new ArrayList<>();
            List<Category> categories = new ArrayList<>();
            Modules.loopCategories().forEach(categories::add);
            if (!showTopBar()) {
                List<Category> preferred = List.of(Categories.Movement, Categories.Player, Categories.Render, Categories.World, Categories.Combat, Categories.Misc);
                categories.sort(java.util.Comparator.comparingInt(category -> {
                    int index = preferred.indexOf(category);
                    return index < 0 ? preferred.size() : index;
                }));
            }
            boolean hubAdded = false;
            for (Category category : categories) {
                for (Module module : Modules.get().getGroup(category)) {
                    if (!Config.get().hiddenModules.get().contains(module)) {
                        moduleList.add(module);
                    }
                }

                // Ensure empty categories are not shown
                if (!moduleList.isEmpty()) {
                    windows.add(createCategory(this, category, moduleList));
                    moduleList.clear();
                }
                if (category == Categories.World && theme instanceof MeteorGuiTheme skin) {
                    windows.add(createHub(this, skin));
                    hubAdded = true;
                }
            }

            if (!hubAdded && theme instanceof MeteorGuiTheme skin) windows.add(createHub(this, skin));
            windows.add(createSearch(this));

            refresh();
        }

        protected void refresh() {
            if (favorites == null) {
                favorites = createFavorites(this);
                if (favorites != null) windows.add(favorites.widget());
            } else {
                favorites.widget().clear();

                if (!createFavoritesW(favorites.widget())) {
                    remove(favorites);
                    windows.remove(favorites.widget());
                    favorites = null;
                }
            }
        }

        @Override
        public void calculateSize() {
            // Restore the normal limit when the screen grows or the number of windows changes.
            for (Cell<?> cell : cells) {
                WWindow window = (WWindow) cell.widget();
                window.view.maxHeight = Math.max(1, getWindowHeight() - theme.scale(128) - (window == searchWindow ? theme.scale(20) : 0));
            }
            super.calculateSize();

            double pad = theme.scale(4);
            // Scrollbars can increase a column's width, so calculate again after limiting heights.
            for (int pass = 0; pass < 3; pass++) {
                columnWidth = preferredColumnWidth();
                columns = Math.max(1, Math.min(cells.size(), (int) ((getWindowWidth() - pad) / (columnWidth + pad))));
                int rows = (cells.size() + columns - 1) / columns;
                if (rows <= 1) break;
                double rowHeight = Math.max(theme.scale(48), (getWindowHeight() - theme.scale(showTopBar() ? 104 : 54) - pad * (rows - 1)) / rows);
                int searchRow = -1;
                for (int i = 0; i < cells.size(); i++) {
                    if (cells.get(i).widget() == searchWindow) searchRow = i / columns;
                }
                boolean compact = getWindowHeight() < theme.scale(300) && rows > 1 && searchRow >= 0;
                double searchRowHeight = rowHeight;
                if (compact) {
                    double available = getWindowHeight() - theme.scale(showTopBar() ? 88 : 54) - pad * (rows - 1);
                    searchRowHeight = Math.max(theme.scale(64), available / rows);
                    rowHeight = Math.max(theme.scale(32), (available - searchRowHeight) / (rows - 1));
                }
                for (int i = 0; i < cells.size(); i++) {
                    Cell<?> cell = cells.get(i);
                    WWindow window = (WWindow) cell.widget();
                    double frameHeight = window.height - window.view.height;
                    double limit = compact && i / columns == searchRow ? searchRowHeight : rowHeight;
                    window.view.maxHeight = Math.max(1, Math.min(window.view.maxHeight, limit - frameHeight));
                }
                super.calculateSize();
            }
            columnWidth = preferredColumnWidth();
            columns = Math.max(1, Math.min(cells.size(), (int) ((getWindowWidth() - pad) / (columnWidth + pad))));
        }

        private double preferredColumnWidth() {
            boolean compact = (!showTopBar() || getWindowHeight() < theme.scale(300)) && cells.size() > 1;
            return cells.stream()
                .filter(cell -> !compact || cell.widget() != searchWindow)
                .mapToDouble(cell -> cell.widget().width).max().orElse(0);
        }

        @Override
        protected void onCalculateWidgetPositions() {
            double pad = theme.scale(4);
            double groupWidth = columns * columnWidth + (columns - 1) * pad;
            double startX = showTopBar() ? Math.max(pad, (getWindowWidth() - groupWidth) / 2) : pad;
            double x = startX;
            double y = showTopBar() ? Math.max(this.y, theme.scale(40)) : pad;
            double rowHeight = 0;
            int column = 0;

            for (Cell<?> cell : cells) {
                if (column == columns) {
                    x = startX;
                    y += rowHeight + pad;
                    rowHeight = 0;
                    column = 0;
                }

                cell.x = Math.max(0, Math.min(x, getWindowWidth() - columnWidth));
                cell.y = y;
                cell.width = columnWidth;
                cell.height = cell.widget().height;
                cell.expandWidgetX();
                cell.alignWidget();

                x += columnWidth + pad;
                rowHeight = Math.max(rowHeight, cell.height);
                column++;
            }
        }
    }
}
