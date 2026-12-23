package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.item.*;
import net.minecraft.world.item.ItemStack;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(ItemModelResolver.class)
public abstract class ItemResolverIdMixin {
    @Inject(method="appendItemLayers",at=@At("HEAD"))
    private void greenmarine$identify(CallbackInfo ci,@Local(argsOnly=true) ItemStackRenderState output,@Local(argsOnly=true) ItemStack stack) {
        ((FeatureIds.Source)output).greenmarine$identify(FeatureIds.identify(stack));
    }
}
