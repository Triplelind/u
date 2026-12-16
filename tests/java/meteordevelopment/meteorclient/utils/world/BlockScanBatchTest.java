package meteordevelopment.meteorclient.utils.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;

import java.util.ArrayList;
import java.util.List;

public final class BlockScanBatchTest {
    private record Visit(int subscriber, BlockPos position) {}

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        var section = new CountingSection();
        section.setBlockState(7, 7, 7, Blocks.STONE.defaultBlockState());
        var batch = new BlockScanBatch();
        var actual = new ArrayList<Visit>();

        batch.scanSection(section, -16, -16, -16, -9, -9, -9, -16, -2);
        check(section.reads == 0, "an idle scan must not read blocks");

        batch.register(7, 1, (pos, state) -> {
            if (pos.equals(new BlockPos(-9, -9, -9))) check(state.is(Blocks.STONE), "incorrect block state at center");
            actual.add(new Visit(1, pos.immutable()));
        });
        batch.register(1, 7, (pos, state) -> actual.add(new Visit(2, pos.immutable())));
        var expected = new ArrayList<Visit>();
        // Reference traversal reads the complete bounding box, then filters for each subscriber.
        for (int y = -16; y <= -2; y++) for (int z = -16; z <= -2; z++) for (int x = -16; x <= -2; x++) {
            var pos = new BlockPos(x, y, z);
            int h = Math.max(Math.abs(x + 9), Math.abs(z + 9)), v = Math.abs(y + 9);
            if (h <= 7 && v <= 1) expected.add(new Visit(1, pos));
            if (h <= 1 && v <= 7) expected.add(new Visit(2, pos));
        }
        batch.scanSection(section, -16, -16, -16, -9, -9, -9, -16, -2);
        check(actual.equals(expected), "callbacks lost blocks or changed order");
        check(section.reads == 783, "should read the union of the two ranges, once per block");
        System.out.println("Mixed-radius scan: 783 block reads instead of 3375; callback order and positions match.");

        batch.clear();
        var airSection = new CountingSection();
        var calls = new ArrayList<Integer>();
        batch.register(1, 0, (pos, state) -> {
            calls.add(1);
            batch.disableCurrent();
        });
        batch.register(1, 0, (pos, state) -> {
            calls.add(2);
            if (calls.size() == 3) batch.disableCurrent();
        });
        batch.scanSection(airSection, 0, 0, 0, 0, 0, 0, 0, 0);
        check(calls.isEmpty() && airSection.reads == 0, "air-only sections are skipped unless requested");
        batch.includeAirSections();
        batch.scanSection(airSection, 0, 0, 0, 0, 0, 0, 0, 0);
        check(calls.equals(List.of(1, 2, 2)) && batch.isEmpty(), "disabling one callback must not skip the next one");
        check(airSection.reads == 2, "scanner must stop immediately after the final callback is disabled");

        batch.clear();
        batch.register(0, 0, (pos, state) -> calls.add(3));
        batch.scanSection(airSection, 0, 0, 0, 0, 0, 0, 0, 0);
        check(calls.equals(List.of(1, 2, 2)), "air scanning preference carried over between ticks");
    }

    private static final class CountingSection extends LevelChunkSection {
        private int reads;

        private CountingSection() {
            super(new PalettedContainer<>(Blocks.AIR.defaultBlockState(),
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
        }

        @Override
        public BlockState getBlockState(int x, int y, int z) {
            reads++;
            return super.getBlockState(x, y, z);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
