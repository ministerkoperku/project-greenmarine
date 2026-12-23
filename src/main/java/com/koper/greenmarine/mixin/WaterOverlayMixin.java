package com.koper.greenmarine.mixin;

import com.koper.greenmarine.api.pack.PackTerrain;
import com.koper.greenmarine.client.ShaderRuntime;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(ScreenEffectRenderer.class)
public abstract class WaterOverlayMixin {
    @Inject(method="submitWater",at=@At("HEAD"),cancellable=true)
    private static void greenmarine$hideUnderwaterOverlay(CallbackInfo ci) {if(ShaderRuntime.hides(PackTerrain.Element.UNDERWATER_OVERLAY))ci.cancel();}
}
