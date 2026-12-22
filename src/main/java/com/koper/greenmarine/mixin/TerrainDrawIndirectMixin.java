package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.terrain.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkSectionsToRender.DrawIndirect.class)
public abstract class TerrainDrawIndirectMixin {
    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lcom/mojang/renderpearl/api/commands/RenderPass;setVertexBuffer(ILcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V"))
    private void greenmarine$mirror(RenderPass pass, int slot, GpuBufferSlice vertices, Operation<Void> original) {
        original.call(pass, slot, vertices);
        if (slot != 0 || !TerrainMirror.enabled()) return;
        var records = TerrainMirror.slice(vertices.buffer());
        if (records != null) pass.setUniform(TerrainDrawBindings.VERTICES, records);
    }
}
