package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;

public final class StorageSightingsTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        testImmutableAndRecency();
        testCapacityAndExpiry();
        testChunkReload();
        testViewBoundaries();
        testAgainstReference();
    }

    private static void testImmutableAndRecency() {
        var cache = new StorageSightings(3);
        var mutable = new BlockPos.MutableBlockPos(-1, -62, -17);
        cache.observe(mutable, BlockEntityTypes.CHEST, 1);
        mutable.set(4, 9, 3);
        var original = new BlockPos(-1, -62, -17);
        check(cache.newestFirst().iterator().next().pos().equals(original), "observations must not retain a mutable position");
        cache.observe(new BlockPos(2, 3, 4), BlockEntityTypes.BARREL, 2);
        cache.observe(original, BlockEntityTypes.SHULKER_BOX, 3);
        var observations = List.copyOf(cache.newestFirst());
        check(observations.size() == 2, "a repeat observation must not duplicate the position");
        check(observations.getFirst().pos().equals(original), "a refreshed observation should be the newest");
        check(observations.getFirst().type() == BlockEntityTypes.SHULKER_BOX, "a refreshed type replaces the old one");
        check(observations.getFirst().seenAtNanos() == 3, "a refreshed observation has the new time");
        cache.remove(original);
        cache.remove(original);
        check(cache.newestFirst().size() == 1, "removal should be idempotent");
    }

    private static void testCapacityAndExpiry() {
        var cache = new StorageSightings(2);
        var a = new BlockPos(0, 0, 0);
        var b = new BlockPos(16, 1, 0);
        var c = new BlockPos(-16, 2, 0);
        cache.observe(a, BlockEntityTypes.CHEST, 10);
        cache.observe(b, BlockEntityTypes.CHEST, 20);
        cache.observe(c, BlockEntityTypes.BARREL, 30);
        check(cache.newestFirst().size() == 2 && !contains(cache, a), "evict oldest at capacity");
        cache.expire(39, 20);
        check(contains(cache, b), "a live observation should remain");
        cache.expire(40, 20);
        check(!contains(cache, b) && contains(cache, c), "expire exactly at the age boundary");
        cache.expire(50, 20);
        check(cache.newestFirst().isEmpty(), "expire the final entry");
        cache.observe(a, BlockEntityTypes.CHEST, 70);
        cache.clear();
        check(cache.newestFirst().isEmpty(), "clear removes all observations");
        cache.onChunkLoaded(chunkOf(a));
        cache.observe(a, BlockEntityTypes.BARREL, 80);
        cache.onChunkLoaded(chunkOf(a));
        check(cache.newestFirst().isEmpty(), "chunk bookkeeping is reset after clear");
        try {
            new StorageSightings(0);
            throw new AssertionError("zero capacity should be rejected");
        } catch (IllegalArgumentException expected) {
            // Invalid configuration must not create an unbounded journal.
        }
    }

    private static void testChunkReload() {
        var cache = new StorageSightings(10);
        var first = new BlockPos(-1, 10, -1);
        var second = new BlockPos(-16, -40, -16);
        var adjacent = new BlockPos(-17, 10, -1);
        cache.observe(first, BlockEntityTypes.CHEST, 1);
        cache.observe(second, BlockEntityTypes.BARREL, 2);
        cache.observe(adjacent, BlockEntityTypes.SHULKER_BOX, 3);
        cache.onChunkLoaded(new ChunkPos(-1, -1));
        check(!contains(cache, first) && !contains(cache, second), "reloading removes old observations for the whole chunk");
        check(contains(cache, adjacent), "negative chunk coordinates must not remove neighbouring entries");
        cache.onChunkLoaded(new ChunkPos(-1, -1));
        check(contains(cache, adjacent), "duplicate chunk loads must be harmless");
    }

    private static void testViewBoundaries() {
        check(!StorageSightings.leavesView(new ChunkPos(-7, 8), -2, 3, 5), "view edges remain loaded");
        check(StorageSightings.leavesView(new ChunkPos(-8, 8), -2, 3, 5), "chunk west of view leaves");
        check(StorageSightings.leavesView(new ChunkPos(3, 9), -2, 3, 5), "chunk south of view leaves");
        check(StorageSightings.leavesView(new ChunkPos(Integer.MIN_VALUE, 0), Integer.MAX_VALUE, 0, 5), "coordinate subtraction cannot overflow");
    }

    private static void testAgainstReference() {
        int capacity = 40;
        var actual = new StorageSightings(capacity);
        var expected = new LinkedHashMap<BlockPos, StorageSightings.Sighting>();
        var random = new Random(0x2674);
        long time = 0;
        int operations = 25_000;
        for (int step = 0; step < operations; step++) {
            time += random.nextInt(3);
            int x = random.nextInt(80) - 40;
            int z = random.nextInt(80) - 40;
            var pos = new BlockPos(x, random.nextInt(8) - 64, z);
            switch (random.nextInt(12)) {
                case 0, 1 -> {
                    ChunkPos chunk = chunkOf(pos);
                    actual.onChunkLoaded(chunk);
                    expected.entrySet().removeIf(entry -> chunkOf(entry.getKey()).equals(chunk));
                }
                case 2 -> {
                    actual.remove(pos);
                    expected.remove(pos);
                }
                case 3 -> {
                    long cutoff = time - 35;
                    actual.expire(time, 35);
                    expected.entrySet().removeIf(entry -> entry.getValue().seenAtNanos() <= cutoff);
                }
                case 4 -> {
                    actual.clear();
                    expected.clear();
                }
                default -> {
                    BlockEntityType<?> type = random.nextBoolean() ? BlockEntityTypes.CHEST : BlockEntityTypes.BARREL;
                    actual.observe(pos, type, time);
                    expected.remove(pos);
                    while (expected.size() >= capacity) expected.remove(expected.firstEntry().getKey());
                    expected.put(pos, new StorageSightings.Sighting(pos, type, time));
                }
            }
            List<StorageSightings.Sighting> reverse = new ArrayList<>(expected.values());
            Collections.reverse(reverse);
            check(List.copyOf(actual.newestFirst()).equals(reverse), "journal differs from reference at step " + step);
        }
    }

    private static ChunkPos chunkOf(BlockPos pos) {
        return new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean contains(StorageSightings sightings, BlockPos pos) {
        return sightings.newestFirst().stream().anyMatch(s -> s.pos().equals(pos));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
