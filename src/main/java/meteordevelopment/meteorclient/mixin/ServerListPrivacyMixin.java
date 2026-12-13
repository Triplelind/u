/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.CommonComponents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerSelectionList.OnlineServerEntry.class)
public abstract class ServerListPrivacyMixin {
    @Shadow @Final private ServerData serverData;

    @ModifyExpressionValue(method = "extractContent", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ServerData;state()Lnet/minecraft/client/multiplayer/ServerData$State;", ordinal = 0))
    private ServerData.State meteor$waitForHover(ServerData.State state, @Local(argsOnly = true) boolean hovered) {
        if (hovered || state != ServerData.State.INITIAL) return state;
        // Vanilla normally initializes these labels in the same branch that starts the ping.
        if (serverData.motd == null) serverData.motd = CommonComponents.EMPTY;
        if (serverData.status == null) serverData.status = CommonComponents.EMPTY;
        return ServerData.State.PINGING;
    }
}
