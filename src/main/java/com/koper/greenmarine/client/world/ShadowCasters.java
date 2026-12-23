package com.koper.greenmarine.client.world;

import com.koper.greenmarine.api.pack.*;
import com.koper.greenmarine.api.render.WorldPipeline;
import com.koper.greenmarine.client.*;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import java.util.*;

/** Entities, block entities and their items, submitted a second time from the light with the pack's shadow programs. */
public final class ShadowCasters implements AutoCloseable {
    static final class Volume extends Frustum {
        private final ShadowCuller culler;
        private final double x,y,z;
        Volume(ShadowCuller culler,double x,double y,double z) {super(new Matrix4f(),new Matrix4f());this.culler=culler;this.x=x;this.y=y;this.z=z;prepare(x,y,z);}
        @Override public boolean isVisible(AABB box) {
            return culler.visible((float)(box.minX-x),(float)(box.minY-y),(float)(box.minZ-z),(float)(box.maxX-x),(float)(box.maxY-y),(float)(box.maxZ-z));
        }
    }
    private static ShadowCasters active;
    private final Map<String,CompiledRenderPipeline> variants=new HashMap<>();
    private final Map<CompiledRenderPipeline,PackProgram> programs=new IdentityHashMap<>();
    private final SubmitNodeStorage submits=new SubmitNodeStorage();
    private RenderBuffers buffers;
    private FeatureRenderDispatcher dispatcher;
    private ProjectionMatrixBuffer projections;
    private PackCatalog.LoadedPack pack;
    private Map<String,GpuTextureView> colors;
    private GpuTextureView normal,specular;

    public static boolean drawing() {return active!=null;}
    /** Text, lines and other formats the pack has no shadow program for do not cast. */
    public static boolean skips(CompiledRenderPipeline pipeline) {return active!=null && !active.programs.containsKey(pipeline) && active.program(pipeline)==null;}
    static CompiledRenderPipeline select(CompiledRenderPipeline pipeline) {return active.programs.containsKey(pipeline) || active.program(pipeline)==null?pipeline:active.variant((FrontendRenderPipeline)pipeline);}
    static void bind(RenderPass pass,CompiledRenderPipeline pipeline) {
        var program=active.programs.get(pipeline);if(program==null)return;
        var nearest=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        pass.setUniform("MarinePbrNormal",active.normal,nearest);pass.setUniform("MarinePbrSpecular",active.specular,nearest);
        WorldPrograms.bindInputs(pass,program);
    }

    void render(PackCatalog.LoadedPack pack,Matrix4f modelView,Matrix4f projection,List<SectionRenderDispatcher.RenderSection> sections,Volume volume,GpuTextureView depth,Map<String,GpuTextureView> colors) {
        var shadow=pack.definition().shadow();
        if(shadow.feature(PackProgram.Target.SHADOW_ENTITY)==null && shadow.feature(PackProgram.Target.SHADOW_BLOCK)==null)return;
        var client=Minecraft.getInstance();var renderer=client.gameRenderer;
        if(client.level==null || client.player==null)return;
        if(dispatcher==null) {
            buffers=new RenderBuffers(1);
            dispatcher=new FeatureRenderDispatcher(buffers,client.getModelManager(),client.getAtlasManager(),client.font,renderer.gameRenderState());
            projections=new ProjectionMatrixBuffer("GreenMarine shadow casters");
        }
        var camera=renderer.gameRenderState().levelRenderState.cameraRenderState;var pose=new PoseStack();
        int submitted;FeatureIds.worldPass(true);
        try {submitted=(shadow.entities() || shadow.player()?entities(client,shadow.entities(),volume,camera,pose):0)
            +(shadow.blockEntities()?blockEntities(client,sections,camera,pose):0);}
        finally {FeatureIds.worldPass(false);}
        if(submitted==0)return;
        this.pack=pack;this.colors=colors;
        var encoder=RenderSystem.getDevice().createCommandEncoder();
        normal=WorldPrograms.pbrNormal(encoder);specular=WorldPrograms.pbrSpecular(encoder);
        var descriptor=RenderPassDescriptor.builder(()->"Pack shadow entities");
        colors.values().forEach(view->descriptor.withColorAttachment(view,Optional.empty()));
        descriptor.withDepthAttachment(depth,OptionalDouble.empty());
        RenderSystem.backupProjectionMatrix();
        var view=RenderSystem.getModelViewStack();view.pushMatrix().set(modelView);
        try {
            RenderSystem.setProjectionMatrix(projections.getBuffer(projection),ProjectionType.ORTHOGRAPHIC);
            try(var frame=dispatcher.prepareFrame(submits);var pass=encoder.createRenderPass(descriptor.build())) {
                active=this;
                RenderSystem.bindDefaultUniforms(pass);
                FeatureRenderDispatcher.renderAllFeatures(pass,frame);
            }
        } finally {
            active=null;this.colors=null;view.popMatrix();RenderSystem.restoreProjectionMatrix();buffers.endFrame();
        }
    }
    private int entities(Minecraft client,boolean all,Volume volume,net.minecraft.client.renderer.state.level.CameraRenderState camera,PoseStack pose) {
        int count=0;var entities=client.getEntityRenderDispatcher();var ticks=client.level.tickRateManager();
        double x=camera.pos.x,y=camera.pos.y,z=camera.pos.z;
        for(Entity entity:all?client.level.entitiesForRendering():playerAndCompany(client)) {
            if(entity instanceof AbstractClientPlayer player && player.isSpectator())continue;
            float partial=client.getDeltaTracker().getGameTimeDeltaPartialTick(!ticks.isEntityFrozen(entity));
            if(!entities.shouldRender(entity,volume,x,y,z,partial) && !entity.hasIndirectPassenger(client.player))continue;
            var block=entity.blockPosition();
            if(!client.level.isOutsideBuildHeight(block.getY()) && !client.levelRenderer.isSectionCompiledAndVisible(block,0))continue;
            var state=entities.extractEntity(entity,partial);
            entities.submit(state,camera,state.x-x,state.y-y,state.z-z,pose,submits);count++;
        }
        return count;
    }
    private static List<Entity> playerAndCompany(Minecraft client) {
        var result=new ArrayList<Entity>();if(!client.player.isInvisible())result.add(client.player);
        result.addAll(client.player.getPassengers());if(client.player.getVehicle()!=null)result.add(client.player.getVehicle());
        return result;
    }
    private int blockEntities(Minecraft client,List<SectionRenderDispatcher.RenderSection> sections,net.minecraft.client.renderer.state.level.CameraRenderState camera,PoseStack pose) {
        int count=0;
        for(var section:sections)for(var entity:section.getSectionMesh().getRenderableBlockEntities())count+=blockEntity(client,entity,false,camera,pose);
        for(var entity:client.level.getGloballyRenderedBlockEntities())if(!entity.isRemoved())count+=blockEntity(client,entity,true,camera,pose);
        return count;
    }
    private int blockEntity(Minecraft client,BlockEntity entity,boolean global,net.minecraft.client.renderer.state.level.CameraRenderState camera,PoseStack pose) {
        var dispatcher=client.getBlockEntityRenderDispatcher();
        var state=dispatcher.tryExtractRenderState(entity,client.getDeltaTracker().getGameTimeDeltaPartialTick(false),null,global);
        if(state==null)return 0;
        pose.pushPose();pose.translate(state.blockPos.getX()-camera.pos.x,state.blockPos.getY()-camera.pos.y,state.blockPos.getZ()-camera.pos.z);
        dispatcher.submit(state,pose,submits,camera);pose.popPose();return 1;
    }

    private PackProgram program(CompiledRenderPipeline pipeline) {
        if(!(pipeline instanceof FrontendRenderPipeline front))return null;
        var host=WorldPrograms.host(front);if(host==null || host.getLocation().getPath().equals("pipeline/entity_shadow"))return null;
        var shader=host.getShaders().get(ShaderType.FRAGMENT);if(shader==null || !shader.getNamespace().equals("minecraft"))return null;
        var shadow=pack.definition().shadow();
        return switch(shader.getPath()) {
            case "core/entity","core/item"->shadow.feature(PackProgram.Target.SHADOW_ENTITY);
            case "core/block"->shadow.feature(PackProgram.Target.SHADOW_BLOCK);
            default->null;
        };
    }
    private CompiledRenderPipeline variant(FrontendRenderPipeline front) {
        return variants.computeIfAbsent(WorldPrograms.identity(front),key->{
            var program=program(front);var resources=pack.definition().resources();
            var storage=new LinkedHashMap<String,RasterStorage.Kind>();
            resources.buffers().keySet().forEach(name->storage.put(name,RasterStorage.Kind.BUFFER));
            resources.images().keySet().forEach(name->storage.put(name,RasterStorage.Kind.IMAGE));
            var location=Identifier.fromNamespaceAndPath("greenmarine","shadow/feature/"+Integer.toUnsignedString((pack.definition().id()+key+program.vertex()+colors.keySet()+storage).hashCode()));
            var names=List.copyOf(colors.keySet());var mapping=new TreeMap<Integer,Integer>();
            program.outputs().forEach((output,name)->{if(names.contains(name))mapping.put(output,names.indexOf(name));});
            var formats=new ArrayList<GpuFormat>();for(var view:colors.values())formats.add(view.texture().getFormat());
            var definition=WorldPipeline.shadowFeature(WorldPrograms.host(front),program,location,resources,formats,mapping.values());
            if(!storage.isEmpty())RasterStorage.declare(location.toString(),storage);
            try(var source=new WorldShaders(pack,false,program,mapping,definition)) {
                var compiled=RenderSystem.getDevice().compilePipeline(definition,source,Runnable::run).join().finishCompile();
                if(compiled==null)throw new IllegalArgumentException("Unable to compile shadow program "+program.vertex());
                programs.put(compiled,program);return compiled;
            }
        });
    }
    @Override public void close() {
        variants.values().forEach(CompiledRenderPipeline::close);variants.clear();programs.clear();
        if(dispatcher!=null)dispatcher.close();if(buffers!=null)buffers.close();if(projections!=null)projections.close();
        dispatcher=null;buffers=null;projections=null;pack=null;
    }
}
