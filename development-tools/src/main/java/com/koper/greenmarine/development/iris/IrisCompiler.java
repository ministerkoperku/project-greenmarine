package com.koper.greenmarine.development.iris;

import java.nio.ByteBuffer;
import static org.lwjgl.util.shaderc.Shaderc.*;

/** Strict Vulkan GLSL compile (no relaxed rules): what passes here is what a converted pack can ship. */
public final class IrisCompiler {
    public record Result(boolean success, String diagnostics, byte[] spirv) {}
    private IrisCompiler() {}

    public static Result compile(String source, IrisStage stage, String name) {
        return compile(source, stage, name, true);
    }

    /** Program-linked sources must declare every descriptor binding and interface location explicitly. */
    public static Result compileExplicit(String source, IrisStage stage, String name) {
        return compile(source, stage, name, false);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Result> SUCCESSES = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile String cache = System.getProperty("greenmarine.iris.compileCache");
    /** Keeps compiled stages between runs, so changing one pack option only compiles the stages it reaches. */
    public static void cacheDirectory(java.nio.file.Path directory) { cache = directory.toString(); }

    /** Identical sources recur across dimensions and passes; only clean successes are reused, so diagnostics keep their own names. */
    private static Result compile(String source, IrisStage stage, String name, boolean automatic) {
        String key = key(source, stage, automatic);
        var known = SUCCESSES.get(key);
        if (known != null) return known;
        var file = cache == null ? null : java.nio.file.Path.of(cache, key + ".spv");
        try {
            if (file != null && java.nio.file.Files.exists(file)) return new Result(true, "", java.nio.file.Files.readAllBytes(file));
            var result = compileNow(source, stage, name, automatic);
            if (result.success() && result.diagnostics().isEmpty()) {
                if (file == null) SUCCESSES.put(key, result);
                else {
                    java.nio.file.Files.createDirectories(file.getParent());
                    var partial = java.nio.file.Files.createTempFile(file.getParent(), "stage", ".tmp");
                    java.nio.file.Files.write(partial, result.spirv());
                    java.nio.file.Files.move(partial, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return result;
        } catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
    }
    private static String key(String source, IrisStage stage, boolean automatic) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            digest.update((stage + "|" + automatic + "|vk1.2|").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest.digest(source.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) { throw new AssertionError(error); }
    }

    private static Result compileNow(String source, IrisStage stage, String name, boolean automatic) {
        long compiler = shaderc_compiler_initialize(), options = 0, result = 0;
        if (compiler == 0) return new Result(false, "Shaderc unavailable", new byte[0]);
        try {
            options = shaderc_compile_options_initialize();
            shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
            shaderc_compile_options_set_target_spirv(options, shaderc_spirv_version_1_5);
            shaderc_compile_options_set_auto_map_locations(options, automatic);
            shaderc_compile_options_set_auto_bind_uniforms(options, automatic);
            long finalOptions = options;
            result = NativeText.with(source, name, (text, file, entry) -> shaderc_compile_into_spv(compiler, text, stage.shadercKind(), file, entry, finalOptions));
            String diagnostics = shaderc_result_get_error_message(result);
            if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success)
                return new Result(false, diagnostics == null ? "Compilation failed" : diagnostics, new byte[0]);
            ByteBuffer bytes = shaderc_result_get_bytes(result);
            byte[] spirv = new byte[bytes.remaining()]; bytes.get(spirv);
            return new Result(true, diagnostics == null ? "" : diagnostics, spirv);
        } finally {
            if (result != 0) shaderc_result_release(result);
            if (options != 0) shaderc_compile_options_release(options);
            shaderc_compiler_release(compiler);
        }
    }
}
