package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;

public class MobWatchTest {
    private static boolean matches(EntityType<?> type, boolean trident) {
        return MobWatch.matchesType(type, trident, true, true, true, true, true);
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        assert matches(EntityTypes.VILLAGER, false);
        assert matches(EntityTypes.ZOMBIE_VILLAGER, false);
        assert matches(EntityTypes.WANDERING_TRADER, false);
        assert matches(EntityTypes.LLAMA, false);
        assert matches(EntityTypes.TRADER_LLAMA, false);
        assert matches(EntityTypes.PILLAGER, false);
        assert !matches(EntityTypes.DROWNED, false);
        assert matches(EntityTypes.DROWNED, true);
        assert !matches(EntityTypes.ZOMBIE, true);
        assert !MobWatch.matchesType(EntityTypes.VILLAGER, false, false, true, true, true, true);
        System.out.println("MobWatch type checks passed");
    }
}
