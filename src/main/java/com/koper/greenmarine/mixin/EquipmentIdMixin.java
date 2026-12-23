package com.koper.greenmarine.mixin;

import com.koper.greenmarine.client.world.FeatureIds;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(EquipmentLayerRenderer.class)
public abstract class EquipmentIdMixin {
    private static final String LAYERS="renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V";
    @Inject(method=LAYERS,at=@At("HEAD"))
    private void greenmarine$begin(CallbackInfo ci,@Local(argsOnly=true) ItemStack stack) {FeatureIds.equipment(stack);}
    @Inject(method=LAYERS,at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorTrim(Lnet/minecraft/resources/Identifier;Z)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    private void greenmarine$trim(CallbackInfo ci,@Local ArmorTrim trim) {
        String palette=trim.material().value().paletteId().getPath();FeatureIds.trim(palette.substring(palette.lastIndexOf('/')+1));
    }
    @Inject(method=LAYERS,at=@At("RETURN"))
    private void greenmarine$end(CallbackInfo ci) {FeatureIds.endEquipment();}
}
