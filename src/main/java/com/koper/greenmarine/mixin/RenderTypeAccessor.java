package com.koper.greenmarine.mixin;

import net.minecraft.client.renderer.rendertype.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;

@Mixin(RenderType.class)
public interface RenderTypeAccessor {
    @Accessor("state") RenderSetup greenmarine$state();
    @Invoker("create") static RenderType greenmarine$create(String name,RenderSetup state) {throw new AssertionError();}
}
