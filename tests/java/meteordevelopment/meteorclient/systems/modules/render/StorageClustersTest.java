package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

public final class StorageClustersTest {
    private static final Comparator<StorageClusters.Group> ORDER = Comparator.comparingInt(StorageClusters.Group::blocks).reversed()
        .thenComparingDouble(StorageClusters.Group::x).thenComparingDouble(StorageClusters.Group::y).thenComparingDouble(StorageClusters.Group::z);

    public static void main(String[] args) {
        var mutable = new BlockPos.MutableBlockPos(-1, 20, 0);
        var scan = new StorageClusters.Scan(List.of(mutable, new BlockPos(2, 20, 0), new BlockPos(5, 20, 0),
            new BlockPos(5, 20, 0), new BlockPos(30, 20, 0)), 3, 2);
        mutable.set(100, 100, 100);
        scan.advance(0);
        check(!scan.done(), "zero budget does not perform a scan");
        while (!scan.done()) scan.advance(1);
        check(scan.groups().equals(List.of(new StorageClusters.Group(2.5, 20.5, 0.5, 3))),
            "adjacent cells, transitive links, duplicates and mutable inputs");
        var empty = new StorageClusters.Scan(List.of(), 8, 3);
        empty.advance(1);
        check(empty.done() && empty.groups().isEmpty(), "empty snapshot");

        Random random = new Random(82123);
        for (int trial = 0; trial < 200; trial++) {
            int radius = 1 + random.nextInt(10), min = 1 + random.nextInt(4);
            List<BlockPos> input = new ArrayList<>();
            for (int i = 0; i < 55; i++) input.add(new BlockPos(random.nextInt(35) - 18, random.nextInt(13) - 7, random.nextInt(35) - 18));
            input.add(input.getFirst());
            var incremental = new StorageClusters.Scan(input, radius, min);
            while (!incremental.done()) incremental.advance(1 + random.nextInt(31));
            check(incremental.groups().equals(naive(input, radius, min)), "grid scan differs from brute-force components on trial " + trial);
        }
    }

    private static List<StorageClusters.Group> naive(List<BlockPos> positions, int radius, int min) {
        List<BlockPos> p = List.copyOf(new LinkedHashSet<>(positions));
        boolean[] visited = new boolean[p.size()];
        List<StorageClusters.Group> groups = new ArrayList<>();
        for (int start = 0; start < p.size(); start++) {
            if (visited[start]) continue;
            List<Integer> queue = new ArrayList<>();
            queue.add(start); visited[start] = true;
            long x = 0, y = 0, z = 0;
            for (int index = 0; index < queue.size(); index++) {
                BlockPos a = p.get(queue.get(index)); x += a.getX(); y += a.getY(); z += a.getZ();
                for (int i = 0; i < p.size(); i++) {
                    BlockPos b = p.get(i);
                    long dx = (long) a.getX() - b.getX(), dy = (long) a.getY() - b.getY(), dz = (long) a.getZ() - b.getZ();
                    if (!visited[i] && dx * dx + dy * dy + dz * dz <= (long) radius * radius) { visited[i] = true; queue.add(i); }
                }
            }
            int count = queue.size();
            if (count >= min) groups.add(new StorageClusters.Group(x / (double) count + 0.5, y / (double) count + 0.5, z / (double) count + 0.5, count));
        }
        groups.sort(ORDER);
        return groups;
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
