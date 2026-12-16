/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.ChunkViewChangingEvent;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.StorageESP;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin {
    @Shadow @Final private ClientLevel level;
    @Shadow private static int calculateStorageRange(int distance) { throw new AssertionError(); }

    @Inject(method = "updateViewCenter", at = @At("HEAD"))
    private void meteor$observeViewCenter(int x, int z, CallbackInfo ci) {
        if (!meteor$wantsSightings()) return;
        ClientChunkMapAccessor storage = meteor$storage();
        if (x != storage.meteor$getViewCenterX() || z != storage.meteor$getViewCenterZ()) {
            MeteorClient.EVENT_BUS.post(new ChunkViewChangingEvent(x, z, storage.meteor$getChunkRadius()));
        }
    }

    @Inject(method = "updateViewRadius", at = @At("HEAD"))
    private void meteor$observeViewRadius(int distance, CallbackInfo ci) {
        if (!meteor$wantsSightings()) return;
        ClientChunkMapAccessor storage = meteor$storage();
        int radius = calculateStorageRange(distance);
        if (radius < storage.meteor$getChunkRadius()) {
            MeteorClient.EVENT_BUS.post(new ChunkViewChangingEvent(storage.meteor$getViewCenterX(), storage.meteor$getViewCenterZ(), radius));
        }
    }

    private ClientChunkMapAccessor meteor$storage() {
        return (ClientChunkMapAccessor) (Object) ((ClientChunkCacheAccessor) this).meteor$getStorage();
    }

    private boolean meteor$wantsSightings() {
        if (MeteorClient.mc.level != level || !MeteorClient.mc.isSameThread()) return false;
        StorageESP storage = Modules.get().get(StorageESP.class);
        return storage != null && storage.wantsStorageSightings();
    }
}
