package com.koper.greenmarine.client.terrain;
/** Implemented on compile results and the exact compiled host mesh. */
public interface TerrainAttachment {
    TerrainSidecarData greenmarine$terrainData();
    void greenmarine$terrainData(TerrainSidecarData data);
    /** Host buffer slices by layer, kept until one of this mesh's allocations changes; null when unknown. */
    default net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSectionBufferSlice[] greenmarine$slices() {return null;}
    default void greenmarine$slices(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSectionBufferSlice[] slices) {}
    /** Last draw record by layer, or null when this mesh does not keep them. */
    default net.minecraft.client.renderer.DynamicGpuData.IndexedDraw[] greenmarine$draws() {return null;}
    /** Last section record, or null. */
    default net.minecraft.client.renderer.DynamicGpuData.ChunkSectionInfo greenmarine$info() {return null;}
    default void greenmarine$info(net.minecraft.client.renderer.DynamicGpuData.ChunkSectionInfo info) {}
}
