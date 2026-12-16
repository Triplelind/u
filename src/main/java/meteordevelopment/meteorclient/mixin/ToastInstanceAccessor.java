package meteordevelopment.meteorclient.mixin;

import net.minecraft.client.gui.components.toasts.Toast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.gui.components.toasts.ToastManager$ToastInstance")
public interface ToastInstanceAccessor {
    @Accessor("toast")
    Toast meteor$getToast();

    @Accessor("firstSlotIndex")
    int meteor$getFirstSlotIndex();

    @Accessor("visiblePortion")
    float meteor$getVisiblePortion();

    @Accessor("hasFinishedRendering")
    boolean meteor$hasFinishedRendering();
}
