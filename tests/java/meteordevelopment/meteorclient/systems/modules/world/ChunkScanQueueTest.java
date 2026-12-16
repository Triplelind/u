package meteordevelopment.meteorclient.systems.modules.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ChunkScanQueueTest {
    public static void main(String[] args) {
        fairProgressAndInvalidation();
        replacementAndRemoval();
        budgetValidation();
    }

    private static void fairProgressAndInvalidation() {
        var queue = new ChunkScanQueue<Integer, Counter>(2048);
        var complete = new HashMap<Integer, Integer>();
        var generation = new int[80];
        for (int key = 0; key < 80; key++) queue.schedule(key);
        queue.schedule(1);
        check(queue.size() == 80, "duplicate schedules are coalesced");

        // One chunk changes every tick while 79 other full scans are waiting.
        for (int tick = 0; tick < 75; tick++) {
            generation[0]++;
            complete.remove(0);
            queue.invalidate(0);
            int used = queue.run(8192, key -> new Counter(6000, generation[key]),
                (key, work) -> complete.put(key, work.generation));
            check(used > 0 && used <= 8192, "the total tick budget is respected");
        }
        for (int key = 1; key < 80; key++) check(complete.containsKey(key), "changing chunk must not starve chunk " + key);
        while (queue.size() > 0) queue.run(8192, key -> new Counter(6000, generation[key]),
            (key, work) -> complete.put(key, work.generation));
        check(complete.get(0) == generation[0], "only the latest scan of a changing chunk is published");
    }

    private static void replacementAndRemoval() {
        var queue = new ChunkScanQueue<String, Counter>(100);
        var done = new HashMap<String, Integer>();
        var order = new ArrayList<String>();
        queue.schedule("old"); queue.schedule("keep"); queue.schedule("unloaded");
        queue.run(300, key -> new Counter(250, 1), (key, work) -> { done.put(key, work.generation); order.add(key); });
        queue.invalidate("old");
        queue.retain(key -> !key.equals("unloaded"));
        while (queue.size() > 0) queue.run(250, key -> new Counter(250, 2), (key, work) -> {
            done.put(key, work.generation); order.add(key);
        });
        check(done.equals(Map.of("keep", 1, "old", 2)), "unchanged scan resumes; replacement restarts; unloaded scan vanishes");
        check(order.equals(List.of("keep", "old")), "invalidated work returns at the back of the queue");
        queue.schedule("remove");
        queue.run(100, key -> new Counter(250, 1), (key, work) -> { throw new AssertionError(); });
        queue.remove("remove");
        check(queue.size() == 0 && !queue.contains("remove"), "remove clears partial state");
        queue.schedule("clear");
        queue.run(100, key -> new Counter(250, 1), (key, work) -> { throw new AssertionError(); });
        queue.clear();
        queue.schedule("clear");
        queue.run(100, key -> new Counter(100, 2), (key, work) -> done.put(key, work.generation));
        check(done.get("clear") == 2, "world reset cannot resume an old scan");
    }

    private static void budgetValidation() {
        var queue = new ChunkScanQueue<Integer, Counter>(3);
        queue.schedule(1);
        check(queue.run(0, key -> new Counter(1, 0), (key, work) -> {}) == 0 && queue.size() == 1, "zero budget defers work");
        var allowances = new ArrayList<Integer>();
        var completed = new ArrayList<Integer>();
        int used = queue.run(10, key -> new Counter(8, 0) {
            @Override public int step(int budget) { allowances.add(budget); return super.step(budget); }
        }, (key, work) -> completed.add(key));
        check(used == 8 && allowances.equals(List.of(3, 3, 3)) && completed.equals(List.of(1)),
            "slices are capped and unused budget is returned");
        try { new ChunkScanQueue<Integer, Counter>(0); throw new AssertionError("invalid quantum"); }
        catch (IllegalArgumentException expected) { }
    }

    private static class Counter implements ChunkScanQueue.Work {
        int remaining;
        final int generation;
        Counter(int remaining, int generation) { this.remaining = remaining; this.generation = generation; }
        @Override public int step(int budget) { int used = Math.min(remaining, budget); remaining -= used; return used; }
        @Override public boolean done() { return remaining == 0; }
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
}
