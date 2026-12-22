package com.koper.greenmarine.development;

import com.google.gson.JsonParser;
import com.koper.greenmarine.client.*;
import com.koper.greenmarine.development.iris.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Option choices of an imported pack. Applying converts its preserved originals again in the background and swaps the project. */
public final class IrisPackSettings {
    public record Project(Path folder, IrisOptions options, Map<String, String> applied) {}
    private static final String CHOICES = "conversion/options.txt";
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("greenmarine-development");
    private static volatile Path converting;
    private static volatile String status = "";
    private static long started;
    private IrisPackSettings() {}

    static Path workspace() { return DevelopmentClient.gameRoot().resolve("shaderpacks/.greenmarine-work"); }
    public static boolean busy() { return converting != null; }
    public static String status() { return busy() ? status + " " + (System.nanoTime() - started) / 1_000_000_000L + " s" : status; }

    static Screen screen(Screen parent, String pack) {
        try { var project = find(pack); return project == null ? null : new IrisOptionsScreen(parent, project); }
        catch (IOException | RuntimeException error) { status = "Pack options unavailable: " + error.getMessage(); return null; }
    }
    /** The project folder that produced a pack id, or null when it is not an imported Iris pack. */
    public static Project find(String pack) throws IOException {
        Path root = DevelopmentClient.gameRoot().resolve("shaderpacks/greenmarine");
        if (!Files.isDirectory(root)) return null;
        try (var folders = Files.list(root)) {
            for (Path folder : folders.sorted().toList())
                if (Files.isDirectory(folder.resolve("iris-source/shaders")) && pack.equals(id(folder))) {
                    var options = IrisOptions.read(IrisSources.load(folder.resolve("iris-source")));
                    var saved = folder.resolve(CHOICES);
                    var applied = Files.exists(saved) ? options.choose(Files.readAllLines(saved).stream().filter(line -> !line.isBlank()).toList()) : Map.<String, String>of();
                    return new Project(folder, options, applied);
                }
        }
        return null;
    }
    private static String id(Path folder) throws IOException {
        Path manifest = folder.resolve("assets/iris_imported/greenmarine/packs/native.json");
        return Files.exists(manifest) ? JsonParser.parseString(Files.readString(manifest)).getAsJsonObject().get("id").getAsString() : null;
    }

    public static void apply(Project project, Map<String, String> chosen) {
        if (busy()) return;
        converting = project.folder(); started = System.nanoTime(); status = "Rebuilding shaders...";
        var choices = chosen.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList();
        String name = project.folder().getFileName().toString();
        CompletableFuture.supplyAsync(() -> {
            Path output = workspace().resolve("next-" + UUID.randomUUID());
            try {
                String previous = id(project.folder());
                var report = IrisImporter.convert(project.folder().resolve("iris-source"), output, choices);
                if (id(output) == null) {
                    var blockers = String.join("\n", report.diagnostics()).lines().filter(line -> line.startsWith("- world")).toList();
                    blockers.forEach(line -> LOGGER.warn("Pack options {} do not convert: {}", choices, line));
                    throw new IOException(blockers.isEmpty() ? "these options do not convert" : blockers.getFirst().substring(2));
                }
                // Projects are editable, so the replaced one is kept until the next change instead of being deleted.
                Path backup = workspace().resolve("previous-" + name);
                IrisImporter.deleteTree(backup); Files.move(project.folder(), backup);
                try { Files.move(output, project.folder()); }
                catch (IOException failed) { Files.move(backup, project.folder()); throw failed; }
                return new String[]{previous, id(project.folder())};
            } catch (IOException error) {
                try { IrisImporter.deleteTree(output); } catch (IOException kept) { error.addSuppressed(kept); }
                throw new java.util.concurrent.CompletionException(error);
            }
        }).whenComplete((ids, error) -> Minecraft.getInstance().execute(() -> {
            long seconds = (System.nanoTime() - started) / 1_000_000_000L; converting = null;
            if (error != null) { status = "Not applied: " + (error.getCause() == null ? error : error.getCause()).getMessage(); return; }
            var client = Minecraft.getInstance(); var settings = ShaderRuntime.settings();
            ResourcePacks.reload(client.getResourceManager());
            if (settings.pack().equals(ids[0]) && !ids[0].equals(ids[1]))
                ShaderRuntime.apply(new ShaderSettings(ids[1], settings.quality(), settings.rays(), settings.profiling(), settings.parameters()));
            status = "Applied in " + seconds + " s";
        }));
    }
}
