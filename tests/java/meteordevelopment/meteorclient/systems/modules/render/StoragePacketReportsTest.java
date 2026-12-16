package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityTypes;

public class StoragePacketReportsTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var packet = new ClientboundBlockEventPacket(new BlockPos(1, 2, 3), Blocks.CHEST, 1, 2);
        assert StoragePacketReports.actionType(packet.getBlock(), packet.getB0(), packet.getB1()) == BlockEntityTypes.CHEST;
        assert StoragePacketReports.actionType(Blocks.TRAPPED_CHEST, 1, 0) == BlockEntityTypes.TRAPPED_CHEST;
        assert StoragePacketReports.actionType(Blocks.ENDER_CHEST, 1, 1) == BlockEntityTypes.ENDER_CHEST;
        assert StoragePacketReports.actionType(Blocks.DYED_SHULKER_BOX.red(), 1, 1) == BlockEntityTypes.SHULKER_BOX;
        assert StoragePacketReports.actionType(Blocks.PISTON, 1, 1) == null;
        assert StoragePacketReports.actionType(Blocks.CHEST, 2, 1) == null;
        assert StoragePacketReports.actionType(Blocks.CHEST, 1, -1) == null;
        assert StoragePacketReports.activityLabel("chest", 2).equals("chest: reported open (count 2)");
        assert StoragePacketReports.activityLabel("chest", 0).equals("chest: reported closed");

        StoragePacketReports reports = new StoragePacketReports();
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos(1, 2, 3);
        reports.add(mutable, BlockEntityTypes.CHEST, "first", 0);
        mutable.set(4, 5, 6);
        assert reports.reports().iterator().next().pos().equals(new BlockPos(1, 2, 3));
        reports.add(new BlockPos(2, 2, 3), BlockEntityTypes.CHEST, "other", 10);
        reports.add(new BlockPos(1, 2, 3), BlockEntityTypes.CHEST, "latest", 20);
        assert reports.newestFirst().iterator().next().label().equals("latest");
        assert reports.reports().iterator().next().label().equals("other");
        reports.expire(30, 15);
        assert reports.reports().size() == 1;
        assert reports.reports().iterator().next().label().equals("latest");
        reports.expire(35, 15);
        assert reports.reports().isEmpty();
        for (int i = 0; i <= StoragePacketReports.CAPACITY; i++) reports.add(new BlockPos(i, 0, 0), BlockEntityTypes.CHEST, "report", i);
        assert reports.reports().size() == StoragePacketReports.CAPACITY;
        assert reports.reports().iterator().next().pos().getX() == 1;
        reports.clear();
        assert reports.reports().isEmpty();
        System.out.println("Storage packet report checks passed");
    }
}
