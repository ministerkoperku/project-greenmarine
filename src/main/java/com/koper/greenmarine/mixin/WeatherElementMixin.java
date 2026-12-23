package com.koper.greenmarine.mixin;

import com.koper.greenmarine.api.pack.PackTerrain;
import com.koper.greenmarine.client.ShaderRuntime;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherElementMixin {
    @Inject(method="render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V",at=@At("HEAD"),cancellable=true)
    private void greenmarine$hideWeather(CallbackInfo ci) {if(ShaderRuntime.hides(PackTerrain.Element.WEATHER))ci.cancel();}
}
