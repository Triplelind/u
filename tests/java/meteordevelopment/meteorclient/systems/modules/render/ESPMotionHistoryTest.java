package meteordevelopment.meteorclient.systems.modules.render;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ESPMotionHistoryTest {
    private static final long SECOND = 1_000_000_000L;

    public static void main(String[] args) {
        UUID id = UUID.randomUUID();
        ESPMotionHistory history = new ESPMotionHistory();
        tick(history, id, 0, 0, 3 * SECOND);
        tick(history, id, SECOND / 10, 0.04, 3 * SECOND);
        check(points(history, id).size() == 1, "stationary jitter is not recorded");
        tick(history, id, SECOND / 5, 0.2, 3 * SECOND);
        check(points(history, id).size() == 2, "movement is recorded");
        tick(history, id, SECOND / 3, 20, 3 * SECOND);
        check(points(history, id).size() == 1 && points(history, id).getFirst().x() == 20, "large visible jump breaks the trail");
        tick(history, id, 4 * SECOND, 20.3, 3 * SECOND);
        check(points(history, id).size() == 1, "old positions expire");
        history.beginUpdate(5 * SECOND, 3 * SECOND);
        history.endUpdate();
        check(points(history, id).isEmpty(), "untracked entity is removed");

        tickTarget(history, id, 6 * SECOND, 0, 0, false);
        tickTarget(history, id, 6 * SECOND + 10_000_000, 0.2, 0.2, false);
        tickTarget(history, id, 6 * SECOND + 20_000_000, 2, 20, true);
        check(points(history, id).isEmpty(), "large interpolated server correction clears the trail");
        tickTarget(history, id, 6 * SECOND + 40_000_000, 10, 20, true);
        check(points(history, id).isEmpty(), "correction interpolation is not recorded");
        tickTarget(history, id, 6 * SECOND + 60_000_000, 19.7, 20, true);
        check(points(history, id).size() == 1 && points(history, id).getFirst().x() == 19.7, "recording resumes near correction target");
        tickTarget(history, id, 7 * SECOND, 20.2, 20.2, false);
        tickTarget(history, id, 7 * SECOND + 20_000_000, 21, 50, true);
        tickTarget(history, id, 8 * SECOND + 30_000_000, 25, 50, true);
        check(points(history, id).size() == 1 && points(history, id).getFirst().x() == 25, "correction wait is bounded");
        history.clear();

        long now = 0;
        for (int i = 0; i < 150; i++) tick(history, id, now += 10_000_000, i * 0.1, 60 * SECOND);
        check(points(history, id).size() == 120, "per-entity points are bounded");
        history.clear();
        history.beginUpdate(0, SECOND);
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 140; i++) { UUID next = UUID.randomUUID(); ids.add(next); history.observe(next, i, 0, 0); }
        history.endUpdate();
        check(points(history, ids.get(127)).size() == 1 && points(history, ids.get(128)).isEmpty(), "entity count is bounded");
        history.remove(ids.getFirst());
        check(points(history, ids.getFirst()).isEmpty(), "explicit removal clears history");
        check(ESPMotionHistory.alpha(200, 0, SECOND / 2, SECOND) == 100, "linear fade");
        check(ESPMotionHistory.alpha(200, 0, SECOND, SECOND) == 0, "expired point is transparent");
        check(ESPMotionHistory.alpha(200, 0, 0, 0) == 0, "zero duration is safe");
    }

    private static void tick(ESPMotionHistory history, UUID id, long now, double x, long age) {
        history.beginUpdate(now, age);
        history.observe(id, x, 0, 0);
        history.endUpdate();
    }

    private static void tickTarget(ESPMotionHistory history, UUID id, long now, double x, double target, boolean interpolating) {
        history.beginUpdate(now, 3 * SECOND);
        history.observe(id, x, 0, 0, target, 0, 0, interpolating);
        history.endUpdate();
    }

    private static List<ESPMotionHistory.Point> points(ESPMotionHistory history, UUID id) {
        var result = new ArrayList<ESPMotionHistory.Point>();
        history.points(id).forEach(result::add);
        return result;
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
