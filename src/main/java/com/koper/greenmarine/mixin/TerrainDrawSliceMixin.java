package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.terrain.*;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SectionRenderDispatcher.class)
public abstract class TerrainDrawSliceMixin {
    // The host looks both allocations up in hash maps and builds a new record for every section, layer and frame.
    @Inject(method="getRenderSectionSlice",at=@At("HEAD"),cancellable=true)
    private void greenmarine$cached(SectionMesh mesh, ChunkSectionLayer layer, CallbackInfoReturnable<SectionRenderDispatcher.RenderSectionBufferSlice> ci) {
        if (!(mesh instanceof TerrainAttachment attachment)) return;
        var slices = attachment.greenmarine$slices();
        var slice = slices == null ? null : slices[layer.ordinal()];
        if (slice == null) return;
        greenmarine$drawn(mesh, layer, slice);
        ci.setReturnValue(slice);
    }
    @Inject(method="getRenderSectionSlice",at=@At("TAIL"))
    private void greenmarine$observe(SectionMesh mesh, ChunkSectionLayer layer, CallbackInfoReturnable<SectionRenderDispatcher.RenderSectionBufferSlice> ci) {
        var slice = ci.getReturnValue();
        if (slice != null && mesh instanceof TerrainAttachment attachment) {
            var slices = attachment.greenmarine$slices();
            if (slices == null) attachment.greenmarine$slices(slices = new SectionRenderDispatcher.RenderSectionBufferSlice[greenmarine$LAYERS]);
            slices[layer.ordinal()] = slice;
        }
        greenmarine$drawn(mesh, layer, slice);
    }
    @Unique private static final int greenmarine$LAYERS = ChunkSectionLayer.values().length;
    @Unique private static void greenmarine$drawn(SectionMesh mesh, ChunkSectionLayer layer, SectionRenderDispatcher.RenderSectionBufferSlice slice) {
        TerrainDrawBindings.observe(mesh, layer, slice);
        TerrainMirror.ensure(mesh, layer, slice);
    }
}
