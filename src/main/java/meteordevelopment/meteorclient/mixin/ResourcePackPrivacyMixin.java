/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.utils.network.PublicPackConnection;
import net.minecraft.util.HttpUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.IOException;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;

@Mixin(HttpUtil.class)
public abstract class ResourcePackPrivacyMixin {
    @Redirect(method = "downloadFile", at = @At(value = "INVOKE",
        target = "Ljava/net/URL;openConnection(Ljava/net/Proxy;)Ljava/net/URLConnection;"))
    private static URLConnection meteor$restrictPackDestination(URL url, Proxy proxy) throws IOException {
        return new PublicPackConnection(url, proxy);
    }
}
