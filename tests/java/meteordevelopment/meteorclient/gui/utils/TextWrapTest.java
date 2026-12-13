package meteordevelopment.meteorclient.gui.utils;

import java.util.List;

public final class TextWrapTest {
    public static void main(String[] args) {
        check(TextWrap.wrap("abcdefghij", 4, TextWrapTest::width).equals(List.of("abcd", "efgh", "ij")), "long word must wrap without an empty first line");
        check(TextWrap.wrap("a\n\n", 4, TextWrapTest::width).equals(List.of("a", "", "")), "explicit blank lines must survive");
        check(TextWrap.wrap("A😀B", 2, TextWrapTest::width).equals(List.of("A😀", "B")), "supplementary characters must stay intact");
        check(TextWrap.wrap("😀", 0.5, TextWrapTest::width).equals(List.of("😀")), "oversized glyph must make progress");
        var words = TextWrap.wrap("one two three", 7, TextWrapTest::width);
        check(String.join("", words).equals("one two three") && words.stream().allMatch(s -> width(s) <= 7), "wrap must preserve words and stay within width");
    }
    private static double width(String text) { return text.codePointCount(0, text.length()); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
