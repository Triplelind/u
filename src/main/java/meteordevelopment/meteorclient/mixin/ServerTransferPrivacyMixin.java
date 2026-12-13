/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ServerTransferPrivacyMixin {
    @Shadow @Final protected Minecraft minecraft;
    @Shadow @Final protected Connection connection;
    @Shadow @Final protected ServerData serverData;
    @Shadow public abstract void handleTransfer(ClientboundTransferPacket packet);
    @Unique private ClientboundTransferPacket meteor$approvedTransfer;
    @Unique private ConfirmScreen meteor$transferPrompt;

    @Inject(method = "handleTransfer", at = @At("HEAD"), cancellable = true)
    private void meteor$confirmTransfer(ClientboundTransferPacket packet, CallbackInfo ci) {
        var listener = (ClientCommonPacketListenerImpl) (Object) this;
        PacketUtils.ensureRunningOnSameThread(packet, listener, minecraft.packetProcessor());
        if (packet == meteor$approvedTransfer) return;

        ci.cancel();
        if (serverData == null || (meteor$transferPrompt != null && minecraft.gui.screen() == meteor$transferPrompt)) return;

        Screen previous = minecraft.gui.screen();
        meteor$transferPrompt = new ConfirmScreen(accepted -> {
            boolean currentPrompt = minecraft.gui.screen() == meteor$transferPrompt;
            meteor$transferPrompt = null;
            if (!currentPrompt) return;
            minecraft.gui.setScreen(previous);
            if (!connection.isConnected() || connection.getPacketListener() != listener) return;
            if (!accepted) return;
            meteor$approvedTransfer = packet;
            try {
                handleTransfer(packet);
            } finally {
                meteor$approvedTransfer = null;
            }
        }, Component.literal("Allow server transfer?"), Component.literal("Connect to " + packet.host() + ":" + packet.port() + "?"));
        minecraft.gui.setScreen(meteor$transferPrompt);
    }

    @ModifyArg(method = "handleTransfer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/TransferState;<init>(Ljava/util/Map;Ljava/util/Map;Z)V"), index = 0)
    private Map<Identifier, byte[]> meteor$isolateCookies(Map<Identifier, byte[]> previousCookies) {
        return new HashMap<>();
    }
}
