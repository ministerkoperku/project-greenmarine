package com.koper.greenmarine.development.iris;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class IrisOptionsTest {
    private static final String SETTINGS = """
        #define BLOOM // glow
        //#define GRASS
        #define UNUSED_FLAG
        #define STEPS 8 // [4 8 16]
        #define HELPER 3
        const float sunPathRotation = -35.0; // [-35.0 0.0 35.0]
        const float ordinary = 1.0; // [1.0 2.0]
        """;
    private static Map<String, byte[]> files() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("shaders/lib/settings.glsl", SETTINGS.getBytes(StandardCharsets.UTF_8));
        files.put("shaders/final.fsh", "#include \"/lib/settings.glsl\"\n#ifdef BLOOM\n#endif\n#ifdef GRASS\n#endif\nvoid main(){}\n".getBytes(StandardCharsets.UTF_8));
        files.put("shaders/shaders.properties", """
            profile.LOW = !BLOOM STEPS:4 !program.composite3
            profile.HIGH = profile.LOW BLOOM GRASS STEPS=16 GONE:1
            screen = <profile> [LIGHT] STEPS
            screen.LIGHT = BLOOM \\
                GRASS
            screen.LIGHT.columns = 1
            """.getBytes(StandardCharsets.UTF_8));
        files.put("shaders/lang/en_us.lang", "option.STEPS=Step count\nvalue.STEPS.4=Few\nprofile.LOW=Low end\n".getBytes(StandardCharsets.UTF_8));
        return files;
    }
    private static IrisOptions options() throws IOException { return IrisOptions.read(IrisSources.of(files())); }
    private static String settings(Map<String, byte[]> files) { return new String(files.get("shaders/lib/settings.glsl"), StandardCharsets.UTF_8); }

    @Test void onlyDeclaredChoicesAreOptions() throws IOException {
        var options = options();
        assertEquals(Set.of("BLOOM", "GRASS", "STEPS", "sunPathRotation"), options.options().keySet());
        assertEquals("false", options.options().get("GRASS").initial());
        assertEquals(List.of("4", "8", "16"), options.options().get("STEPS").values());
        assertEquals("Step count", options.title("STEPS")); assertEquals("Few", options.valueTitle("STEPS", "4")); assertEquals("On", options.valueTitle("BLOOM", "true"));
        assertEquals(List.of("BLOOM", "GRASS"), options.pages().get("LIGHT").entries()); assertEquals(1, options.pages().get("LIGHT").columns());
        assertEquals(List.of("<profile>", "[LIGHT]", "STEPS"), options.pages().get("").entries());
    }
    @Test void presetsInheritAndLaterChoicesWin() throws IOException {
        var options = options(); var chosen = options.choose(List.of("profile=HIGH", "STEPS=4", "sunPathRotation=0.0"));
        assertEquals(Map.of("GRASS", "true", "STEPS", "4", "sunPathRotation", "0.0", "program.composite3", "false"), chosen);
        var edited = options.apply(files(), chosen); String text = settings(edited);
        assertTrue(text.contains("#define BLOOM // glow")); assertTrue(text.contains("\n#define GRASS\n")); assertTrue(text.contains("#define STEPS 4 // [4 8 16]"));
        assertTrue(text.contains("sunPathRotation = 0.0;")); assertTrue(text.contains("const float ordinary = 1.0;")); assertTrue(text.contains("#define HELPER 3"));
        assertTrue(new String(edited.get("shaders/shaders.properties"), StandardCharsets.UTF_8).contains("program.composite3.enabled=false"));
        assertEquals("HIGH", options.matching(options.choose(List.of("profile=HIGH")))); assertNull(options.matching(Map.of("STEPS", "8")));
    }
    @Test void defaultsChangeNothingAndMistakesFail() throws IOException {
        var options = options(); assertEquals(SETTINGS, settings(options.apply(files(), options.choose(List.of("STEPS=8", "BLOOM=true")))));
        assertTrue(settings(options.apply(files(), options.choose(List.of("BLOOM=false")))).contains("//#define BLOOM // glow"));
        for (String wrong : List.of("NOPE=1", "BLOOM=2", "STEPS=8;x", "STEPS", "profile=NONE")) assertThrows(IllegalArgumentException.class, () -> options.choose(List.of(wrong)));
    }
    @Test void programConditionsSeeOptionsOfAnyFileAndTrustUnknownNames() throws IOException {
        var options = IrisOptions.declared(IrisSources.of(Map.of("shaders/dimensions/pass.fsh", "#define REFLECT\n#ifdef REFLECT\n#endif\n// #define OFF\n#ifdef OFF\n#endif\n#define ONLY_DEFINED\n#if defined ONLY_DEFINED\n#endif\n".getBytes(StandardCharsets.UTF_8))));
        assertTrue(IrisOptions.enabled("REFLECT && NOT_AN_OPTION", options));
        assertFalse(IrisOptions.enabled("REFLECT && OFF", options));
        assertTrue(IrisOptions.enabled("!OFF", options));
        assertFalse(IrisOptions.enabled("false", options));
        assertFalse(options.containsKey("ONLY_DEFINED"));
    }
}
