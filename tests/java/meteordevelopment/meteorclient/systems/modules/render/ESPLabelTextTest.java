package meteordevelopment.meteorclient.systems.modules.render;

public final class ESPLabelTextTest {
    public static void main(String[] args) {
        check(ESPLabelText.formatTracked("Player", 16, "Diamond Sword").equals("Player · 4 blocks · holding Diamond Sword"), "tracked equipment label");
        check(ESPLabelText.formatTracked("Player", 1, null).equals("Player · 1 block"), "unknown or empty equipment is omitted");
        check(ESPLabelText.formatTracked("Player", 1, "  ").equals("Player · 1 block"), "blank equipment is omitted");
        check(ESPLabelText.formatTracked("Player", 16, "Diamond Sword", "Totem of Undying", 4).equals(
            "Player · 4 blocks · holding Diamond Sword · offhand Totem of Undying · armor slots 4/4"), "tracked equipment details");
        check(ESPLabelText.formatTracked("Player", 1, null, "Shield", 2).equals(
            "Player · 1 block · offhand Shield · armor slots 2/4"), "offhand and partial armor without main hand");
        check(ESPLabelText.formatTracked("Player", 1, null, " ", 0).equals("Player · 1 block"), "empty details are omitted");
        check(ESPLabelText.format("Zombie", 12.25, 15.2f).equals("Zombie · 4 blocks · 15 HP"), "living entity");
        check(ESPLabelText.format("Minecart", 10000, null).equals("Minecart · 100 blocks"), "nonliving entity");
        check(ESPLabelText.format("玩家", 0, Float.NaN).equals("玩家 · 0 blocks"), "unknown health and non-Latin name");
        check(ESPLabelText.format("Zombie", 1, -1f).equals("Zombie · 1 block · 0 HP"), "negative health");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
