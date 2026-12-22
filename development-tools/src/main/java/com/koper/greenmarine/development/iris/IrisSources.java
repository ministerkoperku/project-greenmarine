package com.koper.greenmarine.development.iris;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.ZipFile;

/** Text files of an Iris pack keyed by path below {@code shaders/}. Binary assets are listed but not loaded. */
public final class IrisSources {
    private static final int MAX_FILES = 8192, MAX_TEXT = 4 * 1024 * 1024, MAX_BINARY = 32 * 1024 * 1024;
    private static final Set<String> TEXT = Set.of("glsl", "fsh", "vsh", "csh", "gsh", "tcs", "tes", "properties", "json", "txt", "lang");
    private final Map<String, String> text;
    private final Map<String, Long> binary;
    private final Map<String, byte[]> binaryData;

    private IrisSources(Map<String, String> text, Map<String, Long> binary, Map<String, byte[]> binaryData) {
        this.text = text; this.binary = binary; this.binaryData = binaryData;
    }

    public static IrisSources load(Path pack) throws IOException {
        var text = new TreeMap<String, String>(); var binary = new TreeMap<String, Long>(); var binaryData = new TreeMap<String, byte[]>();
        if (Files.isDirectory(pack, LinkOption.NOFOLLOW_LINKS)) {
            Path root = Files.isDirectory(pack.resolve("shaders")) ? pack.resolve("shaders") : pack;
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (attrs.isSymbolicLink()) throw new IOException("Symbolic links are not accepted: " + file);
                    add(root.relativize(file).toString().replace('\\', '/'), attrs.size(), () -> Files.readAllBytes(file), text, binary, binaryData);
                    return FileVisitResult.CONTINUE;
                }
            });
        } else try (var zip = new ZipFile(pack.toFile())) {
            String prefix = zip.stream().map(e -> e.getName()).filter(n -> n.endsWith("shaders/shaders.properties") || n.endsWith("shaders/final.fsh") || n.contains("shaders/world0/"))
                .map(n -> n.substring(0, n.indexOf("shaders/") + 8)).findFirst().orElse("shaders/");
            for (var entry : Collections.list(zip.entries())) {
                if (entry.isDirectory() || !entry.getName().startsWith(prefix)) continue;
                String name = entry.getName().substring(prefix.length());
                if (name.contains("..") || name.startsWith("/")) throw new IOException("Unsafe ZIP entry: " + entry.getName());
                add(name, entry.getSize(), () -> { try (var in = zip.getInputStream(entry)) { return in.readNBytes(MAX_BINARY + 1); } }, text, binary, binaryData);
            }
        }
        if (text.keySet().stream().noneMatch(n -> n.endsWith(".fsh") || n.endsWith(".csh"))) throw new IOException("No Iris programs found in " + pack);
        return new IrisSources(Collections.unmodifiableMap(text), Collections.unmodifiableMap(binary), Collections.unmodifiableMap(binaryData));
    }
    private interface Bytes { byte[] read() throws IOException; }
    private static void add(String name, long size, Bytes bytes, Map<String, String> text, Map<String, Long> binary, Map<String, byte[]> binaryData) throws IOException {
        if (text.size() + binary.size() >= MAX_FILES) throw new IOException("Pack has more than " + MAX_FILES + " files");
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!TEXT.contains(extension)) {
            binary.put(name, size);
            if (extension.equals("png") && size >= 0 && size <= MAX_BINARY) {
                byte[] data = bytes.read();
                if (data.length <= MAX_BINARY) binaryData.put(name, data);
            }
            return;
        }
        byte[] data = bytes.read();
        if (data.length > MAX_TEXT) throw new IOException("Text file over 4 MiB: " + name);
        text.put(name, new String(data, StandardCharsets.UTF_8));
    }

    /** In-memory snapshot (importer); keys are pack-relative, the {@code shaders/} folder is located the same way as in ZIPs. */
    public static IrisSources of(Map<String, byte[]> files) throws IOException {
        String prefix = files.keySet().stream().filter(n -> n.endsWith("shaders/shaders.properties") || n.contains("shaders/world0/") || n.endsWith("shaders/final.fsh"))
            .map(n -> n.substring(0, n.indexOf("shaders/") + 8)).findFirst().orElse("shaders/");
        var text = new TreeMap<String, String>(); var binary = new TreeMap<String, Long>(); var binaryData = new TreeMap<String, byte[]>();
        for (var entry : files.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) continue;
            byte[] data = entry.getValue();
            add(entry.getKey().substring(prefix.length()), data.length, () -> data, text, binary, binaryData);
        }
        if (text.keySet().stream().noneMatch(n -> n.endsWith(".fsh") || n.endsWith(".csh"))) throw new IOException("No Iris programs found");
        return new IrisSources(Collections.unmodifiableMap(text), Collections.unmodifiableMap(binary), Collections.unmodifiableMap(binaryData));
    }

    public Optional<String> text(String path) { return Optional.ofNullable(text.get(path)); }
    public Set<String> textPaths() { return text.keySet(); }
    public Map<String, Long> binaries() { return binary; }
    public Optional<byte[]> binary(String path) { return Optional.ofNullable(binaryData.get(path)); }
}
