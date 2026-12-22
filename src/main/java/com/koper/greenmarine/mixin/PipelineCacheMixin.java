package com.koper.greenmarine.mixin;

import com.mojang.blaze3d.pipeline.PipelineCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import java.util.concurrent.Executor;

/**
 * The host joins this compile at once on the render thread. In the shared pool it can wait forever behind section
 * builds that are themselves waiting for the render thread to drain terrain staging memory.
 */
@Mixin(PipelineCache.class)
public abstract class PipelineCacheMixin {
    @ModifyArg(method="get",at=@At(value="INVOKE",target="Lcom/mojang/renderpearl/api/device/GpuDevice;compilePipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/ShaderSource;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"),index=2)
    private Executor greenmarine$inline(Executor pool) { return Runnable::run; }
}
