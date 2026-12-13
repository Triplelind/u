/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.client.multiplayer.ClientSuggestionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

@Mixin(ClientSuggestionContext.class)
public abstract class ClientSuggestionPrivacyMixin {
    @Inject(method = "customSuggestion", at = @At("HEAD"), cancellable = true)
    private void meteor$keepDraftLocal(CommandContext<?> command, CallbackInfoReturnable<CompletableFuture<Suggestions>> cir) {
        cir.setReturnValue(Suggestions.empty());
    }
}
