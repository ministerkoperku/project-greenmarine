package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.WorldPrograms;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ChunkSectionsToRender.class)
public abstract class TerrainSamplerMixin {
    @ModifyVariable(method={"renderGroup","renderOit"},at=@At("HEAD"),argsOnly=true)
    private GpuSampler greenmarine$sampler(GpuSampler sampler) {return WorldPrograms.terrainSampler(sampler);}
}
