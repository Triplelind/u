/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import meteordevelopment.meteorclient.mixininterface.IRenderPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PipelineBuilder.class)
public abstract class PipelineBuilderMixin {
    @Inject(method = "compilePipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;Lcom/mojang/blaze3d/pipeline/ShaderSource;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline$Pending;", at = @At("RETURN"), cancellable = true)
    private void meteor$propagateLineSmooth(RenderPipeline pipeline, RenderPassLayout.Subpass subpass, ShaderSource source, CallbackInfoReturnable<CompiledRenderPipeline.Pending> cir) {
        CompiledRenderPipeline.Pending pending = cir.getReturnValue();
        boolean lineSmooth = ((IRenderPipeline) pipeline).meteor$getLineSmooth();
        cir.setReturnValue(() -> {
            CompiledRenderPipeline compiled = pending.finishCompile();
            if (compiled instanceof FrontendRenderPipeline frontend && frontend.backendRenderPipeline() instanceof IRenderPipeline backend) {
                backend.meteor$setLineSmooth(lineSmooth);
            }
            return compiled;
        });
    }
}
