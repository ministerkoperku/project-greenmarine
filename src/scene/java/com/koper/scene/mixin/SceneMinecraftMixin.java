package com.koper.scene.mixin;

import com.koper.scene.SceneRunner;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class SceneMinecraftMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void scene$tick(CallbackInfo ci) { SceneRunner.tick((Minecraft)(Object)this); }
    @Inject(method = "runTick", at = @At("HEAD"))
    private void scene$frame(boolean advance, CallbackInfo ci) { SceneRunner.frame(); }
}
