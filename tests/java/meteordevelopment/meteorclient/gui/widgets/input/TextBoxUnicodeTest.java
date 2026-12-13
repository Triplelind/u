package meteordevelopment.meteorclient.gui.widgets.input;

import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.gui.utils.CharFilter;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import static com.mojang.blaze3d.platform.InputConstants.*;

public final class TextBoxUnicodeTest {
    public static void main(String[] args) {
        Probe box = new Probe();
        box.theme = createTheme();
        box.width = 100;
        box.height = 20;
        box.setFocused(true);
        box.onCharTyped(new CharacterEvent(0x1f600));
        check(box.get().equals("😀") && box.cursor == 2, "typing a supplementary character");
        box.onCharTyped(new CharacterEvent('A'));
        check(box.get().equals("😀A") && box.cursor == 3, "typing after a supplementary character");
        box.onKeyRepeated(key(KEY_LEFT, 0));
        check(box.cursor == 2, "left moves to a character boundary");
        box.onKeyRepeated(key(KEY_BACKSPACE, 0));
        check(box.get().equals("A") && box.cursor == 0, "backspace removes the whole character");
        box.set("😀A");
        box.onKeyRepeated(key(KEY_RIGHT, 0));
        check(box.cursor == 2, "right moves to a character boundary");
        box.onKeyRepeated(key(KEY_LEFT, MOD_SHIFT));
        box.onCharTyped(new CharacterEvent('B'));
        check(box.get().equals("BA"), "shift-selection replaces the whole character");
        box.set("😀A");
        box.mouseOver = true;
        box.onMouseClicked(new MouseButtonEvent(1.5, 0, new MouseButtonInfo(MOUSE_BUTTON_LEFT, 0)), false);
        check(box.cursor != 1, "mouse cannot place caret inside a surrogate pair");
        var paste = WTextBox.insertFiltered("x", 1, "😀A\ud800", (text, c) -> true);
        check(paste.text().equals("x😀A") && paste.length() == 3, "paste preserves pairs and rejects isolated surrogates");
        var filtered = WTextBox.insertFiltered("", 0, "1😀2", (text, c) -> Character.isDigit(c));
        check(filtered.text().equals("12"), "paste respects character filters");
    }
    // Avoid the normal theme constructor, which requires an initialized Minecraft GPU device.
    private static TestTheme createTheme() {
        try {
            var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (TestTheme) ((sun.misc.Unsafe) field.get(null)).allocateInstance(TestTheme.class);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
    private static KeyEvent key(int key, int mods) { return new KeyEvent(key, key, mods, false); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static final class Probe extends WTextBox {
        Probe() { super("", (CharFilter) (text, c) -> true, null); }
        protected WContainer createCompletionsRootWidget() { return null; }
        protected <T extends WWidget & ICompletionItem> T createCompletionsValueWidth(String completion, boolean selected) { return null; }
    }
    private static final class TestTheme extends MeteorGuiTheme {
        @Override public double textWidth(String text, int length, boolean title) { return text.codePointCount(0, length); }
        @Override public double textHeight() { return 10; }
        @Override public double scale(double value) { return value; }
        @Override public double pad() { return 1; }
    }
}
