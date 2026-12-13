package meteordevelopment.meteorclient.systems.modules.world;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrialSpawnerBlock;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import net.minecraft.world.level.block.entity.vault.VaultState;
import net.minecraft.world.level.block.state.BlockState;

public class TrialChamberInfoTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BlockState spawner = Blocks.TRIAL_SPAWNER.defaultBlockState()
            .setValue(TrialSpawnerBlock.OMINOUS, false).setValue(TrialSpawnerBlock.STATE, TrialSpawnerState.WAITING_FOR_PLAYERS);
        assert TrialChamberInfo.isTrialSpawner(spawner);
        assert TrialChamberInfo.label(spawner, false).equals("Trial spawner");
        assert TrialChamberInfo.label(spawner, true).equals("Trial spawner: waiting for players");
        spawner = spawner.setValue(TrialSpawnerBlock.OMINOUS, true).setValue(TrialSpawnerBlock.STATE, TrialSpawnerState.ACTIVE);
        assert TrialChamberInfo.label(spawner, true).equals("Ominous trial spawner: active");
        BlockState vault = Blocks.VAULT.defaultBlockState().setValue(VaultBlock.OMINOUS, true).setValue(VaultBlock.STATE, VaultState.EJECTING);
        assert TrialChamberInfo.isVault(vault);
        assert TrialChamberInfo.label(vault, false).equals("Ominous vault");
        assert TrialChamberInfo.label(vault, true).equals("Ominous vault: ejecting");
        vault = vault.setValue(VaultBlock.OMINOUS, false).setValue(VaultBlock.STATE, VaultState.INACTIVE);
        assert TrialChamberInfo.label(vault, true).equals("Vault: inactive");
        assert TrialChamberInfo.withPreview("Vault: active", "Diamond", 2).equals("Vault: active | Preview: Diamond x2");
        assert TrialChamberInfo.withPreview("Vault", "x\ny", 1).equals("Vault | Preview: x y");
        assert TrialChamberInfo.withPreview("Vault", "", 1).equals("Vault");
        assert TrialChamberInfo.withPreview("Vault", "Diamond", 0).equals("Vault");
        assert TrialChamberInfo.withPreview("Vault", "😀".repeat(41), 1).equals("Vault | Preview: " + "😀".repeat(40) + "…");
        assert TrialChamberInfo.label(Blocks.STONE.defaultBlockState(), true) == null;
        var interesting = ChunkInsights.class.getDeclaredMethod("interesting", BlockState.class);
        interesting.setAccessible(true);
        assert (boolean) interesting.invoke(null, spawner);
        assert (boolean) interesting.invoke(null, vault);
        assert !(boolean) interesting.invoke(null, Blocks.STONE.defaultBlockState());
        System.out.println("Trial chamber state and chunk selection checks passed");
    }
}
