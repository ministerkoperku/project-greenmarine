package com.koper.greenmarine.client;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import java.nio.*;

/** Uploads one small host block only when its bytes differ from the last upload into the same buffer.
 * The host follows every buffer write with a global memory barrier, and most passes rebind unchanged blocks. */
public final class HostBlock {
    private GpuBuffer target;
    private ByteBuffer last;

    /** Writes the data's remaining bytes to the start of the buffer; returns whether anything was uploaded. */
    public boolean write(CommandEncoder encoder,GpuBuffer buffer,ByteBuffer data) {
        if(!changed(buffer,data))return false;
        encoder.writeToBuffer(buffer.slice(0,data.remaining()),data);
        return true;
    }
    boolean changed(GpuBuffer buffer,ByteBuffer data) {
        if(target==buffer && last!=null && last.equals(data))return false;
        if(last==null || last.capacity()!=data.remaining())last=ByteBuffer.allocateDirect(data.remaining());
        last.clear();last.put(data.duplicate()).flip();target=buffer;
        return true;
    }
}
