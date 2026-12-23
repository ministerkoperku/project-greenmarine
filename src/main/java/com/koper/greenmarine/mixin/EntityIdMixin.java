package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityIdMixin {
    @Inject(method="submit",at=@At("HEAD"))
    private void greenmarine$begin(CallbackInfo ci,@Local(argsOnly=true,ordinal=0) EntityRenderState state) {FeatureIds.beginEntity(state);}
    @Inject(method="submit",at=@At("RETURN"))
    private void greenmarine$end(CallbackInfo ci) {FeatureIds.endEntity();}
}
