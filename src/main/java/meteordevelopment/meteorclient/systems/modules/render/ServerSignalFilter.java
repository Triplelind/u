/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import java.util.List;

final class ServerSignalFilter {
    private ServerSignalFilter() {}

    static boolean matches(List<String> filter, String value, boolean vanillaNamespace) {
        boolean hasEntries = false;
        for (String entry : filter) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) continue;
            hasEntries = true;
            if (trimmed.equals(value) || (vanillaNamespace && !trimmed.contains(":") && ("minecraft:" + trimmed).equals(value))) return true;
        }
        return !hasEntries;
    }
}
