/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.render.postprocess;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import meteordevelopment.meteorclient.renderer.MeshRenderer;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;

/** Per-mask scratch textures for the shared distance outline passes. */
final class OutlineCache {
    private final String name;
    private TextureTarget rows, tiles;

    OutlineCache(String name) { this.name = name; }

    void prepare(RenderTarget source, GpuBufferSlice postData, GpuBufferSlice parameters, GpuSampler sampler) {
        if (rows == null) {
            rows = new TextureTarget(name + " row offsets", source.width, source.height, GpuFormat.R8_UNORM, null);
            tiles = new TextureTarget(name + " active tiles", Math.ceilDiv(source.width, MeteorRenderPipelines.OUTLINE_TILE_SIZE),
                Math.ceilDiv(source.height, MeteorRenderPipelines.OUTLINE_TILE_SIZE), GpuFormat.R8_UNORM, null);
        }
        MeshRenderer.begin()
            .attachments(tiles)
            .colorOnlyLayout(MeteorRenderPipelines.OUTLINE_CACHE_LAYOUT)
            .pipeline(MeteorRenderPipelines.POST_OUTLINE_TILES)
            .fullscreen()
            .sampler("u_Texture", source.getColorTextureView(), sampler)
            .uniform("PostData", postData)
            .uniform("OutlineData", parameters)
            .end();
        MeshRenderer.begin()
            .attachments(rows)
            .colorOnlyLayout(MeteorRenderPipelines.OUTLINE_CACHE_LAYOUT)
            .pipeline(MeteorRenderPipelines.POST_OUTLINE_ROW)
            .fullscreen()
            .sampler("u_Texture", source.getColorTextureView(), sampler)
            .sampler("u_ActiveTiles", tiles.getColorTextureView(), sampler)
            .uniform("PostData", postData)
            .uniform("OutlineData", parameters)
            .end();
    }

    void bind(MeshRenderer renderer) {
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        renderer.sampler("u_RowOffsets", rows.getColorTextureView(), sampler)
            .sampler("u_ActiveTiles", tiles.getColorTextureView(), sampler);
    }

    void clear() {
        if (rows != null) { rows.destroyBuffers(); rows = null; }
        if (tiles != null) { tiles.destroyBuffers(); tiles = null; }
    }
}
