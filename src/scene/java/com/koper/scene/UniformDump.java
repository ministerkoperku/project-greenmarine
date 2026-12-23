package com.koper.scene;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import static org.lwjgl.opengl.GL33C.*;

/** Writes the uniform values each renderer used, by name: GL program state for Iris, the frame snapshot for GreenMarine. */
final class UniformDump {
    static void write(Path file, boolean iris) throws Exception {
        var values = new TreeMap<String, Set<String>>();
        if (iris) {
            // Iris on Vulkan keeps its uniforms in buffers that cannot be read back by name.
            try { org.lwjgl.opengl.GL.getCapabilities(); } catch (IllegalStateException vulkan) { return; }
            programs(values);
        } else snapshot(values);
        Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(values));
    }
    private static void programs(Map<String, Set<String>> values) {
        for (int program = 1; program < 4096; program++) {
            if (!glIsProgram(program)) continue;
            int count = glGetProgrami(program, GL_ACTIVE_UNIFORMS);
            for (int i = 0; i < count; i++) {
                var size = org.lwjgl.BufferUtils.createIntBuffer(1); var type = org.lwjgl.BufferUtils.createIntBuffer(1);
                String name = glGetActiveUniform(program, i, size, type);
                int location = glGetUniformLocation(program, name);
                if (location < 0) continue;
                boolean integer = switch (type.get(0)) { case GL_INT, GL_INT_VEC2, GL_INT_VEC3, GL_INT_VEC4, GL_BOOL -> true; default -> false; };
                int components = switch (type.get(0)) {
                    case GL_FLOAT, GL_INT, GL_BOOL -> 1; case GL_FLOAT_VEC2, GL_INT_VEC2 -> 2; case GL_FLOAT_VEC3, GL_INT_VEC3 -> 3;
                    case GL_FLOAT_VEC4, GL_INT_VEC4 -> 4; case GL_FLOAT_MAT3 -> 9; case GL_FLOAT_MAT4 -> 16; default -> 0;
                };
                if (components == 0) continue;
                String text;
                if (integer) { int[] v = new int[16]; glGetUniformiv(program, location, v); text = Arrays.toString(Arrays.copyOf(v, components)); }
                else { float[] v = new float[16]; glGetUniformfv(program, location, v); text = Arrays.toString(Arrays.copyOf(v, components)); }
                values.computeIfAbsent(name, key -> new TreeSet<>()).add(text);
            }
        }
    }
    private static void snapshot(Map<String, Set<String>> values) throws Exception {
        var inputs = Class.forName("com.koper.greenmarine.client.PackRenderer").getDeclaredField("CUSTOM_INPUTS");
        inputs.setAccessible(true);
        var field = inputs.getType().getDeclaredField("frameValues");
        field.setAccessible(true);
        ((Map<?, ?>)field.get(inputs.get(null))).forEach((name, value) -> values.put(name.toString(), Set.of(
            value instanceof float[] f ? Arrays.toString(f) : value instanceof int[] n ? Arrays.toString(n) : value.toString())));
    }
}
