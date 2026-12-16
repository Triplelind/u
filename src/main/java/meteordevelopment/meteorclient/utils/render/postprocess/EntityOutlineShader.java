package meteordevelopment.meteorclient.utils.render.postprocess;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.FilterMode;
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
    private TextureTarget rowOffsets;
    private TextureTarget activeTiles;
    private GpuBufferSlice parameters;

    public EntityOutlineShader() {
        super(MeteorRenderPipelines.POST_OUTLINE);
    }

    @Override
    protected boolean shouldDraw() {
        if (esp == null) esp = Modules.get().get(ESP.class);
        return esp.isShader();
    }

    @Override
    public boolean shouldDraw(Entity entity) {
        if (!shouldDraw()) return false;
        return !esp.shouldSkip(entity);
    }

    @Override
    protected RenderPipeline renderPipeline() {
        if (!esp.distanceFieldOutline.get()) return super.renderPipeline();
        return cacheRows() ? MeteorRenderPipelines.POST_OUTLINE_CACHED : MeteorRenderPipelines.POST_OUTLINE_DISTANCE;
    }

    private boolean cacheRows() {
        return esp.distanceFieldOutline.get() && esp.cacheWideOutlines.get()
            && esp.outlineWidth.get() >= MIN_CACHED_WIDTH && esp.shapeMode.get() != ShapeMode.Sides;
    }

    @Override
    protected void preparePass(GpuBufferSlice postData, GpuSampler sampler) {
        parameters = OutlineUniforms.write(
            esp.outlineWidth.get(),
            esp.fillOpacity.get().floatValue(),
            esp.shapeMode.get().ordinal(),
            esp.glowMultiplier.get().floatValue()
        );

        if (!cacheRows()) return;
        if (rowOffsets == null) {
            rowOffsets = new TextureTarget("Project U - ESP row offsets", framebuffer.width, framebuffer.height,
                GpuFormat.R8_UNORM, null);
            activeTiles = new TextureTarget("Project U - ESP active tiles",
                Math.ceilDiv(framebuffer.width, MeteorRenderPipelines.OUTLINE_TILE_SIZE),
                Math.ceilDiv(framebuffer.height, MeteorRenderPipelines.OUTLINE_TILE_SIZE),
                GpuFormat.R8_UNORM, null);
        }

        MeshRenderer.begin()
            .attachments(activeTiles)
            .colorOnlyLayout(MeteorRenderPipelines.OUTLINE_CACHE_LAYOUT)
            .pipeline(MeteorRenderPipelines.POST_OUTLINE_TILES)
            .fullscreen()
            .sampler("u_Texture", framebuffer.getColorTextureView(), sampler)
            .uniform("PostData", postData)
            .uniform("OutlineData", parameters)
            .end();

        MeshRenderer.begin()
            .attachments(rowOffsets)
            .colorOnlyLayout(MeteorRenderPipelines.OUTLINE_CACHE_LAYOUT)
            .pipeline(MeteorRenderPipelines.POST_OUTLINE_ROW)
            .fullscreen()
            .sampler("u_Texture", framebuffer.getColorTextureView(), sampler)
            .sampler("u_ActiveTiles", activeTiles.getColorTextureView(), sampler)
            .uniform("PostData", postData)
            .uniform("OutlineData", parameters)
            .end();
    }

    @Override
    protected void setupPass(MeshRenderer renderer) {
        renderer.uniform("OutlineData", parameters);
        if (cacheRows()) {
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            renderer.sampler("u_RowOffsets", rowOffsets.getColorTextureView(), sampler)
                .sampler("u_ActiveTiles", activeTiles.getColorTextureView(), sampler);
        }
    }

    @Override
    public void onResized(int width, int height) {
        super.onResized(width, height);
        // Allocate the scratch texture again only when a wide outline actually needs it.
        if (rowOffsets != null) {
            rowOffsets.destroyBuffers();
            rowOffsets = null;
        }
        if (activeTiles != null) {
            activeTiles.destroyBuffers();
            activeTiles = null;
        }
    }
}
