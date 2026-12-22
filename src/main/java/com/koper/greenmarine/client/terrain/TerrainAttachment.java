package com.koper.greenmarine.client.terrain;
/** Implemented on compile results and the exact compiled host mesh. */
public interface TerrainAttachment {
    TerrainSidecarData greenmarine$terrainData();
    void greenmarine$terrainData(TerrainSidecarData data);
    /** Host buffer slices by layer, kept until one of this mesh's allocations changes; null when unknown. */
    default net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSectionBufferSlice[] greenmarine$slices() {return null;}
    default void greenmarine$slices(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSectionBufferSlice[] slices) {}
}
