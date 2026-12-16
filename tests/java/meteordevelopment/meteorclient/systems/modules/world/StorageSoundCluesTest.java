package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.sounds.SoundEvents;

public final class StorageSoundCluesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var clues = new StorageSoundClues();
        clues.observe(SoundEvents.AMBIENT_CAVE.value().location(), 9.5, -40.5, 10.5, 0);
        clues.observe(SoundEvents.CHEST_OPEN.location(), Double.NaN, -40.5, 10.5, 0);
        check(clues.newestFirst().isEmpty(), "unrelated sounds and invalid coordinates must be ignored");

        clues.observe(SoundEvents.COPPER_CHEST_OPEN.location(), 9.5, -40.5, 10.5, 1);
        clues.observe(SoundEvents.BARREL_OPEN.location(), 10.5, -40.5, 10.5, 2);
        clues.observe(SoundEvents.COPPER_CHEST_CLOSE.location(), 9.75, -40.5, 10.5, 3);
        check(clues.newestFirst().size() == 2, "repeated activity at a spot must refresh it");
        var latest = clues.newestFirst().iterator().next();
        check(latest.x() == 9.75 && latest.y() == -40.5 && latest.label().equals("Copper chest sound"),
            "marker must use the reported coordinates, including negative Y");
        clues.expire(22, 20);
        check(clues.newestFirst().size() == 1 && clues.newestFirst().iterator().next().equals(latest),
            "expired clues must be removed without discarding the refreshed spot");

        for (int i = 0; i <= StorageSoundClues.CAPACITY; i++) {
            clues.observe(SoundEvents.SHULKER_BOX_OPEN.location(), i + 100.5, -40, 11.5, 23 + i);
        }
        check(clues.newestFirst().size() == StorageSoundClues.CAPACITY, "history must stay bounded");
        check(clues.newestFirst().stream().allMatch(clue -> clue.x() > 100.5), "oldest spots must be evicted first");
        clues.clear();
        check(clues.newestFirst().isEmpty(), "world reset must discard prior clues");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
