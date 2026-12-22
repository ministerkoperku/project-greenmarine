package com.koper.greenmarine.client;

import com.koper.greenmarine.api.pack.*;
import com.koper.greenmarine.api.render.ShaderProgram;
import com.koper.greenmarine.api.render.VolumeSpec;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import java.util.*;

/** Owned shadow depth/colour maps, drawn by the pack's shadow programs, and a 1x1x1 empty 3D fallback. */
final class ShadowTargets implements AutoCloseable {
    private static final int EMPTY_RESOLUTION = 16;
    private static final class Owned implements AutoCloseable {
        GpuTexture texture;
        GpuTextureView view;
        @Override public void close() { if (view != null) view.close(); if (texture != null) texture.close(); }
    }

    private final Map<PackShadowSource, Owned> images = new EnumMap<>(PackShadowSource.class);
    private final com.koper.greenmarine.client.world.ShadowPass pass = new com.koper.greenmarine.client.world.ShadowPass();
    private PackShadow shadow;
    private final Map<GpuFormat, CompiledRenderPipeline> rtPresentPipelines = new HashMap<>();

    boolean active() { return !images.isEmpty(); }

    void prepare(Set<PackShadowSource> sampled, PackShadow shadow, CommandEncoder encoder) {
        if (sampled.isEmpty() && shadow == null) { close(); return; }
        var required = EnumSet.noneOf(PackShadowSource.class); required.addAll(sampled);
        // Voxelizing packs may use only the storage writes of this pass; it still needs its depth attachment.
        if (shadow != null) required.add(PackShadowSource.SHADOW_DEPTH0);
        if (!images.keySet().equals(required) || this.shadow != shadow) {
            close(); this.shadow = shadow;
            int size = shadow == null ? EMPTY_RESOLUTION : shadow.resolution();
            try {
                var device = RenderSystem.getDevice();
                for (var source : required) {
                    var image = new Owned();
                    images.put(source, image);
                    if (source.dimensions() == 3) {
                        image.texture = HostImages.create(device, "GreenMarine " + source.source(), new VolumeSpec(GpuFormat.RGBA8_UNORM, 1, 1, 1));
                        image.view = device.createTextureView(image.texture);
                        HostImages.clear(encoder, image.texture);
                        continue;
                    }
                    var color = shadow == null ? null : shadow.colors().get(source.source());
                    var format = source.depth() ? GpuFormat.D32_FLOAT : color == null ? GpuFormat.RGBA8_UNORM : PackCompute.format(color.format());
                    image.texture = device.createTexture("GreenMarine " + source.source(),
                        GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST,
                        format, size, size, 1, 1);
                    image.view = device.createTextureView(image.texture);
                    if (source.depth()) encoder.clearDepthTexture(image.texture, 1);
                    else encoder.clearColorTexture(image.texture, color == null ? new Vector4f(1) : new Vector4f(color.clear().get(0).floatValue(),
                        color.clear().get(1).floatValue(), color.clear().get(2).floatValue(), color.clear().get(3).floatValue()));
                }
            } catch (RuntimeException | LinkageError failure) { close(); throw failure; }
        }
    }

    /** Draws the pack's own shadow programs; without them the maps stay cleared, exactly like a pack without shadows. */
    void render(CommandEncoder encoder,PackCatalog.LoadedPack pack,com.koper.greenmarine.client.iris.IrisFrameInputs.Snapshot snapshot,double x,double y,double z) {
        var depth=images.get(PackShadowSource.SHADOW_DEPTH0);
        if(shadow==null || depth==null || snapshot==null)return;
        var colors=new LinkedHashMap<String,GpuTextureView>();
        for(var source:List.of(PackShadowSource.SHADOW_COLOR0,PackShadowSource.SHADOW_COLOR1))if(images.containsKey(source))colors.put(source.source(),images.get(source).view);
        pass.render(encoder,pack,snapshot,x,y,z,depth.view,images.containsKey(PackShadowSource.SHADOW_DEPTH1)?images.get(PackShadowSource.SHADOW_DEPTH1).view:null,colors);
    }

    GpuTextureView read(PackShadowSource source) {
        var image = images.get(source);
        return image == null ? null : image.view;
    }

    boolean owns(GpuTextureView view) {
        for (var image : images.values()) if (image.view == view) return true;
        return false;
    }

    /** Optional Hardware RT presentation pass: blends Vulkan Ray Query sun occlusion and GI bounce without modifying pack shaders. */
    void presentWithHardwareRt(CommandEncoder encoder, GpuTextureView target, GpuTextureView sceneColor,
                               GpuTextureView forwardDepth, GpuTextureView rayLighting, GpuTextureView rayNormalDepth) {
        var format = target.texture().getFormat();
        var pipeline = rtPresentPipelines.computeIfAbsent(format, this::compileRtPresent);
        var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        var descriptor = RenderPassDescriptor.builder(() -> "GreenMarine Hardware RT integration")
            .withColorAttachment(target).build();
        try (var pass = encoder.createRenderPass(descriptor)) {
            pass.setPipeline(pipeline);
            pass.setUniform("SceneColor", sceneColor, linear);
            pass.setUniform("ForwardDepth", forwardDepth != null ? forwardDepth : rayNormalDepth, nearest);
            pass.setUniform("RayLighting", rayLighting, linear);
            pass.setUniform("RayNormalDepth", rayNormalDepth, nearest);
            pass.draw(3, 1, 0, 0);
        }
    }

    private CompiledRenderPipeline compileRtPresent(GpuFormat format) {
        var vertex = Identifier.parse("greenmarine:rt_present_vertex");
        var fragment = Identifier.parse("greenmarine:rt_present_" + format.name().toLowerCase(Locale.ROOT));
        var layout = BindGroupLayout.builder()
            .withUniform("SceneColor", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("ForwardDepth", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("RayLighting", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("RayNormalDepth", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();
        var pipeline = RenderPipeline.builder().withLocation(fragment)
            .withVertexShader(vertex).withFragmentShader(fragment)
            .withBindGroupLayout(layout)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
            .withColorTargetState(0, new ColorTargetState(Optional.empty(), format, ColorTargetState.WRITE_ALL))
            .build();
        String vsh = """
            #version 450
            layout(location=0) out vec2 uv;
            void main() {
                vec2 p = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
                uv = p;
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
            }
            """;
        String fsh = """
            #version 450
            uniform sampler2D SceneColor;
            uniform sampler2D ForwardDepth;
            uniform sampler2D RayLighting;
            uniform sampler2D RayNormalDepth;
            layout(location=0) in vec2 uv;
            layout(location=0) out vec4 fragColor;
            void main() {
                vec4 base = texture(SceneColor, uv);
                float depth = texture(ForwardDepth, uv).r;
                if (depth >= 0.9999) {
                    fragColor = base;
                    return;
                }
                vec4 rtLight = texture(RayLighting, uv);
                vec4 rtNd = texture(RayNormalDepth, uv);
                float rtDist = rtNd.w;
                float fade = rtDist > 0.0 ? (1.0 - smoothstep(64.0, 128.0, rtDist)) : 0.0;
                // Hardware RT sun visibility (rtLight.a) tightens overhang/cave shadows; rtLight.rgb adds subtle indirect bounce.
                float sunVis = clamp(rtLight.a, 0.0, 1.0);
                float shadowMod = mix(1.0, mix(0.62, 1.04, sunVis), fade * 0.85);
                vec3 giBounce = max(rtLight.rgb, vec3(0.0)) * (0.08 * fade * (1.0 - 0.5 * sunVis));
                vec3 outRgb = base.rgb * shadowMod + giBounce;
                fragColor = vec4(outRgb, base.a);
            }
            """;
        var program = new ShaderProgram(pipeline, Map.of(vertex, vsh, fragment, fsh), Map.of(), Map.of());
        try (var sources = new ProgramSources(program, ComputeBackend.vulkan(RenderSystem.getDevice()) != null)) {
            var compiled = RenderSystem.getDevice().compilePipeline(pipeline, sources, Runnable::run).join().finishCompile();
            if (compiled == null) throw new IllegalStateException("Unable to compile Hardware RT present pipeline");
            return compiled;
        }
    }

    @Override public void close() {
        images.values().forEach(Owned::close);
        images.clear();
        pass.close(); shadow = null;
        rtPresentPipelines.values().forEach(CompiledRenderPipeline::close);
        rtPresentPipelines.clear();
    }
}
