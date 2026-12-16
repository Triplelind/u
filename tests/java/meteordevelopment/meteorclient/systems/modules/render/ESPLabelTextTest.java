package meteordevelopment.meteorclient.systems.modules.render;

public final class ESPLabelTextTest {
    public static void main(String[] args) {
        check(ESPLabelText.format("Zombie", 12.25, 15.2f).equals("Zombie · 4 blocks · 15 HP"), "living entity");
        check(ESPLabelText.format("Minecart", 10000, null).equals("Minecart · 100 blocks"), "nonliving entity");
        check(ESPLabelText.format("玩家", 0, Float.NaN).equals("玩家 · 0 blocks"), "unknown health and non-Latin name");
        check(ESPLabelText.format("Zombie", 1, -1f).equals("Zombie · 1 block · 0 HP"), "negative health");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
