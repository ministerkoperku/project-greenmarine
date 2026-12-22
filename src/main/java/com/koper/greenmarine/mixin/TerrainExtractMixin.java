package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.terrain.TerrainAttachment;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The host builds one record per section, layer and frame; an unchanged section keeps its previous one. */
@Mixin(LevelRenderer.class)
public abstract class TerrainExtractMixin {
    @Shadow @Final private it.unimi.dsi.fastutil.objects.ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
    // Filled on first use: this class can be initialised while ChunkSectionLayer still is.
    @Unique private static ChunkSectionLayer[] greenmarine$layerList;

    @Redirect(method="extractSectionDrawGroups",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;values()[Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"))
    private ChunkSectionLayer[] greenmarine$layers() {
        if (greenmarine$layerList == null) greenmarine$layerList = ChunkSectionLayer.values();
        return greenmarine$layerList;
    }

    // Draw lists are read only while this frame's draws are prepared; the next extraction reuses their storage.
    @Unique private final java.util.ArrayList<java.util.ArrayList<DynamicGpuData.IndexedDraw>> greenmarine$lists = new java.util.ArrayList<>();
    @Unique private int greenmarine$taken;

    @Inject(method="extractSectionDrawGroups",at=@At("HEAD"))
    private void greenmarine$begin(boolean sorted, java.util.List<DynamicGpuData.ChunkSectionInfo> infos, java.util.Map<?, ?> groups, CallbackInfoReturnable<Integer> ci) {
        // Groups beyond the last frame's count belong to buffers that are gone.
        while (greenmarine$lists.size() > greenmarine$taken) greenmarine$lists.removeLast();
        for (var list : greenmarine$lists) list.clear();
        greenmarine$taken = 0;
        if (infos instanceof java.util.ArrayList<?> list) list.ensureCapacity(visibleSections.size());
    }

    @Redirect(method="extractSectionDrawGroups",at=@At(value="NEW",target="()Ljava/util/ArrayList;"))
    private java.util.ArrayList<DynamicGpuData.IndexedDraw> greenmarine$list() {
        if (greenmarine$taken == greenmarine$lists.size()) greenmarine$lists.add(new java.util.ArrayList<>());
        return greenmarine$lists.get(greenmarine$taken++);
    }

    @WrapOperation(method="extractSectionDrawGroups",at=@At(value="NEW",target="(IIIF)Lnet/minecraft/client/renderer/DynamicGpuData$ChunkSectionInfo;"))
    private DynamicGpuData.ChunkSectionInfo greenmarine$info(int x, int y, int z, float visibility, Operation<DynamicGpuData.ChunkSectionInfo> original,
                                                             @Local SectionMesh mesh) {
        if (!(mesh instanceof TerrainAttachment attachment)) return original.call(x, y, z, visibility);
        var known = attachment.greenmarine$info();
        if (known != null && known.x() == x && known.y() == y && known.z() == z && known.visibility() == visibility) return known;
        var created = original.call(x, y, z, visibility);
        attachment.greenmarine$info(created);
        return created;
    }

    @WrapOperation(method="extractSectionDrawGroups",at=@At(value="NEW",target="(IIIII)Lnet/minecraft/client/renderer/DynamicGpuData$IndexedDraw;"))
    private DynamicGpuData.IndexedDraw greenmarine$draw(int indexCount, int instances, int firstIndex, int baseVertex, int section,
                                                        Operation<DynamicGpuData.IndexedDraw> original,
                                                        @Local SectionMesh mesh, @Local ChunkSectionLayer layer) {
        if (!(mesh instanceof TerrainAttachment attachment)) return original.call(indexCount, instances, firstIndex, baseVertex, section);
        var draws = attachment.greenmarine$draws();
        if (draws == null) return original.call(indexCount, instances, firstIndex, baseVertex, section);
        var known = draws[layer.ordinal()];
        if (known != null && known.indexCount() == indexCount && known.instanceCount() == instances && known.firstIndex() == firstIndex
            && known.baseVertex() == baseVertex && known.baseInstance() == section) return known;
        return draws[layer.ordinal()] = original.call(indexCount, instances, firstIndex, baseVertex, section);
    }
}
