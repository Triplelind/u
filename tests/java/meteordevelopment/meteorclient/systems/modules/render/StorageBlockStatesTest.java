package meteordevelopment.meteorclient.systems.modules.render;

import meteordevelopment.meteorclient.utils.world.StorageBlocks;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Map;
import java.util.Set;

public final class StorageBlockStatesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        var empty = section();
        var storage = section();
        var sections = new LevelChunkSection[] { empty, storage };
        storage.setBlockState(1, 0, 0, Blocks.CHEST.defaultBlockState());
        storage.setBlockState(15, 15, 15, Blocks.BARREL.defaultBlockState());

        var scan = new StorageBlockStates.Scan(new ChunkPos(-1, 2), -4,
            state -> state.is(Blocks.CHEST) || state.is(Blocks.BARREL));
        check(scan.advance(sections, 1) == 1 && scan.positions.isEmpty(), "empty palette consumes one work unit");
        check(scan.advance(sections, 2) == 2 && scan.positions.isEmpty(), "the palette and first block use separate work units");
        check(scan.advance(sections, 1) == 1 && scan.positions.equals(Set.of(new BlockPos(-15, -48, 32))), "resume at the next block");
        check(scan.advance(sections, 4093) == 4093 && !scan.done(2), "last block must wait for the next slice");
        check(scan.advance(sections, 1) == 1 && scan.done(2), "finish exactly at the final block");
        check(scan.positions.contains(new BlockPos(-1, -33, 47)), "mark storage at the opposite section corner");

        testDelayedUpdatesAndChunkReplacement();
        testScanQueueFairness();
        testRefreshRechecksKnownPositions();
        testRefreshInterleavesAndTracksUpdates();
        testUnloadDropsOnlyTheExactChunk();
        var furnace = Blocks.FURNACE.defaultBlockState();
        check(StorageBlockStates.type(furnace) == BlockEntityTypes.FURNACE && !StorageBlocks.isChunkEvidence(furnace),
            "Storage ESP can show furnaces without counting them as storage evidence in Chunk Insights");
        for (Block copper : Blocks.COPPER_CHEST.asList()) {
            var state = copper.defaultBlockState();
            check(StorageBlockStates.type(state) == BlockEntityTypes.CHEST && StorageBlocks.isChunkEvidence(state),
                "all copper chest variants are recognized by both modules");
        }

        var history = new OpenedStorageHistory();
        var connection = new Object();
        var pos = new BlockPos(-15, -48, 32);
        history.in(connection, Level.OVERWORLD).add(pos);
        check(!history.in(connection, Level.NETHER).contains(pos), "same coordinates are independent across dimensions");
        check(history.in(connection, Level.OVERWORLD).contains(pos), "returning to a dimension retains history in the session");
        check(!history.in(new Object(), Level.OVERWORLD).contains(pos), "new connection starts without previous history");
        history.in(connection, Level.OVERWORLD).add(pos);
        history.clear();
        check(!history.in(connection, Level.OVERWORLD).contains(pos), "clearing also resets the current session");
    }

    private static void testDelayedUpdatesAndChunkReplacement() {
        var blocks = section();
        blocks.setBlockState(15, 15, 15, Blocks.BARREL.defaultBlockState());
        var chunk = fakeChunk(new ChunkPos(3, -2), blocks);
        var index = new StorageBlockStates(state -> state.is(Blocks.CHEST) || state.is(Blocks.BARREL));
        var location = new BlockPos(48, -64, -32);
        index.queue(chunk);

        // The server has not yet supplied a storage block.
        index.tick(1, _ -> chunk);
        check(index.positions(chunk).isEmpty(), "an absent update must not invent storage");

        blocks.setBlockState(0, 0, 0, Blocks.CHEST.defaultBlockState());
        index.update(chunk, location, Blocks.CHEST.defaultBlockState());
        check(index.positions(chunk).contains(location), "delayed storage update should appear while scanning");

        blocks.setBlockState(0, 0, 0, Blocks.STONE.defaultBlockState());
        index.update(chunk, location, Blocks.STONE.defaultBlockState());
        check(!index.positions(chunk).contains(location), "replacement should immediately remove the marker");

        var replacementBlocks = section();
        var replacement = fakeChunk(chunk.getPos(), replacementBlocks);
        index.queue(replacement);
        check(index.positions(replacement).isEmpty(), "replacement chunks must not reuse pending results");
        replacementBlocks.setBlockState(0, 0, 0, Blocks.BARREL.defaultBlockState());
        index.update(replacement, location, Blocks.BARREL.defaultBlockState());
        check(index.positions(replacement).contains(location), "new chunk receives later storage data");
        index.restart(replacement);
        check(index.isPending(replacement) && !index.isPending(chunk), "refresh is pending only for the matching chunk instance");
        check(index.positions(replacement).isEmpty(), "a full chunk refresh drops old results until rescanned");
        index.tick(3, _ -> replacement);
        check(index.positions(replacement).contains(location), "fresh scan exposes an early match");
        index.tick(8192, _ -> replacement);
        check(index.positions(replacement).contains(location) && !index.isPending(replacement),
            "completed scan keeps confirmed storage and is no longer pending");
        index.clear();
        check(index.positions(replacement).isEmpty(), "session cleanup removes cached positions");
    }

    private static void testScanQueueFairness() {
        var firstBlocks = section();
        firstBlocks.setBlockState(15, 15, 15, Blocks.BARREL.defaultBlockState());
        var first = fakeChunk(new ChunkPos(0, 0), firstBlocks);
        var secondBlocks = section();
        secondBlocks.setBlockState(0, 0, 0, Blocks.CHEST.defaultBlockState());
        var second = fakeChunk(new ChunkPos(1, 0), secondBlocks);
        var loaded = Map.of(first.getPos(), first, second.getPos(), second);
        var firstMarker = new BlockPos(15, -49, 15);
        var secondMarker = new BlockPos(16, -64, 0);
        var index = new StorageBlockStates(state -> state.is(Blocks.CHEST) || state.is(Blocks.BARREL));
        index.queue(first);
        index.queue(second);

        index.tick(1024, loaded::get);
        check(index.positions(first).isEmpty() && index.positions(second).isEmpty(),
            "scan must stay within budget even when it switches chunks");
        index.tick(2, loaded::get);
        check(index.positions(second).contains(secondMarker) && index.positions(first).isEmpty(),
            "later chunk should make progress before the first finishes, even across ticks");

        index.restart(first);
        index.restart(second);
        index.tick(1026, loaded::get);
        check(index.positions(second).contains(secondMarker) && index.positions(first).isEmpty(),
            "two chunks can share the same tick without finishing the longer scan");

        index.restart(first);
        index.restart(second);
        index.restart(first);
        index.tick(2, loaded::get);
        check(index.positions(second).contains(secondMarker) && index.positions(first).isEmpty(),
            "refreshing a chunk moves its new scan behind existing work");
        index.tick(8192, loaded::get);
        check(index.positions(first).contains(firstMarker) && index.positions(second).contains(secondMarker),
            "both scans keep their results when complete");
    }

    private static void testRefreshRechecksKnownPositions() {
        var blocks = section();
        var chest = new BlockPos(15, -49, 15);
        blocks.setBlockState(15, 15, 15, Blocks.CHEST.defaultBlockState());
        var chunk = fakeChunk(new ChunkPos(0, 0), blocks);
        var index = new StorageBlockStates(state -> state.is(Blocks.CHEST) || state.is(Blocks.BARREL));
        index.queue(chunk);
        index.tick(8192, _ -> chunk);
        check(index.positions(chunk).contains(chest), "initial scan discovers the chest");

        index.restart(chunk);
        check(index.positions(chunk).isEmpty(), "refresh must not expose old positions without rechecking");
        index.tick(1, _ -> chunk);
        check(index.positions(chunk).contains(chest), "recheck the distant previously known chest in one unit");

        index.restart(chunk);
        blocks.setBlockState(15, 15, 15, Blocks.STONE.defaultBlockState());
        index.tick(1, _ -> chunk);
        check(!index.positions(chunk).contains(chest), "refresh must not keep storage replaced by stone");

        var otherBlocks = section();
        var other = fakeChunk(chunk.getPos(), otherBlocks);
        index.queue(other);
        index.tick(1, _ -> other);
        check(index.positions(other).isEmpty(), "replacement chunk cannot inherit prior known positions");
    }

    private static void testRefreshInterleavesAndTracksUpdates() {
        var blocks = section();
        var chest = new BlockPos(15, -49, 15);
        var early = new BlockPos(0, -64, 0);
        blocks.setBlockState(15, 15, 15, Blocks.CHEST.defaultBlockState());
        var chunk = fakeChunk(new ChunkPos(0, 0), blocks);
        var index = new StorageBlockStates(state -> state.is(Blocks.CHEST) || state.is(Blocks.BARREL));
        index.queue(chunk);
        index.tick(8192, _ -> chunk);
        index.restart(chunk);

        // New terrain must make progress while previously known positions are checked.
        blocks.setBlockState(0, 0, 0, Blocks.BARREL.defaultBlockState());
        index.tick(3, _ -> chunk);
        check(index.positions(chunk).containsAll(Set.of(chest, early)), "recheck and new scan progress together");

        // A block update during the refresh supersedes the retained observation.
        blocks.setBlockState(15, 15, 15, Blocks.STONE.defaultBlockState());
        index.update(chunk, chest, Blocks.STONE.defaultBlockState());
        check(!index.positions(chunk).contains(chest), "replacement update removes a rechecked position");
        index.restart(chunk);
        index.tick(8192, _ -> chunk);
        check(index.positions(chunk).equals(Set.of(early)) && !index.isPending(chunk), "restart during scan leaves only live storage");

        // Positions belong to a specific chunk instance and session.
        index.restart(chunk);
        index.tick(1, _ -> null);
        check(index.positions(chunk).isEmpty() && !index.isPending(chunk), "unloaded pending chunk is dropped");
        index.clear();
        check(index.positions(chunk).isEmpty(), "world reset drops all retained positions");
    }

    private static void testUnloadDropsOnlyTheExactChunk() {
        var pos = new ChunkPos(0, 0);
        var blocks = section();
        var chest = new BlockPos(0, -64, 0);
        blocks.setBlockState(0, 0, 0, Blocks.CHEST.defaultBlockState());
        var first = fakeChunk(pos, blocks);
        var replacement = fakeChunk(pos, blocks);
        var index = new StorageBlockStates(state -> state.is(Blocks.CHEST));
        index.queue(first);
        index.tick(8192, _ -> first);
        check(index.positions(first).contains(chest), "completed storage is indexed");
        index.queue(replacement);
        index.forget(first);
        check(index.positions(first).isEmpty() && index.isPending(replacement),
            "forgetting the old chunk drops its index without discarding replacement work");
        index.tick(2, _ -> replacement);
        check(index.positions(replacement).contains(chest), "pending scan exposes storage");
        index.forget(replacement);
        check(index.positions(replacement).isEmpty() && !index.isPending(replacement),
            "unload immediately drops pending positions and work");
    }

    private static TestChunk fakeChunk(ChunkPos pos, LevelChunkSection blocks) {
        try {
            var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            var chunk = (TestChunk) ((sun.misc.Unsafe) field.get(null)).allocateInstance(TestChunk.class);
            chunk.pos = pos;
            chunk.parts = new LevelChunkSection[] {blocks};
            return chunk;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static final class TestChunk extends LevelChunk {
        ChunkPos pos;
        LevelChunkSection[] parts;

        private TestChunk() { super(null, new ChunkPos(0, 0)); }
        @Override public ChunkPos getPos() { return pos; }
        @Override public LevelChunkSection[] getSections() { return parts; }
        @Override public int getMinY() { return -64; }
        @Override public int getHeight() { return 16; }
    }

    private static LevelChunkSection section() {
        // Biomes are irrelevant to the block-state scan.
        return new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(),
            Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
