package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(SubmitNodeCollection.class)
public abstract class FeatureTagMixin {
    @ModifyVariable(method={"submitModel","submitBlockModel"},at=@At("HEAD"),argsOnly=true,ordinal=0)
    private int greenmarine$light(int light) {return FeatureIds.light(light);}
    @ModifyVariable(method={"submitModel","submitBlockModel"},at=@At("HEAD"),argsOnly=true,ordinal=1)
    private int greenmarine$overlay(int overlay) {return FeatureIds.overlay(overlay);}
    // Iris leaves translucent item quads without IDs, and packs shade them accordingly.
    private static final String ITEM="Lnet/minecraft/client/renderer/feature/ItemFeatureRenderer$Submit;<init>(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/world/item/ItemDisplayContext;III[ILjava/util/List;Lnet/minecraft/client/renderer/item/ItemStackRenderState$FoilType;)V";
    @ModifyArg(method="submitItem",at=@At(value="INVOKE",target=ITEM,ordinal=1),index=2)
    private int greenmarine$itemLight(int light) {return FeatureIds.light(light);}
    @ModifyArg(method="submitItem",at=@At(value="INVOKE",target=ITEM,ordinal=1),index=3)
    private int greenmarine$itemOverlay(int overlay) {return FeatureIds.overlay(overlay);}
    @ModifyVariable(method={"submitModel","submitBlockModel","submitCustomGeometry"},at=@At("HEAD"),argsOnly=true)
    private RenderType greenmarine$type(RenderType type) {return FeatureIds.type(type);}
}
