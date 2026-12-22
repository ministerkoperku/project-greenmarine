package com.koper.greenmarine.client;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import static org.junit.jupiter.api.Assertions.*;

class HostBlockTest {
    private static ByteBuffer bytes(float... values) {
        var data=ByteBuffer.allocateDirect(values.length*4);for(float value:values)data.putFloat(value);return data.flip();
    }
    private static GpuBuffer buffer() {
        return (GpuBuffer)Proxy.newProxyInstance(GpuBuffer.class.getClassLoader(),new Class<?>[]{GpuBuffer.class},(proxy,method,arguments)->{throw new UnsupportedOperationException();});
    }
    @Test void onlyChangedBytesOrAnotherBufferUpload() {
        var first=buffer();var second=buffer();
        var block=new HostBlock();var data=bytes(1,2);
        assertTrue(block.changed(first,data));assertEquals(8,data.remaining());
        assertFalse(block.changed(first,bytes(1,2)));
        assertTrue(block.changed(first,bytes(1,3)));assertFalse(block.changed(first,bytes(1,3)));
        assertTrue(block.changed(second,bytes(1,3)));
        assertTrue(block.changed(second,bytes(1)));assertTrue(block.changed(second,bytes(1,3)));
    }
}
