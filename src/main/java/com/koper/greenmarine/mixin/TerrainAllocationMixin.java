package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.terrain.TerrainAttachment;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every reupload and release of a section's buffers goes through here first, under the dispatcher's lock. */
@Mixin(UberGpuBuffer.class)
public abstract class TerrainAllocationMixin {
    @Inject(method="freeAllocation",at=@At("HEAD"))
    private void greenmarine$forget(Object key, CallbackInfo ci) {
        if (key instanceof TerrainAttachment attachment) attachment.greenmarine$slices(null);
    }
}
