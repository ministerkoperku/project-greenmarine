package com.koper.greenmarine.development.iris;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** User options a pack declares in its GLSL, its presets and option screens, and the source edits that apply a choice.
 * Follows Iris: a choice rewrites the declaring #define or const line, everything else follows from preprocessing. */
public final class IrisOptions {
    /** Boolean options list true and false. The initial value is the one the untouched source has. */
    public record Option(String name, boolean toggle, String initial, List<String> values) {
        public Option { values = List.copyOf(values); }
    }
    /** Entries are option names, "[SCREEN]", "&lt;empty&gt;", "&lt;profile&gt;" or "*". */
    public record Page(String name, int columns, List<String> entries) {
        public Page { entries = List.copyOf(entries); }
    }
    private static final Pattern DEFINE = Pattern.compile("^(\\s*)((?://+\\s*)?)#define\\s+([A-Za-z_]\\w*)(?:[ \\t]+(?!//)(\\S+))?[ \\t]*(//.*)?$");
    private static final Pattern CONST = Pattern.compile("^(\\s*const\\s+(?:int|float|bool)\\s+)([A-Za-z_]\\w*)(\\s*=\\s*)([^;\\s]+)(\\s*;\\s*)(//.*)?$");
    private static final Pattern REFERENCE = Pattern.compile("(?m)^[ \\t]*#(?:ifdef|ifndef)[ \\t]+(\\w+)[ \\t]*\\r?$");
    private static final Pattern CHOICES = Pattern.compile("\\[([^\\]]*)\\]");
    /** Constants Iris lets a pack expose; any other const line is ordinary source. */
    private static final Pattern CONSTANT_NAME = Pattern.compile("shadow(MapResolution|Distance|DistanceRenderMul|IntervalSize|MapFov|HardwareFiltering[01]?"
        + "|(tex|color)[0-9]*(Mipmap|Nearest|MinMagNearest)|(tex|color)Mipmap)|(generateShadow|generateShadowColor)Mipmap|entityShadowDistanceMul|voxelDistance"
        + "|(wetness|dryness|eyeBrightness|centerDepth)Halflife|sunPathRotation|ambientOcclusionLevel|superSamplingLevel|noiseTextureResolution");

    private final Map<String, Option> options;
    private final Map<String, List<String>> profiles;
    private final Map<String, Page> pages;
    private final Map<String, String> language;
    private final Set<String> sliders;

    private IrisOptions(Map<String, Option> options, Map<String, List<String>> profiles, Map<String, Page> pages, Map<String, String> language, Set<String> sliders) {
        this.sliders = sliders; this.options = options; this.profiles = profiles; this.pages = pages; this.language = language;
    }
    public Map<String, Option> options() { return options; }
    public Set<String> profiles() { return profiles.keySet(); }
    public boolean slider(String option) { return sliders.contains(option); }
    /** The main page has an empty name. */
    public Map<String, Page> pages() { return pages; }

    /** Every option of the pack with its current value. As in Iris, a toggle counts only when an #ifdef or #ifndef names it. */
    static Map<String, Option> declared(IrisSources sources) {
        var referenced = new HashSet<String>(); var found = new TreeMap<String, Option>(); var conflicting = new HashSet<String>();
        for (String path : sources.textPaths()) if (glsl(path)) {
            var matcher = REFERENCE.matcher(sources.text(path).orElseThrow());
            while (matcher.find()) referenced.add(matcher.group(1));
        }
        for (String path : sources.textPaths()) if (glsl(path)) for (String line : sources.text(path).orElseThrow().split("\n")) {
            var option = declared(line, referenced);
            if (option == null) continue;
            var known = found.putIfAbsent(option.name(), option);
            // Files disagreeing about a default would make one choice mean two things.
            if (known != null && (known.toggle() != option.toggle() || !known.initial().equals(option.initial()))) conflicting.add(option.name());
        }
        found.keySet().removeAll(conflicting);
        return found;
    }
    /** Condition of a program: Iris takes names that are no toggle of the pack as true. */
    static boolean enabled(String expression, Map<String, Option> options) {
        var names = Pattern.compile("[A-Za-z_]\\w*").matcher(expression);
        return new MiniPreprocessor(Map.of()).truthy(names.replaceAll(name -> {
            var option = options.get(name.group());
            return name.group().equals("false") || option != null && option.toggle() && option.initial().equals("false") ? "0" : "1";
        }));
    }
    public static IrisOptions read(IrisSources sources) {
        var found = declared(sources);
        var macros = new LinkedHashMap<String, String>();
        IrisCoverage.propertyMacros(sources).forEach((key, value) -> macros.put(key, value.isBlank() ? "1" : value));
        var properties = IrisPipelinePlan.parseProperties(sources.text("shaders.properties").orElse(""), macros, new ArrayList<>(), new ArrayList<>(), "shaders.properties");
        var profiles = new LinkedHashMap<String, List<String>>(); var pages = new LinkedHashMap<String, Page>();
        properties.forEach((key, value) -> {
            var tokens = value.isBlank() ? List.<String>of() : List.of(value.strip().split("\\s+"));
            if (key.startsWith("profile.")) profiles.put(key.substring(8), tokens);
            else if (key.equals("screen") || key.startsWith("screen.") && !key.endsWith(".columns")) {
                String name = key.equals("screen") ? "" : key.substring(7);
                int columns = 2;
                try { columns = Math.clamp(Integer.parseInt(properties.getOrDefault(key + ".columns", "2").strip()), 1, 4); } catch (NumberFormatException keepDefault) { }
                pages.put(name, new Page(name, columns, tokens));
            }
        });
        var language = new HashMap<String, String>();
        sources.text("lang/en_us.lang").or(() -> sources.text("lang/en_US.lang")).ifPresent(text -> {
            for (String line : text.split("\n")) {
                int equals = line.indexOf('=');
                if (equals > 0 && !line.stripLeading().startsWith("#")) language.put(line.substring(0, equals).strip(), line.substring(equals + 1).strip());
            }
        });
        return new IrisOptions(Collections.unmodifiableMap(found), Collections.unmodifiableMap(profiles), Collections.unmodifiableMap(pages), Map.copyOf(language),
            Set.of(new HashSet<>(List.of(properties.getOrDefault("sliders", "").strip().split("\\s+"))).toArray(String[]::new)));
    }

    /** What selecting a preset sets; parents apply first. Disabled programs appear as "program.name" set to false. */
    public Map<String, String> profile(String name) {
        var result = new LinkedHashMap<String, String>(); profile(name, result, new HashSet<>()); return result;
    }
    private void profile(String name, Map<String, String> result, Set<String> visiting) {
        var tokens = profiles.get(name);
        if (tokens == null) throw new IllegalArgumentException("Unknown profile: " + name);
        if (!visiting.add(name)) throw new IllegalArgumentException("Profile includes itself: " + name);
        for (String token : tokens) {
            int split = split(token);
            if (token.startsWith("profile.")) profile(token.substring(8), result, visiting);
            else if (token.startsWith("!")) result.put(token.substring(1), "false");
            else if (split > 0) result.put(token.substring(0, split), token.substring(split + 1));
            else result.put(token, "true");
        }
        visiting.remove(name);
    }
    private static int split(String token) {
        int colon = token.indexOf(':'), equals = token.indexOf('=');
        return colon < 0 ? equals : equals < 0 ? colon : Math.min(colon, equals);
    }
    /** The most specific preset the chosen values match, as Iris shows it, or null for a custom mix. */
    public String matching(Map<String, String> chosen) {
        String best = null; int size = -1;
        for (String name : profiles.keySet()) {
            var values = profile(name);
            if (values.size() > size && values.entrySet().stream().allMatch(e -> !options.containsKey(e.getKey()) || value(chosen, e.getKey()).equals(e.getValue()))) {
                best = name; size = values.size();
            }
        }
        return best;
    }
    public String value(Map<String, String> chosen, String option) {
        var known = options.get(option);
        return chosen.getOrDefault(option, known == null ? "" : known.initial());
    }

    /** "profile=NAME" plus "OPTION=value" entries, later ones winning; unknown names and values fail. */
    public Map<String, String> choose(Collection<String> entries) {
        var chosen = new LinkedHashMap<String, String>();
        for (String entry : entries) {
            int equals = entry.indexOf('=');
            if (equals <= 0) throw new IllegalArgumentException("Expected NAME=value: " + entry);
            String name = entry.substring(0, equals).strip(), value = entry.substring(equals + 1).strip();
            if (name.equals("profile")) { chosen.keySet().removeIf(key -> key.startsWith("program.")); chosen.putAll(profile(value)); continue; }
            if (name.startsWith("program.") && value.equals("false")) { chosen.put(name, value); continue; }
            var option = options.get(name);
            if (option == null) throw new IllegalArgumentException("Unknown option: " + name);
            if (option.toggle() && !option.values().contains(value)) throw new IllegalArgumentException(name + " accepts true or false");
            if (!value.matches("[-+.\\w]+")) throw new IllegalArgumentException("Invalid value for " + name);
            chosen.put(name, value);
        }
        // Presets may name options a pack no longer declares; Iris ignores those too.
        chosen.keySet().removeIf(name -> !options.containsKey(name) && !name.startsWith("program."));
        chosen.entrySet().removeIf(e -> options.containsKey(e.getKey()) && options.get(e.getKey()).initial().equals(e.getValue()));
        return chosen;
    }

    /** Copy of the pack files (any prefix before shaders/) with the chosen values written into their declarations. */
    public Map<String, byte[]> apply(Map<String, byte[]> files, Map<String, String> chosen) {
        if (chosen.isEmpty()) return files;
        var result = new LinkedHashMap<String, byte[]>(files);
        result.replaceAll((path, data) -> {
            if (path.endsWith("shaders/shaders.properties")) {
                var extra = new StringBuilder();
                chosen.forEach((name, value) -> { if (name.startsWith("program.") && value.equals("false")) extra.append('\n').append(name).append(".enabled=false"); });
                return extra.isEmpty() ? data : (new String(data, StandardCharsets.UTF_8) + extra + "\n").getBytes(StandardCharsets.UTF_8);
            }
            if (!glsl(path)) return data;
            String text = new String(data, StandardCharsets.UTF_8), edited = edit(text, chosen);
            return edited.equals(text) ? data : edited.getBytes(StandardCharsets.UTF_8);
        });
        return result;
    }
    private String edit(String text, Map<String, String> chosen) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i]; boolean carriage = line.endsWith("\r");
            if (carriage) line = line.substring(0, line.length() - 1);
            var define = DEFINE.matcher(line); var constant = CONST.matcher(line);
            if (define.matches()) {
                String name = define.group(3), value = chosen.get(name); var option = options.get(name);
                if (value == null || option == null) continue;
                String comment = define.group(5) == null ? "" : " " + define.group(5);
                if (option.toggle() && define.group(4) == null) line = define.group(1) + (value.equals("true") ? "" : "//") + "#define " + name + comment;
                else if (!option.toggle() && define.group(4) != null && define.group(2).isEmpty()) line = define.group(1) + "#define " + name + " " + value + comment;
            } else if (constant.matches() && options.containsKey(constant.group(2)) && chosen.containsKey(constant.group(2)))
                line = constant.group(1) + constant.group(2) + constant.group(3) + chosen.get(constant.group(2)) + constant.group(5) + Objects.requireNonNullElse(constant.group(6), "");
            lines[i] = carriage ? line + "\r" : line;
        }
        return String.join("\n", lines);
    }

    public String title(String option) { return language.getOrDefault("option." + option, option); }
    public String help(String option) { return language.getOrDefault("option." + option + ".comment", ""); }
    public String pageTitle(String page) { return language.getOrDefault("screen." + page, page); }
    public String pageHelp(String page) { return language.getOrDefault("screen." + page + ".comment", ""); }
    public String profileTitle(String profile) { return language.getOrDefault("profile." + profile, profile); }
    public String valueTitle(String option, String value) {
        String named = language.get("value." + option + "." + value);
        if (named != null) return named;
        if (options.containsKey(option) && options.get(option).toggle()) return value.equals("true") ? "On" : "Off";
        return language.getOrDefault("prefix." + option, "") + value + language.getOrDefault("suffix." + option, "");
    }

    private static boolean glsl(String path) { return path.matches(".*\\.(glsl|[vfgc]sh|tcs|tes)"); }
    private static Option declared(String line, Set<String> referenced) {
        if (line.indexOf("#define") < 0 && line.indexOf("const") < 0) return null;
        if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
        var define = DEFINE.matcher(line);
        if (define.matches()) {
            String name = define.group(3), value = define.group(4); boolean commented = !define.group(2).isEmpty();
            if (value == null) return referenced.contains(name) ? new Option(name, true, Boolean.toString(!commented), List.of("true", "false")) : null;
            var values = choices(define.group(5), value);
            return commented || values == null ? null : new Option(name, false, value, values);
        }
        var constant = CONST.matcher(line);
        if (!constant.matches() || !CONSTANT_NAME.matcher(constant.group(2)).matches()) return null;
        String value = constant.group(4);
        if (value.equals("true") || value.equals("false")) return new Option(constant.group(2), true, value, List.of("true", "false"));
        var values = choices(constant.group(6), value);
        return values == null ? null : new Option(constant.group(2), false, value, values);
    }
    private static List<String> choices(String comment, String initial) {
        if (comment == null) return null;
        var list = CHOICES.matcher(comment);
        if (!list.find() || list.group(1).isBlank()) return null;
        var values = new LinkedHashSet<>(List.of(list.group(1).strip().split("\\s+")));
        if (!values.contains(initial)) { var all = new LinkedHashSet<String>(); all.add(initial); all.addAll(values); values = all; }
        return List.copyOf(values);
    }
}
