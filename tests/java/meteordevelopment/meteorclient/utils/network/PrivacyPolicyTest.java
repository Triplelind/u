/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.network;

import meteordevelopment.meteorclient.utils.privacy.PrivacyRedactor;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

public final class PrivacyPolicyTest {
    public static void main(String[] args) throws Exception {
        System.setProperty("user.home", "/home/privacy-fixture");
        System.setProperty("user.name", "pii-fiction");
        String input = "path=/home/privacy-fixture/demo user=pii-fiction email=example@example.test"
            + " 192.168.1.5:25565 [fe80::1%eth0] ::ffff:10.1.2.3 127.0.0.1. 12:34:56";
        String expected = "path=[home]/demo user=[username] email=[email] [ip]:25565 [[ip]] [ip] [ip]. 12:34:56";
        check(expected.equals(PrivacyRedactor.redact(input)), "redaction or diagnostic preservation failed: " + PrivacyRedactor.redact(input));

        for (String address : new String[] {"0.0.0.0", "10.0.0.5", "100.64.0.1", "127.0.0.1", "169.254.169.254",
            "172.31.255.255", "192.168.23.1", "198.18.1.1", "224.0.0.1", "::", "::1", "fc00::1", "fe80::ab", "::ffff:127.0.0.1", "2002::1"}) {
            check(!AssetNetworkPolicy.isPublic(InetAddress.ofLiteral(address)), "non-public IP accepted");
        }
        check(AssetNetworkPolicy.isPublic(InetAddress.ofLiteral("93.184.216.34")), "public IPv4 rejected");
        check(AssetNetworkPolicy.isPublic(InetAddress.ofLiteral("2600:1408:ec00:36::1736:7f24")), "global IPv6 rejected");
        for (String uri : new String[] {"file:///tmp/pack.zip", "http://127.0.0.1/pack.zip", "http://[::1]/pack.zip", "https://user@assets.example/pack.zip"}) {
            expectRejected(() -> AssetNetworkPolicy.resourcePack(URI.create(uri)));
        }
        try {
            new PublicPackConnection.PublicDns().resolve("localhost");
            throw new AssertionError("local DNS destination accepted");
        } catch (UnknownHostException expectedFailure) {
            // No connection is attempted.
        }

        check(AssetNetworkPolicy.trustedSkin(URI.create("http://textures.minecraft.net/texture/abc").toURL()).toString()
            .equals("https://textures.minecraft.net/texture/abc"), "legacy skin not upgraded");
        for (String uri : new String[] {"https://textures.minecraft.net.example/texture/abc", "https://assets.example/texture/abc",
            "https://textures.minecraft.net:8080/texture/abc", "https://user@textures.minecraft.net/texture/abc"}) {
            expectRejected(() -> AssetNetworkPolicy.trustedSkin(URI.create(uri).toURL()));
        }
        System.out.println("PRIVACY_POLICY_PASS");
    }

    private static void expectRejected(Action action) throws Exception {
        try {
            action.run();
            throw new AssertionError("unsafe URL accepted");
        } catch (IOException expected) {
            // No connection is attempted.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private interface Action {
        void run() throws Exception;
    }
}
