package com.koper.greenmarine.api.render;

import com.koper.greenmarine.api.pack.PackProgram;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import java.util.*;

/** Host-state-preserving world shader replacement, shared by both backends. */
public final class WorldPipeline extends RenderPipeline {
    private WorldPipeline(RenderPipeline host, Map<ShaderType,Identifier> shaders, ShaderDefines defines, List<BindGroupLayout> layouts, Identifier location,ColorTargetState[] colors,DepthStencilState depth) {
        super(location,shaders,defines,layouts,colors,
            depth,host.getPolygonMode(),host.isCull(),
            host.getVertexFormatBindings().toArray(com.mojang.renderpearl.api.vertex.VertexFormat[]::new),
            host.getPrimitiveTopology(),host.pushConstantSize(),host.getSortKey());
    }
    public static RenderPipeline decorate(RenderPipeline original,PackProgram program,Identifier location) {
        return decorate(original,program,location,false);
    }
    public static RenderPipeline decorate(RenderPipeline original,PackProgram program,Identifier location,boolean terrainAttributes) {
        return decorate(original,program,location,terrainAttributes,null);
    }
    public static RenderPipeline decorate(RenderPipeline original,PackProgram program,Identifier location,boolean terrainAttributes,com.koper.greenmarine.api.pack.PackResources resources) {
        var shaders=new EnumMap<ShaderType,Identifier>(ShaderType.class);shaders.putAll(original.getShaders());
        shaders.put(ShaderType.FRAGMENT,Identifier.parse(program.fragment()));
        if(program.vertex()!=null) shaders.put(ShaderType.VERTEX,Identifier.parse(program.vertex()));
        var layouts=new ArrayList<>(original.getBindGroupLayouts());
        for(var layout:layouts) for(var uniform:layout.uniforms())
            if(List.of("MarineFrame","MarineSurfaceFrame","MarineEnvironment","MarineMaterialFrame","MarineMaterialExtension","RaySurfaceFrame","RayFrame","VoxelFrame","MarineWhite","MarineOpaqueColor","MarineOpaqueDepth","MarineSurfaceNormalDepth","MarineSurfaceAlbedo","RaySurfaceLighting","RayReflection","RaySurfaceExtra","RayLighting","RayNormalDepth","RayAlbedo","VoxelMaterials","MarineHeightField","MarinePbrSpecular","MarinePbrNormal","MarinePbrPresence").contains(uniform.name()))
                throw new IllegalArgumentException("Host uniform conflicts with world binding: "+uniform.name());
        var uniforms=new ArrayList<BindGroupLayout.UniformDescription>(layouts.isEmpty()?List.of():layouts.getLast().uniforms());
        for(String name:List.of("MarineFrame","MarineSurfaceFrame","MarineEnvironment","RaySurfaceFrame","RayFrame","VoxelFrame","MarineMaterialFrame")) add(uniforms,name,UniformType.UNIFORM_BUFFER);
        for(String name:List.of("MarineWhite","MarineOpaqueColor","MarineOpaqueDepth","MarineSurfaceNormalDepth","MarineSurfaceAlbedo","RaySurfaceLighting","RayReflection","RaySurfaceExtra","RayLighting","RayNormalDepth","RayAlbedo","VoxelMaterials","MarineHeightField","MarinePbrSpecular","MarinePbrNormal","MarinePbrPresence")) add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER);
        add(uniforms,"MarineMaterialExtension",UniformType.UNIFORM_BUFFER);
        program.inputs().keySet().forEach(name->add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER));
        program.uniforms().keySet().forEach(name->add(uniforms,name,UniformType.UNIFORM_BUFFER));
        if(terrainAttributes && program.target()==PackProgram.Target.TERRAIN) {
            add(uniforms,"MarineTerrainVertices",UniformType.UNIFORM_BUFFER);
            if(!indirect(original))add(uniforms,"MarineTerrainDraws",UniformType.UNIFORM_BUFFER);
        }
        if(resources!=null) {
            for(var name:resources.buffers().keySet()) add(uniforms,name,UniformType.UNIFORM_BUFFER);
            for(var name:resources.images().keySet()) add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER);
        }
        if(layouts.isEmpty()) layouts.add(new BindGroupLayout(uniforms));else layouts.set(layouts.size()-1,new BindGroupLayout(uniforms));
        // Preprocessed Iris world programs already resolved their macros; vanilla host defines (e.g. EMISSIVE) break their GLSL.
        var defines=program.uniforms().containsKey("IrisUniforms")?packDefines(original):original.getShaderDefines();
        return new WorldPipeline(original,shaders,defines,layouts,location,original.getColorTargetStates().toArray(ColorTargetState[]::new),original.getDepthStencilState());
    }
    /** Complete pass attachment signature. Shader outputs not declared for this draw cannot write. */
    public static RenderPipeline attachments(RenderPipeline pipeline,Identifier location,List<GpuFormat> formats,Map<Integer,Integer> outputs) {
        return attachments(pipeline,location,formats,outputs,Map.of());
    }
    public static RenderPipeline attachments(RenderPipeline pipeline,Identifier location,List<GpuFormat> formats,Map<Integer,Integer> outputs,Map<Integer,com.koper.greenmarine.api.pack.PackBlend> blends) {
        var colors=new ColorTargetState[formats.size()];
        for(int slot=0;slot<colors.length;slot++) {
            var format=formats.get(slot);boolean writes=outputs.containsValue(slot);
            var host=pipeline.getColorTargetStates();
            var blending=host.isEmpty()?Optional.<BlendFunction>empty():host.getFirst().blendFunction();
            boolean integer=switch(format.componentType()) {case UINT_8,SINT_8,UINT_16,SINT_16,UINT_32,SINT_32->true;default->false;};
            if(integer || !writes)blending=Optional.empty();
            colors[slot]=new ColorTargetState(blending,format,writes?ColorTargetState.WRITE_ALL:ColorTargetState.WRITE_NONE);
        }
        // Preserve each ordinary host attachment's own blend and write mask, including OIT.
        for(var mapping:outputs.entrySet())if(mapping.getKey().equals(mapping.getValue()) && mapping.getKey()<pipeline.getColorTargetStates().size()) {
            int slot=mapping.getValue();var original=pipeline.getColorTargetStates().get(mapping.getKey());
            var format=formats.get(slot);
            boolean integer=switch(format.componentType()) {case UINT_8,SINT_8,UINT_16,SINT_16,UINT_32,SINT_32->true;default->false;};
            colors[slot]=new ColorTargetState(integer?Optional.empty():original.blendFunction(),format,original.writeMask());
        }
        // Apply explicit per-output pack blend overrides (e.g. blend.gbuffers_water.colortex11=off).
        if(blends!=null && !blends.isEmpty()) {
            for(var mapping:outputs.entrySet()) {
                var override=blends.get(mapping.getKey());
                if(override==null)continue;
                int slot=mapping.getValue();
                var format=formats.get(slot);
                boolean integer=switch(format.componentType()) {case UINT_8,SINT_8,UINT_16,SINT_16,UINT_32,SINT_32->true;default->false;};
                Optional<BlendFunction> fn=(!integer && override.enabled())
                    ? Optional.of(new BlendFunction(BlendFactor.valueOf(override.srcColor()),BlendFactor.valueOf(override.dstColor()),
                        BlendFactor.valueOf(override.srcAlpha()),BlendFactor.valueOf(override.dstAlpha())))
                    : Optional.empty();
                colors[slot]=new ColorTargetState(fn,format,colors[slot].writeMask());
            }
        }
        return new WorldPipeline(pipeline,pipeline.getShaders(),pipeline.getShaderDefines(),pipeline.getBindGroupLayouts(),location,colors,pipeline.getDepthStencilState());
    }
    public static RenderPipeline capture(RenderPipeline original,PackProgram program,Identifier location) {
        if(program.surface()==null || program.target()!=PackProgram.Target.TERRAIN) throw new IllegalArgumentException("Missing terrain surface program");
        var decorated=decorate(original,program,location);
        var shaders=new EnumMap<ShaderType,Identifier>(ShaderType.class);shaders.putAll(decorated.getShaders());
        shaders.put(ShaderType.FRAGMENT,Identifier.parse(program.surface()));
        var colors=new ColorTargetState[]{new ColorTargetState(Optional.empty(),GpuFormat.RGBA32_FLOAT,ColorTargetState.WRITE_ALL),
            new ColorTargetState(Optional.empty(),GpuFormat.RGBA16_FLOAT,ColorTargetState.WRITE_ALL)};
        return new WorldPipeline(original,shaders,original.getShaderDefines(),decorated.getBindGroupLayouts(),location,colors,new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,true));
    }
    /** Multidraw terrain reads per-section data from instance attributes. */
    public static boolean indirect(RenderPipeline host) {return host.getVertexFormatBindings().stream().filter(Objects::nonNull).count()>1;}
    /** Light-space terrain: forward depth, no culling, only the attachments someone reads. */
    public static RenderPipeline shadow(RenderPipeline host,PackProgram program,Identifier location,com.koper.greenmarine.api.pack.PackResources resources,List<GpuFormat> colors,Collection<Integer> written) {
        var uniforms=new ArrayList<BindGroupLayout.UniformDescription>();
        for(String name:List.of("Globals","Projection","TerrainUniform","MarineTerrainVertices"))add(uniforms,name,UniformType.UNIFORM_BUFFER);
        for(String name:List.of("Sampler0","Sampler2","MarinePbrNormal","MarinePbrSpecular"))add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER);
        program.inputs().keySet().forEach(name->add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER));
        program.uniforms().keySet().forEach(name->add(uniforms,name,UniformType.UNIFORM_BUFFER));
        for(var name:resources.buffers().keySet())add(uniforms,name,UniformType.UNIFORM_BUFFER);
        for(var name:resources.images().keySet())add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER);
        return new WorldPipeline(host,shadowShaders(program),location,List.of(new BindGroupLayout(uniforms)),shadowColors(colors,written),new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL,true),ShaderDefines.builder().build());
    }
    /** Entities, items and models from the light: the host's own bindings and vertex format, its depth test mirrored to forward depth. */
    public static RenderPipeline shadowFeature(RenderPipeline host,PackProgram program,Identifier location,com.koper.greenmarine.api.pack.PackResources resources,List<GpuFormat> colors,Collection<Integer> written) {
        var layouts=new ArrayList<>(host.getBindGroupLayouts());
        var uniforms=new ArrayList<BindGroupLayout.UniformDescription>(layouts.isEmpty()?List.of():layouts.getLast().uniforms());
        for(String name:List.of("MarinePbrNormal","MarinePbrSpecular"))add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER);
        program.inputs().keySet().forEach(name->add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER));
        program.uniforms().keySet().forEach(name->add(uniforms,name,UniformType.UNIFORM_BUFFER));
        for(var name:resources.buffers().keySet())add(uniforms,name,UniformType.UNIFORM_BUFFER);
        for(var name:resources.images().keySet())add(uniforms,name,UniformType.COMBINED_IMAGE_SAMPLER);
        if(layouts.isEmpty())layouts.add(new BindGroupLayout(uniforms));else layouts.set(layouts.size()-1,new BindGroupLayout(uniforms));
        var depth=host.getDepthStencilState();
        if(depth!=null)depth=new DepthStencilState(switch(depth.depthTest()) {
            case LESS_THAN->CompareOp.GREATER_THAN;case LESS_THAN_OR_EQUAL->CompareOp.GREATER_THAN_OR_EQUAL;
            case GREATER_THAN->CompareOp.LESS_THAN;case GREATER_THAN_OR_EQUAL->CompareOp.LESS_THAN_OR_EQUAL;default->depth.depthTest();
        },depth.writeDepth(),-depth.depthBiasScaleFactor(),-depth.depthBiasConstant());
        return new WorldPipeline(host,shadowShaders(program),location,layouts,shadowColors(colors,written),depth,packDefines(host));
    }
    /** The same host state under a name of its own, so draws of block entities can select a different program. */
    public static final class BlockEntity extends RenderPipeline {
        public static final String SUFFIX="/greenmarine_block_entity";
        public BlockEntity(RenderPipeline host) {
            super(host.getLocation().withSuffix(SUFFIX),host.getShaders(),host.getShaderDefines(),host.getBindGroupLayouts(),host.getColorTargetStates().toArray(ColorTargetState[]::new),
                host.getDepthStencilState(),host.getPolygonMode(),host.isCull(),host.getVertexFormatBindings().toArray(com.mojang.renderpearl.api.vertex.VertexFormat[]::new),
                host.getPrimitiveTopology(),host.pushConstantSize(),host.getSortKey());
        }
    }
    /** Glint pipelines scroll their texture matrix for the glint layer only; pack programs must not apply it to the item's own texture. */
    private static ShaderDefines packDefines(RenderPipeline host) {
        var defines=ShaderDefines.builder();
        for(var layout:host.getBindGroupLayouts())for(var uniform:layout.uniforms()) {
            if(uniform.name().equals("GlintSampler"))defines.define("MARINE_GLINT");
            if(uniform.name().equals("Sampler1"))defines.define("MARINE_OVERLAY");
        }
        return defines.build();
    }
    private static Map<ShaderType,Identifier> shadowShaders(PackProgram program) {
        var shaders=new EnumMap<ShaderType,Identifier>(ShaderType.class);
        shaders.put(ShaderType.VERTEX,Identifier.parse(program.vertex()));shaders.put(ShaderType.FRAGMENT,Identifier.parse(program.fragment()));
        return shaders;
    }
    private static ColorTargetState[] shadowColors(List<GpuFormat> colors,Collection<Integer> written) {
        var states=new ColorTargetState[colors.size()];
        for(int slot=0;slot<states.length;slot++)states[slot]=new ColorTargetState(Optional.empty(),colors.get(slot),written.contains(slot)?ColorTargetState.WRITE_ALL:ColorTargetState.WRITE_NONE);
        return states;
    }
    private WorldPipeline(RenderPipeline host,Map<ShaderType,Identifier> shaders,Identifier location,List<BindGroupLayout> layouts,ColorTargetState[] colors,DepthStencilState depth,ShaderDefines defines) {
        super(location,shaders,defines,layouts,colors,depth,host.getPolygonMode(),false,
            host.getVertexFormatBindings().toArray(com.mojang.renderpearl.api.vertex.VertexFormat[]::new),host.getPrimitiveTopology(),host.pushConstantSize(),host.getSortKey());
    }
    private static void add(List<BindGroupLayout.UniformDescription> uniforms,String name,UniformType type) {
        if(uniforms.stream().anyMatch(u->u.name().equals(name))) throw new IllegalArgumentException("Host uniform conflicts with world binding: "+name);
        uniforms.add(new BindGroupLayout.UniformDescription(name,type));
    }
}
