package com.koper.greenmarine.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.util.Map;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;

@Mixin(RenderSetup.class)
public interface RenderSetupAccessor {
    @Accessor("pipeline") RenderPipeline greenmarine$pipeline();
    @Accessor("oitPipelineSet") OitPipelineSet greenmarine$oit();
    @Accessor("textures") Map<String,?> greenmarine$textures();
    @Accessor("useLightmap") boolean greenmarine$lightmap();
    @Accessor("useOverlay") boolean greenmarine$overlay();
    @Accessor("layeringTransform") LayeringTransform greenmarine$layering();
    @Accessor("textureTransform") TextureTransform greenmarine$transform();
    @Accessor("outlineProperty") RenderSetup.OutlineProperty greenmarine$outline();
    @Accessor("outlineTextureName") String greenmarine$outlineTexture();
    @Accessor("affectsCrumbling") boolean greenmarine$crumbling();
    @Accessor("sortOnUpload") boolean greenmarine$sort();
    @Accessor("forceSolidModelPhase") boolean greenmarine$solid();
    @Invoker("<init>") static RenderSetup greenmarine$create(RenderPipeline pipeline,OitPipelineSet oit,Map<String,?> textures,boolean lightmap,boolean overlay,LayeringTransform layering,
        TextureTransform transform,RenderSetup.OutlineProperty outline,String outlineTexture,boolean crumbling,boolean sort,boolean solid) {throw new AssertionError();}
}
