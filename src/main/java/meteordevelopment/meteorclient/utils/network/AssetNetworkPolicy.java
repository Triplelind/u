/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.network;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Set;

public final class AssetNetworkPolicy {
    private static final Set<String> SKIN_HOSTS = Set.of("textures.minecraft.net", "skins.minecraft.net");

    private AssetNetworkPolicy() {}

    public static URL trustedSkin(URL url) throws IOException {
        URI uri = validatedHttp(toUri(url));
        if (!SKIN_HOSTS.contains(uri.getHost().toLowerCase(java.util.Locale.ROOT)) || uri.getPort() != -1 && uri.getPort() != 443) {
            throw new IOException("Skin URL is not on a trusted Mojang host");
        }
        if ("https".equalsIgnoreCase(uri.getScheme())) return uri.toURL();

        // Mojang texture properties can contain legacy HTTP URLs. Never make that HTTP request.
        return URI.create("https:" + uri.getRawSchemeSpecificPart()).toURL();
    }

    static URI toUri(URL url) throws IOException {
        try {
            return url.toURI();
        } catch (URISyntaxException ignored) {
            throw new IOException("Invalid asset URL");
        }
    }

    static URI validatedHttp(URI uri) throws IOException {
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())
            || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IOException("Invalid HTTP asset destination");
        }
        return uri;
    }

    static URI resourcePack(URI uri) throws IOException {
        validatedHttp(uri);
        InetAddress literal;
        try {
            literal = InetAddress.ofLiteral(uri.getHost());
        } catch (IllegalArgumentException hostname) {
            return uri; // Apache validates every resolved address before connecting.
        }
        if (!isPublic(literal)) throw new IOException("Resource pack destination is not public");
        return uri;
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
            || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;

        try {
            if (NetworkInterface.getByInetAddress(address) != null) return false;
        } catch (SocketException unavailable) {
            return false;
        }

        byte[] bytes = address.getAddress();
        int first = bytes[0] & 255;
        int second = bytes[1] & 255;
        int third = bytes[2] & 255;
        if (bytes.length == 4) {
            return first != 0 && first < 224
                && !(first == 100 && second >= 64 && second <= 127)
                && !(first == 192 && second == 0 && (third == 0 || third == 2))
                && !(first == 192 && second == 88 && third == 99)
                && !(first == 198 && (second == 18 || second == 19 || second == 51 && third == 100))
                && !(first == 203 && second == 0 && third == 113);
        }

        // Only global unicast IPv6, excluding documentation and transition ranges.
        return (first & 0xe0) == 0x20 && !(first == 0x20 && second == 0x02)
            && !(first == 0x20 && second == 0x01 && (third < 2 || third == 0x0d && (bytes[3] & 255) == 0xb8))
            && !(first == 0x3f && (second & 0xf0) == 0xf0);
    }
}
