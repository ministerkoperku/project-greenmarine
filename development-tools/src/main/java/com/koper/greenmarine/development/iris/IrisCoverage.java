package com.koper.greenmarine.development.iris;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** IR-1 measurement: every default-enabled program stage through include expansion, preprocessing, translation and a strict compile. */
public final class IrisCoverage {
    public record StageResult(String world, String program, IrisStage stage, String phase, boolean success, String diagnostics) {
        /** Programs Iris only loads next to another mod (Colorwheel, Distant Horizons, Voxy, Physics Mod). */
        public boolean optional() { return program.startsWith("clrwl_") || program.startsWith("dh_") || program.startsWith("voxy") || program.startsWith("physics_")
            || program.endsWith("_voxels"); }
    }
    public static final List<String> WORLDS = List.of("world0", "world-1", "world1");

    public static Map<String, String> hostMacros() {
        var macros = new LinkedHashMap<String, String>();
        macros.put("MC_VERSION", "260300"); macros.put("MC_GL_VERSION", "460"); macros.put("MC_GLSL_VERSION", "460");
        macros.put("IS_IRIS", ""); macros.put("IRIS_VERSION", "11203"); macros.put("MC_OS_LINUX", "");
        macros.put("MC_MIPMAP_LEVEL", "4"); macros.put("MAX_COLOR_BUFFERS", "32"); macros.put("MC_GL_VENDOR_OTHER", ""); macros.put("MC_GL_RENDERER_OTHER", "");
        macros.put("MC_NORMAL_MAP", ""); macros.put("MC_SPECULAR_MAP", "");
        macros.put("IRIS_HAS_TRANSLUCENCY_SORTING", ""); macros.put("IRIS_TAG_SUPPORT", "2"); macros.put("IRIS_REQUIRES_SEPARATE_ENTITY_DRAWS", "");
        for (String extension : GL_EXTENSIONS) macros.put("MC_" + extension, "");
        macros.put("MC_RENDER_QUALITY", "1.0"); macros.put("MC_SHADOW_QUALITY", "1.0"); macros.put("MC_HAND_DEPTH", "0.125");
        String[] stages = {"NONE", "SKY", "SUNSET", "CUSTOM_SKY", "SUN", "MOON", "STARS", "VOID", "TERRAIN_SOLID", "TERRAIN_CUTOUT_MIPPED",
            "TERRAIN_CUTOUT", "ENTITIES", "BLOCK_ENTITIES", "DESTROYED_BLOCKS", "OUTLINE", "DEBUG", "HAND_SOLID", "TERRAIN_TRANSLUCENT",
            "TRIPWIRE", "PARTICLES", "CLOUDS", "RAIN_SNOW", "WORLD_BORDER", "HAND_TRANSLUCENT"};
        for (int i = 0; i < stages.length; i++) macros.put("MC_RENDER_STAGE_" + stages[i], Integer.toString(i));
        return macros;
    }
    /** Extensions a desktop OpenGL 4.6 driver reports; Iris exposes each one as MC_<name>. */
    private static final List<String> GL_EXTENSIONS;
    static {
        try (var stream = Objects.requireNonNull(IrisCoverage.class.getResourceAsStream("/iris/gl-extensions.txt"))) {
            GL_EXTENSIONS = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank()).toList();
        } catch (IOException error) { throw new ExceptionInInitializerError(error); }
    }
    private static final Set<String> FEATURES = Set.of("SEPARATE_HARDWARE_SAMPLERS", "HIGHER_SHADOWCOLOR", "CUSTOM_IMAGES", "PER_BUFFER_BLENDING", "COMPUTE_SHADERS",
        "TESSELLATION_SHADERS", "ENTITY_TRANSLUCENT", "REVERSED_CULLING", "BLOCK_EMISSION_ATTRIBUTE", "CAN_DISABLE_WEATHER", "SSBO", "FADE_VARIABLE", "TEXTURE_FILTERING");
    private static final Map<IrisSources, Map<String, String>> PACK_MACROS = Collections.synchronizedMap(new WeakHashMap<>());
    /** Host macros plus IRIS_FEATURE_* for exactly the features this pack lists in iris.features.optional. */
    public static Map<String, String> hostMacros(IrisSources sources) {
        return PACK_MACROS.computeIfAbsent(sources, key -> {
            var macros = hostMacros();
            String raw = sources.text("shaders.properties").orElse("").replaceAll("\\\\\\R\\s*", " ");
            for (String line : new MiniPreprocessor(macros).process(raw)) {
                int eq = line.indexOf('=');
                if (eq <= 0 || !line.substring(0, eq).strip().equals("iris.features.optional")) continue;
                for (String feature : line.substring(eq + 1).strip().split("\\s+")) {
                    if (feature.equals("TESSELATION_SHADERS")) feature = "TESSELLATION_SHADERS";
                    if (FEATURES.contains(feature)) macros.put("IRIS_FEATURE_" + feature, "");
                }
            }
            return Collections.unmodifiableMap(macros);
        });
    }

    /** Option macros as shaders.properties sees them: the pack's settings files run through the same conditionals. */
    public static Map<String, String> propertyMacros(IrisSources sources) {
        var macros = new LinkedHashMap<String, String>(hostMacros(sources));
        IrisOptions.declared(sources).values().forEach(option -> {
            if (!option.toggle()) macros.put(option.name(), option.initial());
            else if (option.initial().equals("true")) macros.put(option.name(), "");
            else macros.remove(option.name());
        });
        return macros;
    }

    public static Map<String, String> properties(IrisSources sources, Map<String, String> macros) {
        var values = new LinkedHashMap<String, String>();
        for (String line : new MiniPreprocessor(macros).process(sources.text("shaders.properties").orElse(""))) {
            int eq = line.indexOf('=');
            if (eq <= 0 || line.strip().startsWith("#")) continue;
            values.put(line.substring(0, eq).strip(), line.substring(eq + 1).strip());
        }
        return values;
    }

    public static List<StageResult> run(IrisSources sources, Path dump) throws IOException {
        var macros = propertyMacros(sources);
        var properties = properties(sources, macros);
        var options = IrisOptions.declared(sources);
        record Task(String world, String program, String path) {}
        var tasks = new ArrayList<Task>();
        for (String world : WORLDS) {
            var programs = new TreeMap<String, List<String>>();
            for (String path : sources.textPaths()) {
                if (!path.startsWith(world + "/") || path.indexOf('/', world.length() + 1) >= 0 || IrisStage.of(path) == null) continue;
                String file = path.substring(world.length() + 1);
                programs.computeIfAbsent(file.substring(0, file.lastIndexOf('.')), k -> new ArrayList<>()).add(path);
            }
            for (var program : programs.entrySet()) {
                String enabled = properties.get("program." + world + "/" + program.getKey() + ".enabled");
                if (enabled != null && !IrisOptions.enabled(enabled, options)) continue;
                for (String path : program.getValue()) tasks.add(new Task(world, program.getKey(), path));
            }
        }
        try {
            return tasks.parallelStream().map(task -> {
                try { return stage(sources, task.world(), task.program(), task.path(), dump); }
                catch (IOException error) { throw new java.io.UncheckedIOException(error); }
            }).toList();
        } catch (java.io.UncheckedIOException error) { throw error.getCause(); }
    }

    private static StageResult stage(IrisSources sources, String world, String program, String path, Path dump) throws IOException {
        IrisStage stage = IrisStage.of(path);
        String expanded;
        try { expanded = IrisPreprocess.expandIncludes(sources, path); }
        catch (IllegalArgumentException e) { return new StageResult(world, program, stage, "include", false, e.getMessage()); }
        var pre = IrisPreprocess.preprocess(expanded, stage, path, hostMacros(sources));
        if (!pre.success()) return new StageResult(world, program, stage, "preprocess", false, pre.diagnostics());
        IrisTranslator.Translation translation;
        try { translation = IrisTranslator.translate(pre.text(), stage); }
        catch (RuntimeException e) { return new StageResult(world, program, stage, "translate", false, e.toString()); }
        var compiled = IrisCompiler.compile(translation.text(), stage, path);
        if (dump != null) {
            Path out = dump.resolve(path + ".vk.glsl");
            Files.createDirectories(out.getParent());
            Files.writeString(out, translation.text());
            if (!compiled.success()) Files.writeString(dump.resolve(path + ".errors.txt"), compiled.diagnostics());
        }
        return new StageResult(world, program, stage, "compile", compiled.success(), compiled.diagnostics());
    }

    private static final Pattern NOISE = Pattern.compile("^[^:]*:\\d+: (error|warning): ");
    public static String report(List<StageResult> results) {
        var sb = new StringBuilder();
        var optional = results.stream().filter(StageResult::optional).toList();
        results = results.stream().filter(r -> !r.optional()).toList();
        long ok = results.stream().filter(StageResult::success).count();
        sb.append(String.format("IR-1 translate+compile: %d/%d stages (%.1f%%)%n", ok, results.size(), 100.0 * ok / Math.max(1, results.size())));
        sb.append(String.format("  mod-integration programs (not counted): %d/%d%n", optional.stream().filter(StageResult::success).count(), optional.size()));
        for (String world : WORLDS) {
            var w = results.stream().filter(r -> r.world().equals(world)).toList();
            if (w.isEmpty()) continue;
            long wok = w.stream().filter(StageResult::success).count();
            sb.append(String.format("  %-8s %d/%d%n", world, wok, w.size()));
        }
        var byStage = new TreeMap<IrisStage, long[]>();
        for (var r : results) { var c = byStage.computeIfAbsent(r.stage(), k -> new long[2]); c[1]++; if (r.success()) c[0]++; }
        byStage.forEach((stage, c) -> sb.append(String.format("  %-16s %d/%d%n", stage, c[0], c[1])));
        var blockers = new HashMap<String, Integer>();
        for (var r : results) {
            if (r.success()) continue;
            String first = Arrays.stream(r.diagnostics().split("\n")).filter(l -> l.contains("error")).findFirst().orElse(r.diagnostics().lines().findFirst().orElse("?"));
            first = r.phase() + ": " + NOISE.matcher(first.strip()).replaceFirst("");
            blockers.merge(first.length() > 160 ? first.substring(0, 160) : first, 1, Integer::sum);
        }
        sb.append("Failing stages:\n");
        for (var r : results) if (!r.success()) sb.append("  ").append(r.world()).append('/').append(r.program()).append('.').append(r.stage().extension)
            .append("  [").append(r.phase()).append("] ").append(r.diagnostics().lines().filter(l -> l.contains("error")).findFirst().orElse("").strip()).append('\n');
        sb.append("Top blockers (first error per stage):\n");
        blockers.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(25)
            .forEach(e -> sb.append(String.format("  %4d  %s%n", e.getValue(), e.getKey())));
        return sb.toString();
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 1) { System.err.println("usage: IrisCoverage <iris pack dir|zip> [dump dir]"); System.exit(2); }
        var results = run(IrisSources.load(Path.of(args[0])), args.length > 1 ? Path.of(args[1]) : null);
        System.out.print(report(results));
    }
}
