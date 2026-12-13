/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.ItemHighlight;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SlotWidget.class)
public abstract class SlotWidgetMixin {
    @Inject(method = "extractWidgetRenderState", at = @At("HEAD"))
    private void meteor$highlightItem(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        SlotWidget widget = (SlotWidget) (Object) this;
        Slot slot = widget.slot();
        if (!slot.isActive()) return;
        int color = Modules.get().get(ItemHighlight.class).getColor(slot.getItem());
        if (color != -1) graphics.fill(widget.getX() + 1, widget.getY() + 1, widget.getX() + 17, widget.getY() + 17, color);
    }
}
