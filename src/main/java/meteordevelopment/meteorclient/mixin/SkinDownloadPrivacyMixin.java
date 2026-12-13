/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.utils.network.AssetNetworkPolicy;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;

@Mixin(SkinTextureDownloader.class)
public abstract class SkinDownloadPrivacyMixin {
    @Redirect(method = "downloadSkin", at = @At(value = "INVOKE",
        target = "Ljava/net/URL;openConnection(Ljava/net/Proxy;)Ljava/net/URLConnection;"))
    private URLConnection meteor$openTrustedSkin(URL url, Proxy proxy) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) AssetNetworkPolicy.trustedSkin(url).openConnection(proxy);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        return connection;
    }
}
