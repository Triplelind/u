package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

public class BlockWatchTest {
    private static boolean matches(BlockState state) {
        return BlockWatch.matchesState(state, true, true, true, true, true, List.of());
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        assert matches(Blocks.SPAWNER.defaultBlockState());
        assert !matches(Blocks.BEEHIVE.defaultBlockState());
        assert matches(Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL, 5));
        assert matches(Blocks.BEE_NEST.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL, 5));
        assert !matches(Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(BlockStateProperties.AGE_3, 2));
        assert matches(Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(BlockStateProperties.AGE_3, 3));
        assert BlockWatch.matchesState(Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(BlockStateProperties.AGE_3, 1), false, false, true, 1, false, false, List.of());
        assert !BlockWatch.matchesState(Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(BlockStateProperties.AGE_3, 2), false, false, true, 1, false, false, List.of());
        assert !matches(Blocks.DEEPSLATE.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Y));
        assert matches(Blocks.DEEPSLATE.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        assert matches(Blocks.PISTON.defaultBlockState());
        assert matches(Blocks.STICKY_PISTON.defaultBlockState());
        assert !matches(Blocks.STONE.defaultBlockState());
        assert !BlockWatch.matchesState(Blocks.SPAWNER.defaultBlockState(), false, false, false, false, false, List.of());
        assert BlockWatch.matchesState(Blocks.STONE.defaultBlockState(), false, false, false, false, false, List.of(Blocks.STONE));
        assert !BlockWatch.matchesState(Blocks.AIR.defaultBlockState(), false, false, false, false, false, List.of(Blocks.AIR));
        assert BlockWatch.groundedVine(Blocks.VINE.defaultBlockState(), Blocks.STONE.defaultBlockState());
        assert !BlockWatch.groundedVine(Blocks.VINE.defaultBlockState(), Blocks.AIR.defaultBlockState());
        assert !BlockWatch.groundedVine(Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState());
        assert BlockWatch.dripstoneRun(10, 0, 20, 3, y -> y >= 8 && y <= 10);
        assert !BlockWatch.dripstoneRun(9, 0, 20, 3, y -> y >= 8 && y <= 10);
        assert !BlockWatch.dripstoneRun(10, 9, 20, 3, y -> y >= 8 && y <= 10);
        assert !BlockWatch.dripstoneRun(10, 0, 20, 3, y -> y == 10 || y == 8);
        System.out.println("BlockWatch state checks passed");
    }
}
