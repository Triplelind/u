/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.entity.SignText;

public final class SignPreviewTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        SignText front = SignText.EMPTY.asMutable()
            .setLine(0, Component.literal(" \t"))
            .setLine(1, Component.literal("Private\n route"), Component.literal("Filtered route"))
            .setLine(2, Component.literal("another line"))
            .asImmutable();
        SignText back = SignText.EMPTY.asMutable()
            .setLine(0, Component.literal("Exit"), Component.empty())
            .asImmutable();
        check("Front: Private route  ·  Back: Exit".equals(SignPreview.label(front, back, false)),
            "retain both faces and use the first nonblank line on each");
        check("Front: Filtered route".equals(SignPreview.label(front, back, true)),
            "use filtered text exclusively, even when filtering removes a face");
        check("Back: Exit".equals(SignPreview.label(SignText.EMPTY, back, false)), "correctly identify a back-only sign");
        check(SignPreview.label(SignText.EMPTY, SignText.EMPTY, false) == null, "empty signs do not add label clutter");
        SignText unicode = SignText.EMPTY.asMutable().setLine(0, Component.literal("😀".repeat(29))).asImmutable();
        check(("Front: " + "😀".repeat(28) + "…").equals(SignPreview.label(unicode, SignText.EMPTY, false)),
            "preview truncates by code point without splitting supplementary characters");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
