package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import com.llamalad7.mixinextras.sugar.*;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(BlockModelRenderState.class)
public abstract class BlockStateIdMixin implements FeatureIds.Source {
    @Unique private Object greenmarine$identity;
    @Override public void greenmarine$identify(Object identity) {greenmarine$identity=identity;}
    @Override public Object greenmarine$identity() {return greenmarine$identity;}
    @Inject(method="submit",at=@At("HEAD"))
    private void greenmarine$begin(CallbackInfo ci,@Share("block") LocalIntRef block) {block.set(FeatureIds.beginModel(greenmarine$identity));}
    @Inject(method="submit",at=@At("RETURN"))
    private void greenmarine$end(CallbackInfo ci,@Share("block") LocalIntRef block) {FeatureIds.endModel(block.get());}
}
