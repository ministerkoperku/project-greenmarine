package com.koper.greenmarine.client;

import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.frontend.*;

/** Binds uniforms of a pass that keeps one pipeline, leaving out names its shaders do not declare.
 * The host records those only for later pipelines of the pass, and for strict validation, which gets all of them. */
record PassUniforms(RenderPass pass,FrontendRenderPipeline pipeline) {
    static PassUniforms of(RenderPass pass,CompiledRenderPipeline compiled) {
        return new PassUniforms(pass,!FrontendGpuDevice.STRICT_VALIDATION && compiled instanceof FrontendRenderPipeline front?front:null);
    }
    boolean uses(String name) {return pipeline==null || pipeline.uniformIndices().containsKey(name);}
    void setUniform(String name,GpuTextureView view,GpuSampler sampler) {if(uses(name))pass.setUniform(name,view,sampler);}
    void setUniform(String name,GpuBufferSlice slice) {if(uses(name))pass.setUniform(name,slice);}
    void setUniform(String name,GpuBuffer buffer) {if(uses(name))pass.setUniform(name,buffer);}
}
