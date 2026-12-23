package com.koper.greenmarine.mixin;

import com.koper.greenmarine.api.pack.PackTerrain;
import com.koper.greenmarine.client.ShaderRuntime;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Hud.class)
public abstract class VignetteMixin {
    @Inject(method="extractVignette",at=@At("HEAD"),cancellable=true)
    private void greenmarine$hideVignette(CallbackInfo ci) {if(ShaderRuntime.hides(PackTerrain.Element.VIGNETTE))ci.cancel();}
}
