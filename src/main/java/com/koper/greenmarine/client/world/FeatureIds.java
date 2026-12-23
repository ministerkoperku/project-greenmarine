package com.koper.greenmarine.client.world;

import com.koper.greenmarine.api.pack.PackTerrain;
import com.koper.greenmarine.api.render.WorldPipeline;
import com.koper.greenmarine.client.*;
import com.koper.greenmarine.mixin.RenderTypeAccessor;
import com.koper.greenmarine.mixin.RenderSetupAccessor;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import java.util.*;

/**
 * Iris's per-draw entity, block-entity and item IDs for batched features. They travel in the bits of the overlay
 * (4 of 16 used per component) and light (8 of 16) coordinates that no host value reaches; the converter's vertex adapter decodes them.
 */
public final class FeatureIds {
    /** What the host resolved into an item or block model state, kept until it is submitted. */
    public interface Source {
        void greenmarine$identify(Object identity);
        Object greenmarine$identity();
    }
    private static PackTerrain owner;
    private static final Reference2IntOpenHashMap<Object> CACHE=new Reference2IntOpenHashMap<>();
    private static final Object2IntOpenHashMap<Identifier> ITEMS=new Object2IntOpenHashMap<>();
    private static final Map<RenderType,RenderType> BLOCK_ENTITY_TYPES=new IdentityHashMap<>();
    private static int entity,block,item;
    private static boolean blockEntities,worldPass;
    private FeatureIds() {}

    /** The pack's own hand and shadow submissions happen outside the host's level rendering. */
    static void worldPass(boolean running) {worldPass=running;}
    private static boolean active() {
        if(!RenderSystem.isRenderingLevel && !worldPass || !GreenMarineClient.enabled() || ShaderRuntime.active()==null)return false;
        var terrain=ShaderRuntime.active().definition().terrain();
        if(!terrain.tagsFeatures())return false;
        if(terrain!=owner) {owner=terrain;CACHE.clear();ITEMS.clear();}
        return true;
    }
    public static void beginEntity(EntityRenderState state) {
        if(!active())return;
        if(state instanceof ZombieVillagerRenderState villager && villager.isConverting && owner.hasEntity("minecraft:zombie_villager_converting"))entity=owner.entityId("minecraft:zombie_villager_converting");
        else if(state instanceof AvatarRenderState avatar && Minecraft.getInstance().getCameraEntity() instanceof net.minecraft.client.player.AbstractClientPlayer player
            && player.getId()==avatar.id && owner.hasEntity("minecraft:current_player"))entity=owner.entityId("minecraft:current_player");
        else entity=CACHE.computeIfAbsent(state.entityType,type->owner.entityId(BuiltInRegistries.ENTITY_TYPE.getKey((EntityType<?>)type).toString()));
    }
    public static void endEntity() {entity=item=0;}
    public static void beginBlockEntity(BlockState state) {if(active()) {block=state(state);blockEntities=true;}}
    public static void endBlockEntity() {block=0;blockEntities=false;}

    public static Object identify(ItemStack stack) {
        if(stack.getItem() instanceof BlockItem item && !(item instanceof SolidBucketItem))return item.getBlock().defaultBlockState();
        return model(stack);
    }
    /** Returns the block ID to restore afterwards. */
    public static int beginModel(Object identity) {
        int previous=block;if(identity==null || !active())return previous;
        if(identity instanceof BlockState state) {block=1;int id=state(state);item=id==-1?0:id;}
        else item=item((Identifier)identity);
        return previous;
    }
    public static void endModel(int previous) {block=previous;item=0;}
    public static void equipment(ItemStack stack) {if(active())item=item(model(stack));}
    public static void trim(String material) {if(active())item=item(Identifier.withDefaultNamespace("trim_"+material));}
    public static void endEquipment() {item=0;}
    /** The item in a hand, for the pack's held-light uniforms. */
    public static int held(PackTerrain terrain,ItemStack stack) {return terrain.tagsFeatures()?terrain.itemId(model(stack).toString()):0;}

    private static Identifier model(ItemStack stack) {
        var model=stack.get(DataComponents.ITEM_MODEL);return model!=null?model:BuiltInRegistries.ITEM.getKey(stack.getItem());
    }
    private static int item(Identifier model) {return ITEMS.computeIfAbsent(model,key->owner.itemId(key.toString()));}
    private static int state(BlockState state) {
        return CACHE.computeIfAbsent(state,key->{
            String name=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            if(!owner.hasBlock(name))return -1;
            var properties=new HashMap<String,String>();
            for(var property:state.getProperties())properties.put(property.getName(),value(state,property));
            return owner.materialId(name,properties);
        });
    }
    private static <T extends Comparable<T>> String value(BlockState state,Property<T> property) {return property.getName(state.getValue(property));}

    private static boolean tagged() {return (entity|block|item)!=0;}
    // An entity can hold a block item (block ID 1), and a block entity has no entity ID: one subject plus a two-bit mode covers both.
    private static int subject() {return entity==0 && block>1?block:entity;}
    private static int mode() {return entity==0 && block>1 || block==-1?2:block==1?1:0;}
    public static int overlay(int coords) {return !tagged()?coords:coords&0x000F000F|(subject()&0xFFF)<<4|(item&0xFFF)<<20;}
    public static int light(int coords) {return !tagged()?coords:coords&0x00FF00FF|(subject()>>12&15)<<8|mode()<<12|(item>>12&15)<<24;}
    /** Emissive quads rebuild their light from its two levels. */
    public static int emission(int source,int result) {return result|source&0xFF00FF00;}
    public static RenderType type(RenderType type) {
        if(!blockEntities || type.isOutline())return type;
        var shader=type.pipeline().getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT);
        if(shader==null || !shader.getPath().equals("core/entity") && !shader.getPath().equals("core/item"))return type;
        return BLOCK_ENTITY_TYPES.computeIfAbsent(type,key->{
            var state=(RenderSetupAccessor)(Object)((RenderTypeAccessor)key).greenmarine$state();
            return RenderTypeAccessor.greenmarine$create(key.toString(),RenderSetupAccessor.greenmarine$create(PIPELINES.computeIfAbsent(state.greenmarine$pipeline(),WorldPipeline.BlockEntity::new),
                state.greenmarine$oit(),state.greenmarine$textures(),state.greenmarine$lightmap(),state.greenmarine$overlay(),state.greenmarine$layering(),state.greenmarine$transform(),
                state.greenmarine$outline(),state.greenmarine$outlineTexture(),state.greenmarine$crumbling(),state.greenmarine$sort(),state.greenmarine$solid()));
        });
    }
    private static final Map<com.mojang.renderpearl.api.pipeline.RenderPipeline,com.mojang.renderpearl.api.pipeline.RenderPipeline> PIPELINES=new IdentityHashMap<>();
}
