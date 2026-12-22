package com.koper.scene;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import java.util.*;
import java.util.function.BiConsumer;

/** Timestamps every render pass and compute submission; a mark's cost runs until the next mark. Off unless -Dscene.gpu. */
public final class GpuMarks {
    public static final boolean ENABLED = Boolean.getBoolean("scene.gpu");
    private static final int SIZE = 512, RING = 6;
    private static final class Frame { GpuQueryPool pool; int[] queries; final List<String> labels = new ArrayList<>(); }
    private static final Frame[] FRAMES = new Frame[RING];
    private static final Map<String, double[]> TOTALS = new LinkedHashMap<>();
    private static int at, frames;
    private static boolean measuring;

    private static int sequence;
    public static int next() { return sequence++; }
    public static void mark(String label, BiConsumer<GpuQueryPool, Integer> writer) {
        var frame = FRAMES[at];
        if (!ENABLED || frame == null || frame.labels.size() >= SIZE) return;
        frame.labels.add(label);
        writer.accept(frame.pool, frame.labels.size() - 1);
    }
    /** OpenGL counterpart, used only next to real Iris. */
    public static void gl(String label) {
        var frame = FRAMES[at];
        if (!ENABLED || frame == null || frame.queries == null || frame.labels.size() >= SIZE) return;
        frame.labels.add(label);
        org.lwjgl.opengl.GL33C.glQueryCounter(frame.queries[frame.labels.size() - 1], org.lwjgl.opengl.GL33C.GL_TIMESTAMP);
    }
    /** Innermost GreenMarine frame, so unnamed submissions can be told apart. */
    public static String caller() {
        return StackWalker.getInstance().walk(frames -> frames.filter(f -> f.getClassName().startsWith("com.koper.greenmarine")).limit(2)
            .map(f -> f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1) + "." + f.getMethodName()).collect(java.util.stream.Collectors.joining("<")));
    }
    private static final boolean GL = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris");
    static void frame(boolean measure) {
        if (!ENABLED || RenderSystem.tryGetDevice() == null) return;
        if (measure && !measuring) { TOTALS.clear(); frames = 0; }
        measuring = measure;
        sequence = 0;
        at = (at + 1) % RING;
        if (FRAMES[at] == null) { FRAMES[at] = new Frame(); 
            if (GL) org.lwjgl.opengl.GL33C.glGenQueries(FRAMES[at].queries = new int[SIZE]);
            else FRAMES[at].pool = RenderSystem.getDevice().createTimestampQueryPool(SIZE); }
        var frame = FRAMES[at];
        if (measure && frame.labels.size() > 1) {
            OptionalLong[] values;
            if (GL) {
                values = new OptionalLong[frame.labels.size()];
                for (int i = 0; i < values.length; i++) values[i] = OptionalLong.of(org.lwjgl.opengl.GL33C.glGetQueryObjectui64(frame.queries[i], org.lwjgl.opengl.GL33C.GL_QUERY_RESULT));
            } else values = frame.pool.getValues(0, frame.labels.size());
            double period = GL ? 1 : RenderSystem.getDevice().getDeviceInfo().timestampPeriod();
            if (Arrays.stream(values).allMatch(OptionalLong::isPresent)) {
                frames++;
                for (int i = 0; i + 1 < values.length; i++)
                    TOTALS.computeIfAbsent(frame.labels.get(i), key -> new double[1])[0] += (values[i + 1].getAsLong() - values[i].getAsLong()) * period / 1e6;
            }
        }
        frame.labels.clear();
        if (GL) gl("frame start");
    }
    static JsonObject report() {
        var out = new JsonObject();
        double sum = 0;
        for (var value : TOTALS.values()) sum += value[0];
        out.addProperty("total", Math.round(sum / Math.max(1, frames) * 1000) / 1000.0);
        // Frame order, so a cost with no label of its own can be placed.
        TOTALS.entrySet().forEach(e -> out.addProperty(e.getKey(), Math.round(e.getValue()[0] / Math.max(1, frames) * 1000) / 1000.0));
        return out;
    }
}
