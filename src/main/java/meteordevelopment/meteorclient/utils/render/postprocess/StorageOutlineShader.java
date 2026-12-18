/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.render.postprocess;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuSampler;
import meteordevelopment.meteorclient.renderer.MeshRenderer;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.StorageESP;

public class StorageOutlineShader extends PostProcessShader {
    private static StorageESP storageESP;
    private final OutlineCache cache = new OutlineCache("Project U - Storage ESP");
    private GpuBufferSlice parameters;

    public StorageOutlineShader() { super(MeteorRenderPipelines.POST_OUTLINE); }

    @Override protected boolean shouldDraw() {
        if (storageESP == null) storageESP = Modules.get().get(StorageESP.class);
        return storageESP.isShader();
    }

    private boolean softGlow() { return storageESP.softGlow.get() && storageESP.shapeMode.get() != ShapeMode.Sides; }

    @Override protected RenderPipeline renderPipeline() {
        return softGlow() ? MeteorRenderPipelines.POST_OUTLINE_SOFT_GLOW : super.renderPipeline();
    }

    @Override protected void preparePass(GpuBufferSlice postData, GpuSampler sampler) {
        int core = storageESP.outlineWidth.get();
        int radius = core + (softGlow() ? storageESP.glowRadius.get() : 0);
        parameters = OutlineUniforms.write(radius, storageESP.fillOpacity.get() / 255.0f,
            storageESP.shapeMode.get().ordinal(), storageESP.glowStrength(), core);
        if (softGlow()) cache.prepare(framebuffer, postData, parameters, sampler);
    }

    @Override protected void setupPass(MeshRenderer renderer) {
        renderer.uniform("OutlineData", parameters);
        if (softGlow()) cache.bind(renderer);
    }

    @Override public void onResized(int width, int height) {
        super.onResized(width, height);
        cache.clear();
    }
}
