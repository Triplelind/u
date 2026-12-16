/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.network;

import java.util.Locale;
import java.util.Set;

/** Controls headers forwarded to resource-pack hosts; the host still sees the URL and IP. */
public final class PackRequestPrivacy {
    private static final Set<String> SAFE_HEADERS = Set.of(
        "x-minecraft-version", "x-minecraft-version-id", "x-minecraft-pack-format"
    );
    private static volatile boolean enabled;

    private PackRequestPrivacy() {}

    public static void setEnabled(boolean value) { enabled = value; }
    static boolean enabled() { return enabled; }

    static boolean mayForward(String header, boolean protectIdentity) {
        return !protectIdentity || SAFE_HEADERS.contains(header.toLowerCase(Locale.ROOT));
    }
}
