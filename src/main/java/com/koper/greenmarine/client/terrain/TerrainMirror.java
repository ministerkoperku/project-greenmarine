package com.koper.greenmarine.client.terrain;

import com.koper.greenmarine.client.HostStorage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.*;
import net.minecraft.client.renderer.chunk.*;
import java.nio.*;
import java.util.*;

/**
 * One storage buffer per host terrain heap, holding each vertex's captured record at the same vertex index.
 * Draws then need no per-section descriptor, so whole layers stay a single indirect call.
 */
public final class TerrainMirror {
    static final class Mirror {
        private GpuBuffer buffer;
        private long capacity;
    }
    private static final int INITIAL=16<<20;
    private static final Map<GpuBuffer,Mirror> MIRRORS=new IdentityHashMap<>();
    private static volatile boolean enabled;
    private static ByteBuffer scratch;
    private static long uploads;
    private TerrainMirror() {}

    public static void configure(boolean value) {enabled=value;}
    public static boolean enabled() {return enabled;}
    public static long uploads() {return uploads;}

    static long recordOffset(long hostOffset,int hostStride) {return Math.multiplyExact(Math.floorDiv(hostOffset,(long)hostStride),(long)TerrainVertex.BYTES);}

    /** Render thread, outside a render pass: called for every section layer that is about to be drawn. */
    public static void ensure(Object mesh,ChunkSectionLayer layer,SectionRenderDispatcher.RenderSectionBufferSlice slice) {
        if(!enabled || slice==null)return;
        var data=TerrainSidecars.data(mesh);
        var records=data==null?null:data.layers().get(layer);
        if(records==null || records.vertexCount()==0)return;
        long offset=recordOffset(slice.vertexBufferOffset(),layer.vertexFormat().getVertexSize());
        var mirror=MIRRORS.computeIfAbsent(slice.vertexBuffer(),key->new Mirror());
        if(records.mirror==mirror && records.mirrorOffset==offset)return;
        byte[] bytes=records.rawRecords();var encoder=RenderSystem.getDevice().createCommandEncoder();
        if(offset+bytes.length>mirror.capacity) {
            long capacity=Math.max(INITIAL,mirror.capacity);
            while(capacity<offset+bytes.length)capacity*=2;
            long size=capacity;
            var grown=HostStorage.create(()->RenderSystem.getDevice().createBuffer(()->"GreenMarine terrain attribute mirror",GpuBuffer.USAGE_COPY_SRC|GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_UNIFORM,size));
            if(mirror.buffer!=null) {encoder.copyToBuffer(mirror.buffer.slice(),grown.slice(0,mirror.capacity));mirror.buffer.close();}
            mirror.buffer=grown;mirror.capacity=capacity;
        }
        if(scratch==null || scratch.capacity()<bytes.length)scratch=ByteBuffer.allocateDirect(Math.max(1<<20,Integer.highestOneBit(bytes.length)*2)).order(ByteOrder.nativeOrder());
        scratch.clear();scratch.put(bytes).flip();
        encoder.writeToBuffer(mirror.buffer.slice(offset,bytes.length),scratch);
        records.mirror=mirror;records.mirrorOffset=offset;uploads++;
    }
    /** Null when nothing from this heap was captured. */
    public static GpuBufferSlice slice(GpuBuffer host) {
        var mirror=MIRRORS.get(host);
        return mirror==null || mirror.buffer==null?null:mirror.buffer.slice();
    }
    static void collect() {
        MIRRORS.entrySet().removeIf(entry->{
            if(enabled && !entry.getKey().isClosed())return false;
            if(entry.getValue().buffer!=null)entry.getValue().buffer.close();
            return true;
        });
    }
}
