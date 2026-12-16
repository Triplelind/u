package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.stream.StreamSupport;

public final class StorageMarkerReceiptTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        var receipt = new StorageMarkerReceipt();
        var pos = new BlockPos.MutableBlockPos(16, -60, -3);
        receipt.select(pos);
        pos.set(0, 0, 0);
        check(receipt.pos().equals(new BlockPos(16, -60, -3)), "pin must keep an immutable position");

        receipt.observe(StorageMarkerReceipt.Status.BlockState, Blocks.CHEST, 100);
        receipt.observe(StorageMarkerReceipt.Status.BlockState, Blocks.CHEST, 200);
        check(receipt.current().millis() == 100, "duplicate ticks must not hide the age of the observation");

        receipt.observe(StorageMarkerReceipt.Status.Scanning, Blocks.CHEST, 210);
        receipt.observe(StorageMarkerReceipt.Status.Changed, Blocks.STONE, 220);
        receipt.observe(StorageMarkerReceipt.Status.Unloaded, null, 230);
        var status = StreamSupport.stream(receipt.history().spliterator(), false).map(StorageMarkerReceipt.Observation::status).toList();
        check(status.equals(List.of(StorageMarkerReceipt.Status.Unloaded, StorageMarkerReceipt.Status.Changed,
            StorageMarkerReceipt.Status.Scanning)), "unload, replacement and a pending scan need distinct, bounded history");
        check(receipt.current().block() == null, "unloaded position cannot claim to know the current block");

        receipt.select(receipt.pos());
        check(receipt.current().status() == StorageMarkerReceipt.Status.Unloaded, "reselecting a pin retains the receipt");
        receipt.select(BlockPos.ZERO);
        check(receipt.current() == null, "another pin must not inherit earlier observations");
        receipt.clear();
        receipt.observe(StorageMarkerReceipt.Status.BlockEntity, Blocks.CHEST, 240);
        check(receipt.pos() == null && receipt.current() == null, "cleared pins cannot receive observations");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
