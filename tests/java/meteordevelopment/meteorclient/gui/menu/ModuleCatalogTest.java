/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.menu;

import java.util.List;

import static meteordevelopment.meteorclient.gui.menu.ModuleCatalog.Order.*;
import static meteordevelopment.meteorclient.gui.menu.ModuleCatalog.Status.*;

public final class ModuleCatalogTest {
    public static void main(String[] args) {
        var fast = new ModuleCatalog.Document("fast-place", "World", "Fast Place", "quick build", "block delay", "Place blocks more quickly");
        var speed = new ModuleCatalog.Document("speed", "Movement", "Speed", "bhop", "movement mode", "Moves faster");
        var mine = new ModuleCatalog.Document("speed-mine", "World", "Speed Mine", "mining", "block delay", "Mines quickly");
        var unused = new ModuleCatalog.Document("x", "Misc", "Extra", "", "", "speed");
        var catalog = new ModuleCatalog(List.of(unused, mine, speed, fast));

        check(keys(catalog.search("  SPEED  ", null, All, Relevance)).equals(List.of("speed", "speed-mine", "x")), "Exact match ranks first");
        check(keys(catalog.search("block delay", null, All, Name)).equals(List.of("fast-place", "speed-mine")), "Settings are searchable");
        check(keys(catalog.search("speed_mine", null, All, Relevance)).equals(List.of("speed-mine")), "Separators normalize to spaces");
        check(keys(catalog.search("bhop movement", null, All, Relevance)).equals(List.of("speed")), "Terms can match separate fields");
        check(keys(catalog.search("speed", "World", All, Relevance)).equals(List.of("speed-mine")), "Category constraint applies");
        check(catalog.search("not present", null, All, Name).isEmpty(), "Missing terms return no results");
        check(catalog.search("", null, Enabled, Name).isEmpty(), "No enabled documents initially");
        check(speed.updateState(true, true), "State transition is reported");
        check(!speed.updateState(true, true), "Unchanged state is not reported");
        check(keys(catalog.search("", null, Favorites, Name)).equals(List.of("speed")), "Favorite filter updates");
        check(keys(catalog.search("", null, Enabled, Name)).equals(List.of("speed")), "Enabled filter updates");
        speed.updateState(false, true);
        check(catalog.search("", null, Enabled, Name).isEmpty(), "Deactivation removes the match");
        check(keys(catalog.search("", null, Disabled, Category)).equals(List.of("x", "speed", "fast-place", "speed-mine")), "Category sort stays deterministic");

        var results = List.of("a", "b", "c", "d", "e");
        check(ModuleCatalog.page(results, 1, 2).entries().equals(List.of("c", "d")), "Full page");
        var last = ModuleCatalog.page(results, 99, 2);
        check(last.index() == 2 && last.first() == 4 && last.pages() == 3 && last.entries().equals(List.of("e")), "Page clamps to final partial page");
        check(ModuleCatalog.page(results, -1, 2).index() == 0, "Negative page clamps to first");
        check(ModuleCatalog.page(List.of(), 99, 2).entries().isEmpty(), "Empty result page");
        try {
            ModuleCatalog.page(results, 1, 0);
            throw new AssertionError("Zero page size accepted");
        } catch (IllegalArgumentException expected) {
            // Invalid inputs should fail before division.
        }
    }

    private static List<String> keys(List<ModuleCatalog.Hit> hits) {
        return hits.stream().map(hit -> hit.document().key).toList();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
