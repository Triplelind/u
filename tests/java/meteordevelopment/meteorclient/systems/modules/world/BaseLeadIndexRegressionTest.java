package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.core.BlockPos;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;

/** Stable reference fixtures generated using the pre-optimization scorer. */
public final class BaseLeadIndexRegressionTest {
    public static void main(String[] args) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (int seed = 0; seed < 100; seed++) {
            Random random = new Random(4167L + seed);
            var snapshots = new ArrayList<BaseLeadClusters.Snapshot>();
            var floors = new ArrayList<BlockPos>();
            for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 2; cz++) {
                var acc = new BaseLeadClusters.Accumulator();
                int x = cx * 16 + random.nextInt(16), z = cz * 16 + random.nextInt(16), y = random.nextInt(96) - 64;
                BlockPos anchor = new BlockPos(x, y, z);
                if (random.nextBoolean()) {
                    acc.observe(BaseLeadClusters.Kind.STORAGE, anchor);
                    acc.observe(BaseLeadClusters.Kind.STATION, anchor);
                    for (int k=0;k<4;k++) acc.observe(BaseLeadClusters.Kind.BUILDING, anchor);
                }
                for (int i = 0; i < 20; i++) {
                    BlockPos pos = new BlockPos(cx * 16 + random.nextInt(16), random.nextInt(128) - 80, cz * 16 + random.nextInt(16));
                    var kinds = BaseLeadClusters.Kind.values();
                    acc.observe(kinds[random.nextInt(kinds.length)], pos);
                    if (random.nextInt(5) == 0) floors.add(pos);
                }
                snapshots.add(acc.snapshot());
            }
            // Test duplicated cells: the later snapshot must replace the earlier one.
            var replacement = new BaseLeadClusters.Accumulator();
            replacement.observe(BaseLeadClusters.Kind.GENERATED, new BlockPos(0, -64, 0));
            snapshots.add(replacement.snapshot());
            for (int edge : new int[] {Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                var acc = new BaseLeadClusters.Accumulator();
                BlockPos pos = new BlockPos(edge, -64, edge);
                acc.observe(BaseLeadClusters.Kind.STORAGE, pos); acc.observe(BaseLeadClusters.Kind.STATION, pos);
                for (int i=0;i<4;i++) acc.observe(BaseLeadClusters.Kind.BUILDING, pos);
                snapshots.add(acc.snapshot());
                floors.add(pos);
            }
            List<BaseLeadClusters.Lead> leads = BaseLeadClusters.find(snapshots, floors);
            digest.update(("sample=" + seed + ";count=" + leads.size() + "\n").getBytes(StandardCharsets.UTF_8));
            for (var lead : leads) {
                StringBuilder line = new StringBuilder().append(lead.anchor().getX()).append(',').append(lead.anchor().getY()).append(',')
                    .append(lead.anchor().getZ()).append(':').append(lead.score()).append(':').append(lead.generatedNearby()).append(':');
                for (var kind : BaseLeadClusters.Kind.values()) if (lead.evidence().contains(kind)) line.append(kind.name()).append(',');
                digest.update(line.append('\n').toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        String baseline = "323f9cd6fc98ac37865a0bd9664743eb8e2b43dda762956efd4ef944fd4c7a1f";
        if (!baseline.equals(actual)) throw new AssertionError("Base lead results changed: " + actual);
    }
}
