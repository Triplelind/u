/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import meteordevelopment.meteorclient.utils.network.EditorTextGuard;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(AbstractSignEditScreen.class)
public abstract class AbstractSignEditScreenMixin {
    @Unique private boolean meteor$unsafeEditor;

    @Redirect(method = "<init>(Lnet/minecraft/world/level/block/entity/SignBlockEntity;Lnet/minecraft/world/level/block/entity/SignTextSlot;ZLnet/minecraft/network/chat/Component;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/SignText;getMessages(Z)Ljava/util/List;"))
    private List<Component> meteor$guardInitialText(SignText text, boolean filtered) {
        // Also cover callers constructing an editor directly instead of using LocalPlayer.
        meteor$unsafeEditor = EditorTextGuard.unsafeSign(text);
        if (meteor$unsafeEditor) EditorTextGuard.blocked("sign");
        return (meteor$unsafeEditor ? SignText.EMPTY : text).getMessages(filtered);
    }

    @WrapWithCondition(method = "removed", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private boolean meteor$allowSignReply(ClientPacketListener listener, Packet<?> packet) {
        return !meteor$unsafeEditor;
    }
}
