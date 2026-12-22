package com.koper.greenmarine.client.terrain;

import com.koper.greenmarine.api.render.TerrainCapture;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.lwjgl.system.MemoryUtil;
import java.lang.ref.Cleaner;
import java.nio.*;
import java.util.*;

/** Owned records, attached by mesh identity, never by section coordinates. */
public final class TerrainSidecarData implements AutoCloseable {
    public static final class Layer {
        // Off the Java heap: a view distance of records would otherwise be copied by every young collection.
        // Freed with the GPU storage on the render thread; the cleaner covers data that was never published.
        private static final Cleaner CLEANER=Cleaner.create();
        private record Release(long address) implements Runnable {@Override public void run() {MemoryUtil.nmemFree(address);}}
        private final int size;
        private final Cleaner.Cleanable memory;
        private ByteBuffer bytes;
        private final byte[] hostVertices;
        private GpuBuffer gpu,drawMetadata;
        private int hostBaseVertex;
        // Which mirror range already holds these bytes; render thread only.
        TerrainMirror.Mirror mirror;
        long mirrorOffset;
        public Layer(byte[] bytes,byte[] hostVertices){this(ByteBuffer.wrap(bytes),hostVertices);}
        /** Copies the remaining bytes of source without moving its position. */
        Layer(ByteBuffer source,byte[] hostVertices) {
            size=source.remaining();this.hostVertices=hostVertices.clone();
            long address=MemoryUtil.nmemAllocChecked(Math.max(1,size));memory=CLEANER.register(this,new Release(address));
            bytes=MemoryUtil.memByteBuffer(address,size);bytes.put(0,source,source.position(),size);
        }
        /** Valid until this data is released on the render thread. */
        public ByteBuffer records(){
            if(bytes==null)throw new IllegalStateException("Terrain records were released");
            return bytes.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
        }
        /** Optional verification copy, retained only while the diagnostic flag is enabled. */
        public ByteBuffer hostVertices(){return ByteBuffer.wrap(hostVertices).asReadOnlyBuffer().order(ByteOrder.nativeOrder());}
        /** The live bytes, or null once released; render thread only. */
        ByteBuffer rawRecords(){return bytes;}
        public int vertexCount(){return size/TerrainVertex.BYTES;}
        public GpuBuffer gpu(){return gpu;}
        public void gpu(GpuBuffer value){gpu=value;}
        public GpuBuffer drawMetadata(){return drawMetadata;}
        public int hostBaseVertex(){return hostBaseVertex;}
        public void drawMetadata(GpuBuffer value,int baseVertex){if(drawMetadata!=null)drawMetadata.close();drawMetadata=value;hostBaseVertex=baseVertex;}
        void close(){bytes=null;memory.clean();if(gpu!=null){gpu.close();gpu=null;}if(drawMetadata!=null){drawMetadata.close();drawMetadata=null;}}
    }
    private final long generation;
    private final int sectionX,sectionY,sectionZ;
    private final Map<ChunkSectionLayer,Layer> layers;
    private volatile boolean closed;
    public TerrainSidecarData(long generation,int x,int y,int z,Map<ChunkSectionLayer,Layer> layers) {
        this.generation=generation;sectionX=x;sectionY=y;sectionZ=z;this.layers=Map.copyOf(layers);
    }
    public boolean current(){return !closed&&generation==TerrainCapture.configuration().generation();}
    public Map<ChunkSectionLayer,Layer> layers(){return layers;}
    public int sectionX(){return sectionX;}public int sectionY(){return sectionY;}public int sectionZ(){return sectionZ;}
    public long generation(){return generation;}
    /** Mesh release may run on a section worker; only render-thread collection destroys GPU storage. */
    @Override public synchronized void close(){if(closed)return;closed=true;TerrainSidecars.retire(this);}
    void releaseGpu(){layers.values().forEach(Layer::close);}
}
