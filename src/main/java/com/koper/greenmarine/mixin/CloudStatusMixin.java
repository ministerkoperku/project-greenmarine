package com.koper.greenmarine.mixin;

import com.koper.greenmarine.api.pack.PackTerrain;
import com.koper.greenmarine.client.ShaderRuntime;
import net.minecraft.client.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Options.class)
public abstract class CloudStatusMixin {
    @Inject(method="getCloudStatus",at=@At("HEAD"),cancellable=true)
    private void greenmarine$packClouds(CallbackInfoReturnable<CloudStatus> ci) {
        String clouds=ShaderRuntime.clouds();
        if(clouds!=null)ci.setReturnValue(CloudStatus.valueOf(clouds.toUpperCase(java.util.Locale.ROOT)));
    }
}
