package meteordevelopment.meteorclient.systems.modules.render;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;

import java.util.List;

public class TerrainFeaturesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        assert TerrainClues.enclosed(true, true, true, true, true, true, false, true, false);
        assert !TerrainClues.enclosed(true, true, true, true, true, true, true, true, false);
        assert TerrainClues.enclosed(true, true, true, true, true, true, true, false, true);
        assert !TerrainClues.enclosed(true, true, true, false, true, true, true, true, true);
        assert !TerrainClues.enclosed(false, true, true, true, true, true, true, true, true);
        assert RegionGrid.region(-1) == -1 && RegionGrid.offset(-1) == 511;
        assert RegionGrid.region(-512) == -1 && RegionGrid.offset(-512) == 0;
        assert RegionGrid.region(-513) == -2 && RegionGrid.offset(-513) == 511;
        assert RegionGrid.region(512) == 1 && RegionGrid.offset(512) == 0;
        assert !CollectibleWatch.matchesItem(true, Items.AIR, List.of());
        assert CollectibleWatch.matchesItem(false, Items.DIAMOND, List.of());
        assert CollectibleWatch.matchesItem(false, Items.DIAMOND, List.of(Items.DIAMOND));
        assert !CollectibleWatch.matchesItem(false, Items.IRON_INGOT, List.of(Items.DIAMOND));
        System.out.println("Terrain feature checks passed");
    }
}
