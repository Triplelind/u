/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.world.level.block.entity.SignText;

/** A compact plain-text preview of the first nonblank line on each received sign face. */
final class SignPreview {
    private static final int MAX_FACE_CODE_POINTS = 28;

    static String label(SignText front, SignText back, boolean filtered) {
        String first = preview(front, filtered);
        String second = preview(back, filtered);
        if (first == null) return second == null ? null : "Back: " + second;
        return second == null ? "Front: " + first : "Front: " + first + "  ·  Back: " + second;
    }

    private static String preview(SignText text, boolean filtered) {
        for (var message : text.getMessages(filtered)) {
            String raw = message.getString();
            StringBuilder line = new StringBuilder();
            int count = 0;
            boolean space = false;
            for (int offset = 0; offset < raw.length();) {
                int point = raw.codePointAt(offset);
                offset += Character.charCount(point);
                if (Character.isWhitespace(point) || Character.isSpaceChar(point) || Character.isISOControl(point)) {
                    space = count > 0;
                    continue;
                }
                if (point == 0x061c || point == 0x200e || point == 0x200f || (point >= 0x202a && point <= 0x202e)
                    || (point >= 0x2066 && point <= 0x2069)) continue;
                if (count + (space ? 2 : 1) > MAX_FACE_CODE_POINTS) {
                    line.append('…');
                    break;
                }
                if (space) {
                    line.append(' ');
                    count++;
                    space = false;
                }
                line.appendCodePoint(point);
                count++;
            }
            if (!line.isEmpty()) return line.toString();
        }
        return null;
    }
}
