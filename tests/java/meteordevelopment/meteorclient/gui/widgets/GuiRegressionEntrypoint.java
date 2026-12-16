package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.orbit.listeners.ConsumerListener;
import net.fabricmc.api.ClientModInitializer;

public final class GuiRegressionEntrypoint implements ClientModInitializer {
    private boolean ran;
    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean("projectu.guiRegression")) return;

        MeteorClient.EVENT_BUS.subscribe(new ConsumerListener<>(TickEvent.Post.class, event -> {
            var client = MeteorClient.mc;
            if (ran || client == null || client.gui.overlay() != null || client.gui.screen() == null || GuiThemes.get() == null) return;

            ran = true;
            try {
                GuiInteractionRegressionTest.run(GuiThemes.get());
            } catch (Exception e) {
                throw new AssertionError("GUI regression failed", e);
            }
            MeteorClient.LOG.info("GUI regression passed.");
            client.stop();
        }));
    }
}
