package meteordevelopment.meteorclient.gui.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/** Wraps text without losing characters or splitting UTF-16 surrogate pairs. */
public final class TextWrap {
    private TextWrap() {}

    public static List<String> wrap(String text, double maxWidth, ToDoubleFunction<String> measure) {
        List<String> result = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            if (paragraph.isEmpty() || maxWidth <= 0) {
                result.add(paragraph);
                continue;
            }

            int start = 0;
            while (start < paragraph.length()) {
                int low = 0, high = paragraph.codePointCount(start, paragraph.length());
                while (low < high) {
                    int middle = (low + high + 1) >>> 1;
                    int end = paragraph.offsetByCodePoints(start, middle);
                    if (measure.applyAsDouble(paragraph.substring(start, end)) <= maxWidth) low = middle;
                    else high = middle - 1;
                }

                // A glyph wider than the available width still has to make progress.
                int end = paragraph.offsetByCodePoints(start, Math.max(1, low));
                if (end < paragraph.length()) {
                    int lastBreak = -1;
                    for (int i = start; i < end;) {
                        int cp = paragraph.codePointAt(i);
                        int next = i + Character.charCount(cp);
                        if (i > start && Character.isWhitespace(cp)) lastBreak = next;
                        i = next;
                    }
                    if (lastBreak > start) end = lastBreak;
                }

                result.add(paragraph.substring(start, end));
                start = end;
            }
        }
        return result;
    }
}
