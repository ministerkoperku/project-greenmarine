package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import com.mojang.blaze3d.vertex.QuadInstance;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(QuadInstance.class)
public abstract class QuadLightMixin {
    @Shadow public abstract int getLightCoords(int vertex);
    @Inject(method="getLightCoordsWithEmission",at=@At("RETURN"),cancellable=true)
    private void greenmarine$keep(int vertex,int emission,CallbackInfoReturnable<Integer> ci) {if(emission!=0)ci.setReturnValue(FeatureIds.emission(getLightCoords(vertex),ci.getReturnValueI()));}
}
