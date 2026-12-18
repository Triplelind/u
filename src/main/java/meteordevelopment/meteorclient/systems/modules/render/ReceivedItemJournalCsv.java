/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

import java.util.List;

/** CSV for bounded historical observations, safe to paste into a spreadsheet. */
final class ReceivedItemJournalCsv {
    private static final int MAX_CELL_CODE_POINTS = 128;

    private ReceivedItemJournalCsv() {}

    static String build(String dimension, List<ReceivedItemJournal.Event> events, long now) {
        if (events == null || events.size() > ReceivedItemJournal.MAX_HISTORY) {
            throw new IllegalArgumentException("Invalid journal export");
        }
        StringBuilder csv = new StringBuilder();
        row(csv, "event", "dimension", "source", "x", "y", "z", "item_id", "item_name",
            "before", "observed_count", "age_seconds");
        for (var event : events) {
            var observation = event.observation();
            var key = observation.key();
            var pos = key.pos();
            long age = Math.max(0, now - event.observedAt()) / 1_000_000_000L;
            row(csv, event.kind().name(), dimension, key.source().name(), pos.getX(), pos.getY(), pos.getZ(),
                key.itemId(), observation.itemName(), event.before(), event.after(), age);
        }
        return csv.toString();
    }

    private static void row(StringBuilder out, Object... values) {
        for (int i = 0; i < values.length; i++) {
            if (i != 0) out.append(',');
            appendCell(out, values[i]);
        }
        out.append("\r\n");
    }

    private static void appendCell(StringBuilder out, Object value) {
        if (value == null) return;
        if (value instanceof Number number) {
            out.append(number);
            return;
        }
        String clean = safeText(value.toString());
        out.append('"');
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            if (c == '"') out.append('"');
            out.append(c);
        }
        out.append('"');
    }

    private static String safeText(String value) {
        StringBuilder result = new StringBuilder();
        value.codePoints().limit(MAX_CELL_CODE_POINTS).forEach(cp ->
            result.appendCodePoint(Character.isISOControl(cp) ? ' ' : cp));
        int offset = 0;
        while (offset < result.length() && Character.isWhitespace(result.codePointAt(offset))) {
            offset += Character.charCount(result.codePointAt(offset));
        }
        if (offset < result.length()) {
            int first = result.codePointAt(offset);
            if (first == '=' || first == '+' || first == '-' || first == '@') result.insert(0, '\'');
        }
        return result.toString();
    }
}
