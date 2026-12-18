/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.utils.render.postprocess;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuSampler;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.MeshRenderer;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.ESP;
import net.minecraft.world.entity.Entity;

public class EntityOutlineShader extends EntityShader {
    private static ESP esp;
    private static final int MIN_CACHED_WIDTH = 5;
    private final OutlineCache cache = new OutlineCache("Project U - Entity ESP");
    private GpuBufferSlice parameters;

    public EntityOutlineShader() { super(MeteorRenderPipelines.POST_OUTLINE); }

    @Override protected boolean shouldDraw() {
        if (esp == null) esp = Modules.get().get(ESP.class);
        return esp.isShader();
    }

    @Override public boolean shouldDraw(Entity entity) { return shouldDraw() && !esp.shouldSkip(entity); }

    private boolean softGlow() { return esp.softGlow.get() && esp.shapeMode.get() != ShapeMode.Sides; }
    private boolean cacheRows() {
        return softGlow() || (esp.distanceFieldOutline.get() && esp.cacheWideOutlines.get()
            && esp.outlineWidth.get() >= MIN_CACHED_WIDTH && esp.shapeMode.get() != ShapeMode.Sides);
    }

    @Override protected RenderPipeline renderPipeline() {
        if (softGlow()) return MeteorRenderPipelines.POST_OUTLINE_SOFT_GLOW;
        if (!esp.distanceFieldOutline.get()) return super.renderPipeline();
        return cacheRows() ? MeteorRenderPipelines.POST_OUTLINE_CACHED : MeteorRenderPipelines.POST_OUTLINE_DISTANCE;
    }

    @Override protected void preparePass(GpuBufferSlice postData, GpuSampler sampler) {
        int core = esp.outlineWidth.get();
        int radius = core + (softGlow() ? esp.glowRadius.get() : 0);
        parameters = OutlineUniforms.write(radius, esp.fillOpacity.get().floatValue(), esp.shapeMode.get().ordinal(),
            esp.glowStrength(), core);
        if (cacheRows()) cache.prepare(framebuffer, postData, parameters, sampler);
    }

    @Override protected void setupPass(MeshRenderer renderer) {
        renderer.uniform("OutlineData", parameters);
        if (cacheRows()) cache.bind(renderer);
    }

    @Override public void onResized(int width, int height) {
        super.onResized(width, height);
        cache.clear();
    }
}
