package meteordevelopment.meteorclient.utils.render;

import meteordevelopment.meteorclient.mixin.ChatComponentAccessor;
import meteordevelopment.meteorclient.mixin.ToastInstanceAccessor;
import meteordevelopment.meteorclient.mixin.ToastManagerAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Reserves the screen space occupied by visible Minecraft chat and notifications. */
public final class WorldMarkerHudSpace {
    private WorldMarkerHudSpace() {}

    public static void reserve(WorldMarkerLabelLayout layout, GuiGraphicsExtractor graphics) {
        double scale = mc.getWindow().getGuiScale();
        var hud = mc.gui.hud;
        var chat = hud.getChat();
        boolean focused = chat.isChatFocused();

        if (focused || !hud.isHidden()) {
            var access = (ChatComponentAccessor) chat;
            var lines = access.meteor$getTrimmedMessages();
            int scroll = access.meteor$getChatScrollbarPos();
            int lineCount = Math.min(chat.getLinesPerPage(), lines.size() - scroll);
            int ticks = hud.getGuiTicks();
            // Chat lays out lines from the bottom. Keep the highest live line,
            // including any gaps from expired messages between it and the bottom.
            while (lineCount > 0 && !focused && ticks - lines.get(scroll + lineCount - 1).addedTime() >= 200) {
                lineCount--;
            }

            double chatScale = mc.options.chatScale().get();
            if (chatScale > 0 && lineCount > 0) {
                int entryHeight = (int) (9 * (1 + mc.options.chatLineSpacing().get()));
                double bottom = Math.floor((graphics.guiHeight() - 40) / chatScale);
                double width = Math.ceil(ChatComponent.getWidth(mc.options.chatWidth().get()) / chatScale) + 12;
                double height = lineCount * entryHeight * chatScale * scale;
                layout.reserve(0, bottom * chatScale * scale - height, width * chatScale * scale, height);
            }
        }

        if (hud.isHidden()) return;
        int width = graphics.guiWidth();
        var toastManager = (ToastManagerAccessor) mc.gui.toastManager();
        for (Object visible : toastManager.meteor$getVisibleToasts()) {
            var instance = (ToastInstanceAccessor) visible;
            if (instance.meteor$hasFinishedRendering() || instance.meteor$getVisiblePortion() <= 0) continue;

            var toast = instance.meteor$getToast();
            double x = toast.xPos(width, instance.meteor$getVisiblePortion());
            double y = toast.yPos(instance.meteor$getFirstSlotIndex());
            double left = Math.max(0, x);
            double right = Math.min(width, x + toast.width());
            double top = Math.max(0, y);
            double bottom = Math.min(graphics.guiHeight(), y + toast.height());
            layout.reserve(left * scale, top * scale, (right - left) * scale, (bottom - top) * scale);
        }
    }
}
