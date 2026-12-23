package com.koper.greenmarine.client;

import com.koper.greenmarine.api.pack.*;
import com.koper.greenmarine.api.render.ShaderProgram;
import com.koper.greenmarine.api.render.VolumeSpec;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import java.util.*;

/** Owned shadow depth/colour maps, drawn by the pack's shadow programs, and a 1x1x1 empty 3D fallback. */
final class ShadowTargets implements AutoCloseable {
    private static final int EMPTY_RESOLUTION = 16;
    private static final class Owned implements AutoCloseable {
        GpuTexture texture;
        GpuTextureView view;
        @Override public void close() { if (view != null) view.close(); if (texture != null) texture.close(); }
    }

    private final Map<PackShadowSource, Owned> images = new EnumMap<>(PackShadowSource.class);
    private final com.koper.greenmarine.client.world.ShadowPass pass = new com.koper.greenmarine.client.world.ShadowPass();
    private PackShadow shadow;

    boolean active() { return !images.isEmpty(); }

    void prepare(Set<PackShadowSource> sampled, PackShadow shadow, CommandEncoder encoder) {
        if (sampled.isEmpty() && shadow == null) { close(); return; }
        var required = EnumSet.noneOf(PackShadowSource.class); required.addAll(sampled);
        // Voxelizing packs may use only the storage writes of this pass; it still needs its depth attachment.
        if (shadow != null) required.add(PackShadowSource.SHADOW_DEPTH0);
        if (!images.keySet().equals(required) || this.shadow != shadow) {
            close(); this.shadow = shadow;
            int size = shadow == null ? EMPTY_RESOLUTION : shadow.resolution();
            try {
                var device = RenderSystem.getDevice();
                for (var source : required) {
                    var image = new Owned();
                    images.put(source, image);
                    if (source.dimensions() == 3) {
                        image.texture = HostImages.create(device, "GreenMarine " + source.source(), new VolumeSpec(GpuFormat.RGBA8_UNORM, 1, 1, 1));
                        image.view = device.createTextureView(image.texture);
                        HostImages.clear(encoder, image.texture);
                        continue;
                    }
                    var color = shadow == null ? null : shadow.colors().get(source.source());
                    var format = source.depth() ? GpuFormat.D32_FLOAT : color == null ? GpuFormat.RGBA8_UNORM : PackCompute.format(color.format());
                    image.texture = device.createTexture("GreenMarine " + source.source(),
                        GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST,
                        format, size, size, 1, 1);
                    image.view = device.createTextureView(image.texture);
                    if (source.depth()) encoder.clearDepthTexture(image.texture, 1);
                    else encoder.clearColorTexture(image.texture, color == null ? new Vector4f(1) : new Vector4f(color.clear().get(0).floatValue(),
                        color.clear().get(1).floatValue(), color.clear().get(2).floatValue(), color.clear().get(3).floatValue()));
                }
            } catch (RuntimeException | LinkageError failure) { close(); throw failure; }
        }
    }

    /** Draws the pack's own shadow programs; without them the maps stay cleared, exactly like a pack without shadows. */
    void render(CommandEncoder encoder,PackCatalog.LoadedPack pack,com.koper.greenmarine.client.iris.IrisFrameInputs.Snapshot snapshot,double x,double y,double z) {
        var depth=images.get(PackShadowSource.SHADOW_DEPTH0);
        if(shadow==null || depth==null || snapshot==null)return;
        var colors=new LinkedHashMap<String,GpuTextureView>();
        for(var source:List.of(PackShadowSource.SHADOW_COLOR0,PackShadowSource.SHADOW_COLOR1))if(images.containsKey(source))colors.put(source.source(),images.get(source).view);
        pass.render(encoder,pack,snapshot,x,y,z,depth.view,images.containsKey(PackShadowSource.SHADOW_DEPTH1)?images.get(PackShadowSource.SHADOW_DEPTH1).view:null,colors);
    }

    GpuTextureView read(PackShadowSource source) {
        var image = images.get(source);
        return image == null ? null : image.view;
    }

    boolean owns(GpuTextureView view) {
        for (var image : images.values()) if (image.view == view) return true;
        return false;
    }

    @Override public void close() {
        images.values().forEach(Owned::close);
        images.clear();
        pass.close(); shadow = null;
    }
}
