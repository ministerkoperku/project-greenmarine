package com.koper.scene.mixin;

import com.koper.scene.GpuMarks;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap = false)
public abstract class SceneIrisPhaseMixin {
    @Inject(method = "renderShadows", at = @At("HEAD"), remap = false)
    private void scene$shadow(CallbackInfo ci) { GpuMarks.gl("shadow"); }
    @Inject(method = "renderShadows", at = @At("RETURN"), remap = false)
    private void scene$gbuffers(CallbackInfo ci) { GpuMarks.gl("gbuffers"); }
    @Inject(method = "beginTranslucents", at = @At("RETURN"), remap = false)
    private void scene$translucents(CallbackInfo ci) { GpuMarks.gl("translucents"); }
    @Inject(method = "finalizeGameRendering", at = @At("RETURN"), remap = false)
    private void scene$rest(CallbackInfo ci) { GpuMarks.gl("gui/present"); }
}
