package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.ShadowPass;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sections outside the camera's view still cast shadows, so they have to be built and kept current too. */
@Mixin(LevelExtractor.class)
public abstract class ShadowSectionUpdateMixin {
    @ModifyExpressionValue(method="extract",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",ordinal=0))
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> greenmarine$casters(ObjectArrayList<SectionRenderDispatcher.RenderSection> visible) {
        return ShadowPass.withCasters(visible);
    }
}
