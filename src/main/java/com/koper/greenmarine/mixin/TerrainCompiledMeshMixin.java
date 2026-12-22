package com.koper.greenmarine.mixin;
import com.koper.greenmarine.client.terrain.*;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(CompiledSectionMesh.class)
public abstract class TerrainCompiledMeshMixin implements TerrainAttachment {
    @Unique private volatile TerrainSidecarData greenmarine$terrain;
    public TerrainSidecarData greenmarine$terrainData(){return greenmarine$terrain;}
    public void greenmarine$terrainData(TerrainSidecarData data){greenmarine$terrain=data;}
    @Unique private SectionRenderDispatcher.RenderSectionBufferSlice[] greenmarine$slices;
    public SectionRenderDispatcher.RenderSectionBufferSlice[] greenmarine$slices(){return greenmarine$slices;}
    public void greenmarine$slices(SectionRenderDispatcher.RenderSectionBufferSlice[] slices){greenmarine$slices=slices;}
    @Unique private net.minecraft.client.renderer.DynamicGpuData.IndexedDraw[] greenmarine$draws;
    public net.minecraft.client.renderer.DynamicGpuData.IndexedDraw[] greenmarine$draws(){
        if(greenmarine$draws==null)greenmarine$draws=new net.minecraft.client.renderer.DynamicGpuData.IndexedDraw[3];
        return greenmarine$draws;
    }
    @Unique private net.minecraft.client.renderer.DynamicGpuData.ChunkSectionInfo greenmarine$info;
    public net.minecraft.client.renderer.DynamicGpuData.ChunkSectionInfo greenmarine$info(){return greenmarine$info;}
    public void greenmarine$info(net.minecraft.client.renderer.DynamicGpuData.ChunkSectionInfo info){greenmarine$info=info;}
    @Inject(method="<init>",at=@At("RETURN"))
    private void greenmarine$transfer(TranslucencyPointOfView pov,SectionCompiler.Results results,long started,CallbackInfo ci){var source=(TerrainAttachment)(Object)results;var data=source.greenmarine$terrainData();source.greenmarine$terrainData(null);if(data!=null&&data.current()){greenmarine$terrain=data;TerrainSidecars.published(this);}else if(data!=null)data.close();}
    @Inject(method="close",at=@At("HEAD"))
    private void greenmarine$release(CallbackInfo ci){TerrainSidecars.release(this);greenmarine$terrain=null;}
}
