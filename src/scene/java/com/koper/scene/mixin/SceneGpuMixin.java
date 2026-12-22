package com.koper.scene.mixin;

import com.koper.scene.GpuMarks;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(VulkanCommandEncoder.class)
public abstract class SceneGpuMixin {
    @Shadow public abstract void writeTimestamp(GpuQueryPool pool, int index);
    @Inject(method = "createRenderPass", at = @At("HEAD"))
    private void scene$pass(RenderPassDescriptor descriptor, CallbackInfoReturnable<?> ci) {
        if (GpuMarks.ENABLED) GpuMarks.mark(descriptor.label().get(), this::writeTimestamp);
    }
    @Inject(method = "execute", at = @At("HEAD"))
    private void scene$compute(CallbackInfo ci) {
        if (GpuMarks.ENABLED) GpuMarks.mark(GpuMarks.caller() + "#" + GpuMarks.next(), this::writeTimestamp);
    }
    @Inject(method = "copyTextureToTexture", at = @At("HEAD"))
    private void scene$copy(CallbackInfo ci) {
        if (GpuMarks.ENABLED) GpuMarks.mark("copy " + GpuMarks.caller() + "#" + GpuMarks.next(), this::writeTimestamp);
    }
    @Inject(method = "clearColorTexture", at = @At("HEAD"))
    private void scene$clear(CallbackInfo ci) {
        if (GpuMarks.ENABLED) GpuMarks.mark("clear " + GpuMarks.caller() + "#" + GpuMarks.next(), this::writeTimestamp);
    }
    @Inject(method = "submit", at = @At("HEAD"))
    private void scene$submit(CallbackInfo ci) {
        if (GpuMarks.ENABLED) GpuMarks.mark("submit", this::writeTimestamp);
    }
}
