/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

public final class NametagTextTest {
    public static void main(String[] args) {
        check(NametagText.shorten("short", 8).equals("short"), "short name");
        check(NametagText.shorten("a very long name", 0).equals("a very long name"), "unlimited");
        check(NametagText.shorten("abcdefgh", 5).equals("ab..."), "ellipsis fits limit");
        check(NametagText.shorten("abcde", 3).equals("abc"), "very small limit");
        check(NametagText.shorten("A😀BCDE", 5).equals("A😀..."), "supplementary character split");
        check(NametagText.shorten("abcd", 4).equals("abcd"), "exact boundary");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
