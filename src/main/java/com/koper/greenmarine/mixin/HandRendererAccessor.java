package com.koper.greenmarine.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRenderer.class)
public interface HandRendererAccessor {
    @Accessor("firstPersonHandsAndItemsRenderer") FirstPersonHandsAndItemsRenderer greenmarine$hands();
    @Invoker("bobHurt") void greenmarine$bobHurt(CameraRenderState camera,PoseStack pose);
    @Invoker("bobView") void greenmarine$bobView(CameraRenderState camera,PoseStack pose);
}
