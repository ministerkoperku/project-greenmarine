package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.block.*;
import net.minecraft.world.level.block.state.BlockState;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(BlockModelResolver.class)
public abstract class BlockResolverIdMixin {
    @Inject(method="update",at=@At("HEAD"))
    private void greenmarine$identify(CallbackInfo ci,@Local(argsOnly=true) BlockModelRenderState output,@Local(argsOnly=true) BlockState state) {
        ((FeatureIds.Source)output).greenmarine$identify(state);
    }
}
