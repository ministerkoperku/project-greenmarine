package com.koper.greenmarine.client;

import com.koper.greenmarine.api.pack.PackTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.*;
import java.util.*;

/** Owns initialized pairs of colour attachments. Storage images and borrowed host images never enter this set. */
final class SceneTargets implements AutoCloseable {
    private static final class Owned implements AutoCloseable {
        final GpuTexture[] textures=new GpuTexture[2];final GpuTextureView[] views=new GpuTextureView[2];
        @Override public void close() {for(var view:views)if(view!=null)view.close();for(var texture:textures)if(texture!=null)texture.close();}
    }
    private final Map<String,Owned> owned=new LinkedHashMap<>();
    private final FeedbackTargets<GpuTextureView> versions=new FeedbackTargets<>();
    private Map<String,PackTarget> declared=Map.of();private Set<String> required=Set.of();
    private int width,height;private Object world;
    private long frameEpoch;private boolean frameBegun;
    /** Targets whose two versions hold the same pixels; copying one over the other would change nothing. */
    private final Set<String> identical=new HashSet<>();

    void ensure(Map<String,PackTarget> declarations,Set<String> names,int width,int height,Object world,CommandEncoder encoder) {
        if(!declared.equals(declarations) || !required.equals(names) || this.width!=width || this.height!=height || this.world!=world) {
            close();declared=declarations;required=Set.copyOf(names);this.width=width;this.height=height;this.world=world;
            try {
                var device=RenderSystem.getDevice();
                for(var name:names) {
                    var spec=declarations.get(name);if(spec==null)throw new IllegalArgumentException("Undeclared colour target: "+name);
                    var format=PackCompute.format(spec.format());int w=spec.width(width),h=spec.height(height);
                    int limit=device.getDeviceInfo().limits().maxTextureSizeForFormat(format);
                    if(w>limit || h>limit)throw new IllegalArgumentException("Colour target exceeds host texture limit: "+name);
                    int mipLevels=spec.mipmaps()?1+(31-Integer.numberOfLeadingZeros(Math.max(1,Math.max(w,h)))):1;
                    var target=new Owned();owned.put(name,target);
                    for(int i=0;i<2;i++) {
                        target.textures[i]=device.createTexture("GreenMarine target "+name+" "+i,
                            GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_RENDER_ATTACHMENT,format,w,h,1,mipLevels);
                        target.views[i]=device.createTextureView(target.textures[i]);TargetClears.clear(encoder,target.textures[i],spec);
                    }
                    versions.define(name,target.views[0],target.views[1]);identical.add(name);
                }
            } catch(RuntimeException|LinkageError failure) {close();throw failure;}
        }
    }
    /** Clear once before the first phase, never again at the post-world boundary. */
    void beginFrame(long epoch,CommandEncoder encoder) {
        if(frameBegun && frameEpoch==epoch)return;
        // Allocation initialized both versions already. Later frames apply their declared frame clears.
        if(frameBegun) {
            var clears=new ArrayList<TargetClears.Clear>();
            for(var name:required)if(declared.get(name).clearEachFrame()) {
                clears.add(new TargetClears.Clear(owned.get(name).textures[0],declared.get(name)));
                if(clearsBoth(declared.get(name)))clears.add(new TargetClears.Clear(owned.get(name).textures[1],declared.get(name)));
            }
            TargetClears.clear(encoder,clears);
        }
        for(var name:required) {
            var spec=declared.get(name);
            if(spec.clearEachFrame()) {versions.rebase(name);if(clearsBoth(spec))identical.add(name);else identical.remove(name);}
            else if(!spec.preserve() && spec.reconcile() && versions.rebase(name)) {
                copy(owned.get(name).textures[1],owned.get(name).textures[0],encoder);identical.add(name);
            }
        }
        frameEpoch=epoch;frameBegun=true;
    }
    /** The write side needs no clear when the first full-screen write replaces every pixel of it anyway. */
    private static boolean clearsBoth(PackTarget spec) {return spec.preserve() || spec.reconcile();}
    private static void copy(GpuTexture from,GpuTexture to,CommandEncoder encoder) {
        encoder.copyTextureToTexture(from,to,0,0,0,0,0,to.getWidth(0),to.getHeight(0));
    }
    /**
     * World programs draw into the current version; only a target sampled by the same batch needs a separate copy.
     * Attachments outside drawn stay bound but no program of the batch writes them.
     */
    List<GpuTextureView> worldWrites(Map<Integer,String> outputs,Set<String> sampled,Set<String> drawn,CommandEncoder encoder) {
        var result=new ArrayList<GpuTextureView>();
        for(var name:outputs.values()) {
            var current=versions.read(name);
            if(sampled.contains(name)) {var next=versions.write(name);if(!identical.contains(name))copy(current.texture(),next.texture(),encoder);current=next;}
            if(drawn.contains(name))identical.remove(name);else if(sampled.contains(name))identical.add(name);
            result.add(current);
        }
        return List.copyOf(result);
    }
    GpuTextureView read(String name) {return owned.containsKey(name)?versions.read(name):null;}
    List<GpuTextureView> writes(Map<Integer,String> outputs,CommandEncoder encoder) {
        var result=new ArrayList<GpuTextureView>();
        for(var name:outputs.values()) {
            var previous=versions.read(name);var next=versions.write(name);
            if(HostImages.dimensions(previous.texture())!=2 || HostImages.dimensions(next.texture())!=2)throw new IllegalArgumentException("Volume cannot be a colour attachment: "+name);
            if(!RenderSchedule.canCopy(previous.getWidth(0),previous.getHeight(0),previous.texture().getFormat(),next.getWidth(0),next.getHeight(0),next.texture().getFormat()))
                throw new IllegalStateException("Mismatched feedback pair: "+name);
            if(declared.get(name).preserve())copy(previous.texture(),next.texture(),encoder);
            identical.remove(name);result.add(next);
        }
        return List.copyOf(result);
    }
    void publish(Map<Integer,String> outputs) {versions.commit(outputs.values());}
    void publish(Map<Integer,String> outputs,CommandEncoder encoder) {
        versions.commit(outputs.values());
        if(encoder!=null)for(var name:outputs.values()) {
            var spec=declared.get(name);
            if(spec!=null && spec.mipmaps()) {
                var view=versions.read(name);
                if(view!=null)HostImages.generateMipmaps(encoder,view.texture());
            }
        }
    }
    static boolean integer(GpuFormat format) {
        return switch(format.componentType()) {case UINT_8,SINT_8,UINT_16,SINT_16,UINT_32,SINT_32->true;default->false;};
    }
    @Override public void close() {owned.values().forEach(Owned::close);owned.clear();versions.clear();identical.clear();declared=Map.of();required=Set.of();world=null;width=height=0;frameBegun=false;}
}
