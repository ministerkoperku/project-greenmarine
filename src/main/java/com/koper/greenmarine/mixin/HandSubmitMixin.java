package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.HandPass;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class HandSubmitMixin {
    @Inject(method="submitArmWithItem",at=@At("HEAD"),cancellable=true)
    private void greenmarine$phase(CallbackInfo ci,@Local(argsOnly=true) ItemStack item) {if(HandPass.skips(item))ci.cancel();}
}
