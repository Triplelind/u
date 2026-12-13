/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import meteordevelopment.meteorclient.utils.network.EditorTextGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnvilScreen.class)
public abstract class AnvilScreenMixin {
    @Unique private boolean meteor$unsafeEditor;

    @Inject(method = "slotChanged", at = @At("HEAD"), cancellable = true)
    private void meteor$guardInputSlot(AbstractContainerMenu menu, int slot, ItemStack stack, CallbackInfo ci) {
        if (slot == 0 && (meteor$unsafeEditor || EditorTextGuard.unsafeAnvilInput(stack))) {
            meteor$blockEditor();
            ci.cancel();
        }
    }

    @Inject(method = "onNameChanged", at = @At("HEAD"), cancellable = true)
    private void meteor$guardRename(String name, CallbackInfo ci) {
        if (meteor$unsafeEditor || EditorTextGuard.unsafeAnvilInput(((AnvilScreen) (Object) this).getMenu().getSlot(0).getItem())) {
            meteor$blockEditor();
            ci.cancel();
        }
    }

    @WrapWithCondition(method = "onNameChanged", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private boolean meteor$allowRenameReply(ClientPacketListener listener, Packet<?> packet) {
        return !meteor$unsafeEditor;
    }

    @Unique
    private void meteor$blockEditor() {
        if (meteor$unsafeEditor) return;
        meteor$unsafeEditor = true;
        EditorTextGuard.blocked("anvil");

        // The open and slot packets are separate. Defer closing until menu listeners finish.
        Minecraft client = Minecraft.getInstance();
        client.schedule(() -> {
            if (client.gui.screen() == (Object) this && client.player != null) client.player.closeContainer();
        });
    }
}
