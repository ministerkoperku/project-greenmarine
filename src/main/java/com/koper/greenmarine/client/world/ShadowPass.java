package com.koper.greenmarine.client.world;

import com.koper.greenmarine.api.pack.*;
import com.koper.greenmarine.api.render.WorldPipeline;
import com.koper.greenmarine.client.*;
import com.koper.greenmarine.client.iris.IrisFrameInputs;
import com.koper.greenmarine.client.terrain.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.joml.*;
import java.nio.*;
import java.util.*;

/** Redraws the host's own terrain heaps from the light with the pack's shadow programs. */
public final class ShadowPass implements AutoCloseable {
    private static final class Group {
        GpuBuffer vertices,indices;
        IndexType indexType;
        int[] commands=new int[5*256];
        int draws;
        GpuBufferSlice uploaded;
        void add(int indexCount,int firstIndex,int baseVertex,int section) {
            if((draws+1)*5>commands.length)commands=Arrays.copyOf(commands,commands.length*2);
            int at=draws++*5;
            commands[at]=indexCount;commands[at+1]=1;commands[at+2]=firstIndex;commands[at+3]=baseVertex;commands[at+4]=section;
        }
    }
    private static final ChunkSectionLayer[] LAYERS=ChunkSectionLayer.values();
    private static final ObjectArrayList<SectionRenderDispatcher.RenderSection> CASTERS=new ObjectArrayList<>(),UPDATES=new ObjectArrayList<>();
    private static boolean collecting;
    private final List<List<Group>> groups=new ArrayList<>();
    private final Map<PackProgram,CompiledRenderPipeline> pipelines=new IdentityHashMap<>();
    private ByteBuffer scratch=ByteBuffer.allocateDirect(1<<16).order(ByteOrder.nativeOrder());
    private int[] sections=new int[4*1024];
    private int sectionCount,maximumIndices;
    private long draws;
    private final ShadowCasters features=new ShadowCasters();

    public ShadowPass() {for(var ignored:LAYERS)groups.add(new ArrayList<>());}
    public long draws() {return draws;}

    /** Last frame's casters join the host's update scan; a section entering the volume is built one frame later. */
    public static ObjectArrayList<SectionRenderDispatcher.RenderSection> withCasters(ObjectArrayList<SectionRenderDispatcher.RenderSection> visible) {
        if(!collecting || CASTERS.isEmpty())return visible;
        UPDATES.clear();UPDATES.addAll(visible);UPDATES.addAll(CASTERS);
        return UPDATES;
    }

    public void render(CommandEncoder encoder,PackCatalog.LoadedPack pack,IrisFrameInputs.Snapshot snapshot,double x,double y,double z,
                       GpuTextureView depth,GpuTextureView opaqueDepth,Map<String,GpuTextureView> colors) {
        var shadow=pack.definition().shadow();
        var inputs=snapshot.resolve(Set.of("shadowModelView","shadowProjection","gbufferModelView","gbufferProjection"));
        var modelView=new Matrix4f().set((float[])inputs.get("shadowModelView"));
        // The host-facing projection is zero-to-one; the adapter restores OpenGL's range for the pack.
        var projection=new Matrix4f().set((float[])inputs.get("shadowProjection"));
        var hostProjection=new Matrix4f().m22(.5f).m32(.5f).mul(projection);
        var view=new Matrix4f().set((float[])inputs.get("gbufferProjection")).mul(new Matrix4f().set((float[])inputs.get("gbufferModelView")));
        var light=new Vector3f(modelView.m02(),modelView.m12(),modelView.m22()).normalize();
        if(shadow.terrain())collect(shadow,new ShadowCuller(shadow.culling(),ShadowCuller.casterDistance(shadow),shadow.voxelDistance(),view,light),x,y,z);
        else clear();

        var infos=sectionCount==0?null:upload(encoder,sections,sectionCount*4,GpuBuffer.USAGE_VERTEX);
        for(var layer:groups)for(var group:layer)if(group.draws>0)group.uploaded=upload(encoder,group.commands,group.draws*5,GpuBuffer.USAGE_INDIRECT_PARAMETERS);
        var client=Minecraft.getInstance();
        var atlas=client.getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS).getTextureView();
        long alignment=RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment();
        scratch.clear();modelView.get(0,scratch);scratch.putInt(64,atlas.getWidth(0)).putInt(68,atlas.getHeight(0)).putLong(72,0).position(0).limit(80);
        var terrain=encoder.transientMemory().uploadGpu(scratch,alignment,GpuBuffer.USAGE_UNIFORM);
        scratch.clear();hostProjection.get(0,scratch);scratch.position(0).limit(64);
        var projectionBlock=encoder.transientMemory().uploadGpu(scratch,alignment,GpuBuffer.USAGE_UNIFORM);
        var specular=WorldPrograms.pbrSpecular(encoder);var normal=WorldPrograms.pbrNormal(encoder);

        for(int stage=0;stage<2;stage++) {
            boolean translucent=stage==1;
            if(translucent) {
                features.render(pack,modelView,hostProjection,CASTERS,shadowFrustum(shadow,view,light,x,y,z),depth,colors);
                if(opaqueDepth!=null)encoder.copyTextureToTexture(depth.texture(),opaqueDepth.texture(),0,0,0,0,0,shadow.resolution(),shadow.resolution());
                if(!shadow.translucent() || groups.get(ChunkSectionLayer.TRANSLUCENT.ordinal()).stream().noneMatch(group->group.draws>0))continue;
            }
            var descriptor=RenderPassDescriptor.builder(()->translucent?"Pack shadow translucents":"Pack shadow terrain");
            for(var entry:colors.entrySet()) {
                var clear=shadow.colors().get(entry.getKey());
                descriptor.withColorAttachment(entry.getValue(),!translucent && clear.clearEachFrame()?Optional.of(new Vector4f(clear.clear().get(0).floatValue(),clear.clear().get(1).floatValue(),
                    clear.clear().get(2).floatValue(),clear.clear().get(3).floatValue())):Optional.empty());
            }
            descriptor.withDepthAttachment(depth,translucent?OptionalDouble.empty():OptionalDouble.of(1));
            try(var pass=encoder.createRenderPass(descriptor.build())) {
                for(var layer:LAYERS)if(layer.translucent()==translucent)draw(pass,pack,layer,colors,infos,terrain,projectionBlock,atlas,specular,normal);
            }
        }
        for(var layer:groups)for(var group:layer)group.uploaded=null;
    }
    /** Entities use the terrain's caster volume scaled by the pack's own entity distance. */
    private static ShadowCasters.Volume shadowFrustum(PackShadow shadow,Matrix4f view,Vector3f light,double x,double y,double z) {
        float distance=ShadowCuller.casterDistance(shadow);
        if(shadow.entityMultiplier()>=0 && Float.isFinite(distance))distance*=shadow.entityMultiplier();
        return new ShadowCasters.Volume(new ShadowCuller(shadow.culling(),distance,shadow.voxelDistance(),view,light),x,y,z);
    }

    private void draw(RenderPass pass,PackCatalog.LoadedPack pack,ChunkSectionLayer layer,Map<String,GpuTextureView> colors,GpuBufferSlice infos,GpuBufferSlice terrain,
                      GpuBufferSlice projection,GpuTextureView atlas,GpuTextureView specular,GpuTextureView normal) {
        var layerGroups=groups.get(layer.ordinal());
        if(infos==null || layerGroups.stream().noneMatch(group->group.draws>0))return;
        var host=layer.pipeline(true);var program=pack.definition().shadow().program(host.getLocation().toString());
        if(program==null)return;
        pass.setPipeline(pipelines.computeIfAbsent(program,key->compile(pack,key,host,colors)));
        var linear=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);var nearest=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("TerrainUniform",terrain);pass.setUniform("Projection",projection);
        pass.setUniform("Sampler0",atlas,RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE,AddressMode.CLAMP_TO_EDGE,FilterMode.NEAREST,FilterMode.NEAREST,true));
        pass.setUniform("Sampler2",Minecraft.getInstance().gameRenderer.lightmap(),linear);
        pass.setUniform("MarinePbrNormal",normal,nearest);pass.setUniform("MarinePbrSpecular",specular,nearest);
        WorldPrograms.bindInputs(pass,program);
        pass.setVertexBuffer(1,infos);
        var sequential=RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        int limit=RenderSystem.getDevice().getDeviceInfo().limits().maxDrawIndirectDrawCount();
        for(var group:layerGroups) {
            var records=group.draws==0?null:TerrainMirror.slice(group.vertices);
            if(records==null)continue;
            pass.setUniform(TerrainDrawBindings.VERTICES,records);
            pass.setVertexBuffer(0,group.vertices.slice());
            if(group.indices==null)pass.setIndexBuffer(sequential.getBuffer(maximumIndices),sequential.type());
            else pass.setIndexBuffer(group.indices,group.indexType);
            for(int first=0;first<group.draws;first+=limit) {
                int count=java.lang.Math.min(limit,group.draws-first);
                pass.drawIndexedIndirect(group.uploaded.slice(first*20L,count*20L),count);draws++;
            }
        }
    }

    private CompiledRenderPipeline compile(PackCatalog.LoadedPack pack,PackProgram program,RenderPipeline host,Map<String,GpuTextureView> colors) {
        var resources=pack.definition().resources();
        var storage=new LinkedHashMap<String,RasterStorage.Kind>();
        storage.put(TerrainDrawBindings.VERTICES,RasterStorage.Kind.BUFFER);
        resources.buffers().keySet().forEach(name->storage.put(name,RasterStorage.Kind.BUFFER));
        resources.images().keySet().forEach(name->storage.put(name,RasterStorage.Kind.IMAGE));
        var location=Identifier.fromNamespaceAndPath("greenmarine","shadow/"+Integer.toUnsignedString((pack.definition().id()+program.vertex()+colors.keySet()+storage).hashCode()));
        // Attachments follow the pack's declared colours; a colour nobody samples is not allocated and its write is dropped.
        var names=List.copyOf(colors.keySet());var mapping=new TreeMap<Integer,Integer>();
        program.outputs().forEach((output,name)->{if(names.contains(name))mapping.put(output,names.indexOf(name));});
        var formats=new ArrayList<GpuFormat>();for(var view:colors.values())formats.add(view.texture().getFormat());
        var definition=WorldPipeline.shadow(host,program,location,resources,formats,mapping.values());
        RasterStorage.declare(location.toString(),storage);
        try(var source=new WorldShaders(pack,false,program,mapping,definition)) {
            var compiled=RenderSystem.getDevice().compilePipeline(definition,source,Runnable::run).join().finishCompile();
            if(compiled==null)throw new IllegalArgumentException("Unable to compile shadow program "+program.vertex());
            return compiled;
        }
    }

    private void clear() {
        sectionCount=0;maximumIndices=0;CASTERS.clear();
        for(var layer:groups)for(var group:layer) {group.draws=0;group.vertices=group.indices=null;}
    }
    private void collect(PackShadow shadow,ShadowCuller culler,double x,double y,double z) {
        clear();collecting=true;
        var renderer=Minecraft.getInstance().levelRenderer;var area=renderer.viewArea();var dispatcher=renderer.sectionRenderDispatcher();
        if(area==null || dispatcher==null)return;
        int radius=(int)java.lang.Math.min(area.getViewDistance(),java.lang.Math.ceil(ShadowCuller.casterDistance(shadow)/16d)+1);
        int cx=(int)java.lang.Math.floor(x)>>4,cy=(int)java.lang.Math.floor(y)>>4,cz=(int)java.lang.Math.floor(z)>>4;
        int minY=java.lang.Math.max(area.minSectionY(),cy-radius),maxY=java.lang.Math.min(area.maxSectionY(),cy+radius);
        var position=new BlockPos.MutableBlockPos();
        dispatcher.lock();
        try {
            for(int sz=cz-radius;sz<=cz+radius;sz++)for(int sx=cx-radius;sx<=cx+radius;sx++) {
                float x0=(float)(sx*16-x),z0=(float)(sz*16-z);
                if(!culler.visible(x0,(float)(minY*16-y),z0,x0+16,(float)(maxY*16+16-y),z0+16))continue;
                for(int sy=minY;sy<=maxY;sy++) {
                    float y0=(float)(sy*16-y);
                    if(!culler.visible(x0,y0,z0,x0+16,y0+16,z0+16))continue;
                    var section=area.getRenderSectionAt(position.set(sx<<4,sy<<4,sz<<4));
                    if(section==null)continue;
                    CASTERS.add(section);
                    var mesh=section.getSectionMesh();
                    if(mesh.hasRenderableLayers())add(section,mesh,dispatcher,shadow.translucent());
                }
            }
        } finally {dispatcher.unlock();}
    }
    private void add(SectionRenderDispatcher.RenderSection section,SectionMesh mesh,SectionRenderDispatcher dispatcher,boolean translucent) {
        int index=-1;
        for(var layer:LAYERS) {
            if(layer.translucent() && !translucent)continue;
            var draw=mesh.getSectionDraw(layer);if(draw==null)continue;
            var slice=dispatcher.getRenderSectionSlice(mesh,layer);
            if(slice==null || draw.hasCustomIndexBuffer() && slice.indexBuffer()==null)continue;
            if(index<0) {
                index=sectionCount++;
                if(sectionCount*4>sections.length)sections=Arrays.copyOf(sections,sections.length*2);
                var origin=section.getRenderOrigin();
                sections[index*4]=origin.getX();sections[index*4+1]=origin.getY();sections[index*4+2]=origin.getZ();sections[index*4+3]=Float.floatToRawIntBits(1);
            }
            var indices=draw.hasCustomIndexBuffer()?slice.indexBuffer():null;var type=draw.hasCustomIndexBuffer()?draw.indexType():null;
            if(indices==null)maximumIndices=java.lang.Math.max(maximumIndices,draw.indexCount());
            group(layer,slice.vertexBuffer(),indices,type).add(draw.indexCount(),indices==null?0:(int)(slice.indexBufferOffset()/type.bytes),
                (int)(slice.vertexBufferOffset()/layer.vertexFormat().getVertexSize()),index);
        }
    }
    private Group group(ChunkSectionLayer layer,GpuBuffer vertices,GpuBuffer indices,IndexType type) {
        var layerGroups=groups.get(layer.ordinal());
        for(var group:layerGroups) {
            if(group.vertices==null) {group.vertices=vertices;group.indices=indices;group.indexType=type;}
            if(group.vertices==vertices && group.indices==indices && group.indexType==type)return group;
        }
        var group=new Group();group.vertices=vertices;group.indices=indices;group.indexType=type;layerGroups.add(group);return group;
    }
    private GpuBufferSlice upload(CommandEncoder encoder,int[] values,int count,int usage) {
        if(scratch.capacity()<count*4)scratch=ByteBuffer.allocateDirect(Integer.highestOneBit(count*4)*2).order(ByteOrder.nativeOrder());
        scratch.clear();scratch.asIntBuffer().put(values,0,count);scratch.position(0).limit(count*4);
        return encoder.transientMemory().uploadGpu(scratch,16,usage);
    }
    @Override public void close() {
        features.close();pipelines.values().forEach(CompiledRenderPipeline::close);pipelines.clear();clear();UPDATES.clear();collecting=false;
        for(var layer:groups)layer.clear();
    }
}
