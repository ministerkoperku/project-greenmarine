package com.koper.greenmarine.mixin;

import com.koper.greenmarine.api.pack.PackTerrain;
import com.koper.greenmarine.client.ShaderRuntime;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(SkyRenderer.class)
public abstract class SkyElementsMixin {
    @Inject(method="renderSun",at=@At("HEAD"),cancellable=true)
    private void greenmarine$hideSun(CallbackInfo ci) {if(ShaderRuntime.hides(PackTerrain.Element.SUN))ci.cancel();}
    @Inject(method="renderMoon",at=@At("HEAD"),cancellable=true)
    private void greenmarine$hideMoon(CallbackInfo ci) {if(ShaderRuntime.hides(PackTerrain.Element.MOON))ci.cancel();}
}
