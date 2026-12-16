package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;

import java.util.HashSet;
import java.util.Set;

public final class DeepTunnelDetectorTest {
    public static void main(String[] args) {
        Grid grid = new Grid();
        for (int x = 3; x <= 8; x++) grid.cut(x, -40, 5);
        check(found(grid, 3, -40, 5), "detect a two-high deepslate passage");
        check(!found(grid, 4, -40, 5), "count one continuous passage once");
        check(!found(grid, 3, 40, 5), "ignore above-ground passages");
        grid.cut(5, -40, 6);
        check(!found(grid, 3, -40, 5), "reject an open side");
        grid = new Grid();
        for (int z = 4; z <= 7; z++) grid.cut(5, -40, z);
        check(found(grid, 5, -40, 4), "detect the other horizontal axis");
        grid = new Grid();
        for (int x = 3; x <= 5; x++) grid.cut(x, -40, 5);
        check(!found(grid, 3, -40, 5), "reject short cavities");
        grid = new Grid();
        for (int x = 1; x <= 4; x++) grid.cut(x, -40, 5);
        check(found(grid, 1, -40, 5), "detect a passage starting at the first safe chunk column");
        check(!found(grid, 0, -40, 5), "do not treat a closed block as a passage");
        grid.cut(2, -38, 5);
        check(!found(grid, 1, -40, 5), "reject an open roof");

        grid = new Grid();
        for (int x = 13; x <= 20; x++) grid.cut(x, -40, 5);
        check(!found(grid, 13, -40, 5), "do not infer a continuation into an unloaded chunk");
        grid.maxX = 31;
        check(found(grid, 13, -40, 5), "detect a passage across two loaded chunks");
        check(!found(grid, 14, -40, 5), "count one continuous passage once per chunk");
        grid.maxX = 15;
        check(!found(grid, 13, -40, 5), "unloading the neighbor makes the evidence incomplete again");

        grid = new Grid();
        for (int z = 3; z <= 6; z++) grid.cut(0, -40, z);
        check(!found(grid, 0, -40, 3), "require the side wall in the neighbor");
        grid.minX = -16;
        check(found(grid, 0, -40, 3), "read the side wall across a loaded chunk boundary");
        check(!found(grid, -1, -40, 3), "do not claim an anchor owned by another chunk");

        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        check(ChunkInsights.isStorage(Blocks.CHEST), "chest remains storage");
        check(ChunkInsights.isStorage(Blocks.HOPPER), "hopper is storage");
        check(ChunkInsights.isStorage(Blocks.CRAFTER), "crafter is storage");
        check(ChunkInsights.isStorage(Blocks.COPPER_CHEST.weathering().unaffected()), "copper chest is storage");
        check(!ChunkInsights.isStorage(Blocks.DEEPSLATE), "natural deepslate is not storage");
        check(ChunkInsights.matches(ChunkInsights.View.Activity, ChunkInsights.Kind.STORAGE), "activity view displays storage evidence");
        check(ChunkInsights.matches(ChunkInsights.View.Activity, ChunkInsights.Kind.DEEP_TUNNEL), "activity view displays deep passage clues");
        check(!ChunkInsights.matches(ChunkInsights.View.Storage, ChunkInsights.Kind.DEEP_TUNNEL), "storage view excludes passage clues");
        check(ChunkInsights.scoreEvidence(0, 0, 0, 0, 0, 0, 0, 100) == 2, "repeated shafts have bounded influence");
        check(ChunkInsights.scoreEvidence(1, 0, 0, 0, 0, 0, 0, 0) > ChunkInsights.scoreEvidence(0, 0, 0, 0, 0, 0, 0, 100), "storage outweighs repeated shaft clues");
        check(ChunkInsights.scoreEvidence(0, 0, 0, 0, 0, 1, 0, 0) == 3, "one passage can reach the default threshold");
        check(ChunkInsights.scoreEvidence(0, 0, 0, 0, 0, 100, 0, 0) == 6, "passage contribution is bounded");
    }
    private static boolean found(Grid grid, int x, int y, int z) {
        return DeepTunnelDetector.startsAt(grid, x, y, z, 0, 15, 0, 15);
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static final class Grid implements DeepTunnelDetector.Blocks {
        private final Set<String> air = new HashSet<>();
        int minX = 0, maxX = 15;
        boolean available(int x, int z) { return x >= minX && x <= maxX && z >= 0 && z <= 15; }
        void cut(int x, int y, int z) { air.add(key(x, y, z)); air.add(key(x, y + 1, z)); }
        public boolean air(int x, int y, int z) { return available(x, z) && air.contains(key(x, y, z)); }
        public boolean solidWall(int x, int y, int z) { return available(x, z) && !air(x, y, z); }
        public boolean deepFloor(int x, int y, int z) { return y == -41 && solidWall(x, y, z); }
        private static String key(int x, int y, int z) { return x + ":" + y + ":" + z; }
    }
}
