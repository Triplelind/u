package meteordevelopment.meteorclient.utils.misc;

import org.meteordev.starscript.Starscript;
import org.meteordev.starscript.compiler.Compiler;
import org.meteordev.starscript.compiler.Parser;
import org.meteordev.starscript.value.ValueMap;

public final class ClientBrandingTest {
    public static void main(String[] args) throws Exception {
        Starscript script = new Starscript();
        ValueMap client = new ValueMap().set("name", "U").set("version", "26.4");
        MeteorStarscript.registerClientAliases(script, client);
        check(evaluate(script, "{u.name} {u.version}").equals("U 26.4"), "new U script alias");
        check(evaluate(script, "{meteor.name} {meteor.version}").equals("U 26.4"), "existing Meteor script alias");
        client.set("version", "next");
        check(evaluate(script, "{u.version} {meteor.version}").equals("next next"), "both aliases use the same map");

        Class<?> option = Class.forName("meteordevelopment.meteorclient.gui.tabs.builtin.GuiTab$ThemeOption");
        var constructor = option.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        Object builtIn = constructor.newInstance("Meteor");
        Object addon = constructor.newInstance("Example Theme");
        check(builtIn.toString().equals("Project U"), "built-in theme label");
        check(addon.toString().equals("Example Theme"), "addon theme label");
        var name = option.getDeclaredMethod("name");
        name.setAccessible(true);
        check(name.invoke(builtIn).equals("Meteor"), "saved theme identifier stays compatible");
    }
    private static String evaluate(Starscript script, String expression) {
        return script.run(Compiler.compile(Parser.parse(expression))).toString();
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
