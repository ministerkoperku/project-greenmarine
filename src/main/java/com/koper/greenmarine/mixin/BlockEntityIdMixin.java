package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityIdMixin {
    @Inject(method="submit",at=@At("HEAD"))
    private void greenmarine$begin(CallbackInfo ci,@Local(argsOnly=true,ordinal=0) BlockEntityRenderState state) {FeatureIds.beginBlockEntity(((BlockEntityStateAccessor)state).greenmarine$block());}
    @Inject(method="submit",at=@At("RETURN"))
    private void greenmarine$end(CallbackInfo ci) {FeatureIds.endBlockEntity();}
}
