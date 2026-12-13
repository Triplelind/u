package meteordevelopment.meteorclient.gui.widgets.containers;

public class WindowAnimationTest {
    private static void near(double actual, double expected) {
        if (Math.abs(actual - expected) > 1e-9) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        near(WindowAnimation.advance(0, true, 0), 0);
        near(WindowAnimation.advance(0, true, 0.12), 0.5);
        near(WindowAnimation.advance(0, true, 0.24), 1);
        near(WindowAnimation.advance(1, false, 0.12), 0.5);
        near(WindowAnimation.advance(0.5, false, 0.12), 0);
        near(WindowAnimation.advance(0.5, true, Double.NaN), 0.5);
        near(WindowAnimation.eased(0.25), 0.15625);
        near(WindowAnimation.eased(0.5), 0.5);
        near(WindowAnimation.eased(0.75), 0.84375);
        near(WindowAnimation.eased(-1), 0);
        near(WindowAnimation.eased(2), 1);
        double progress = WindowAnimation.advance(0, true, 0.08);
        near(WindowAnimation.advance(progress, false, 0.04), 1.0 / 6.0);
        System.out.println("Window animation checks passed");
    }
}
