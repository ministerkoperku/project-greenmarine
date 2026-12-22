package com.koper.greenmarine.probe;

import com.google.gson.*;
import com.koper.greenmarine.GreenMarine;
import com.koper.greenmarine.api.pack.*;
import com.koper.greenmarine.client.*;
import com.koper.greenmarine.client.world.WorldPrograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Captures live visual screenshots and real GPU/FPS metrics for a converted Iris pack (OFF + HARDWARE RT). */
final class ImportedVisualProbe {
    private static ShaderSettings saved;
    private static String packId;
    private static int stage, ticks;
    private static long windowFramesStart;
    private static long windowNanosStart;
    private static final AtomicBoolean CAPTURED = new AtomicBoolean();
    private static final JsonObject REPORT = new JsonObject();
    private static boolean done;

    static void tick(Minecraft client, Path output) {
        if (done) return;
        try {
            if (stage == 0) {
                saved = ShaderRuntime.settings();
                var pack = ResourcePacks.CATALOG.packs().stream()
                    .filter(p -> p.definition().id().startsWith("iris_imported:native_"))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Converted Iris pack not found"));
                packId = pack.definition().id();
                client.options.enableVsync().set(false);
                client.options.framerateLimit().set(260);
                client.getWindow().setWindowed(1280, 720);
                ShaderRuntime.apply(new ShaderSettings(packId, Quality.HIGH, RayMode.OFF, true));
                if (!GreenMarineClient.enabled()) GreenMarineClient.toggleEffect();
                REPORT.addProperty("pack", packId);
                REPORT.addProperty("passes", pack.definition().passes().size());
                REPORT.addProperty("programs", pack.definition().programs().size());
                stage = 1;
                ticks = 0;
                return;
            }
            if (ShaderRuntime.status().state() == PackStatus.State.FAILED) {
                throw new IllegalStateException("Pack failed: " + ShaderRuntime.status().detail());
            }
            if (PackRenderer.failed()) {
                throw new IllegalStateException("PackRenderer failed");
            }
            ticks++;
            switch (stage) {
                case 1 -> {
                    // Warm up chunks and GPU pipelines.
                    if (ticks == 40) {
                        windowFramesStart = PackRenderer.sceneFrames();
                        windowNanosStart = System.nanoTime();
                    }
                    if (ticks >= 100 && PackRenderer.sceneFrames() > windowFramesStart + 10) {
                        recordMetrics("rayOff", client);
                        CAPTURED.set(false);
                        capture(client, output, "eclipse-off.png");
                        stage = 2;
                    }
                }
                case 2 -> {
                    if (!CAPTURED.get()) return;
                    ShaderRuntime.apply(new ShaderSettings(packId, Quality.HIGH, RayMode.HARDWARE, true));
                    ticks = 0;
                    stage = 3;
                }
                case 3 -> {
                    if (ticks == 20) {
                        windowFramesStart = PackRenderer.sceneFrames();
                        windowNanosStart = System.nanoTime();
                    }
                    if (ticks >= 80 && PackRenderer.sceneFrames() > windowFramesStart + 10) {
                        recordMetrics("rayHardware", client);
                        CAPTURED.set(false);
                        capture(client, output, "eclipse-rt.png");
                        stage = 4;
                    }
                }
                case 4 -> {
                    if (!CAPTURED.get()) return;
                    // Set midday (time=4000) to verify clean sun shadows, water reflections, and daytime albedo.
                    var server = client.getSingleplayerServer();
                    if (server != null) server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set 4000"));
                    ticks = 0;
                    stage = 5;
                }
                case 5 -> {
                    if (ticks >= 40) {
                        CAPTURED.set(false);
                        capture(client, output, "eclipse-noon.png");
                        stage = 6;
                    }
                }
                case 6 -> {
                    if (!CAPTURED.get()) return;
                    REPORT.addProperty("status", "complete");
                    finish(client, output);
                }
            }
        } catch (Throwable failure) {
            GreenMarine.LOGGER.error("ImportedVisualProbe failed", failure);
            REPORT.addProperty("status", "failed");
            REPORT.addProperty("error", failure.toString());
            finish(client, output);
        }
    }

    private static void recordMetrics(String key, Minecraft client) {
        long frames = PackRenderer.sceneFrames() - windowFramesStart;
        double seconds = Math.max(1e-6, (System.nanoTime() - windowNanosStart) / 1e9);
        var section = new JsonObject();
        section.addProperty("measuredFps", Math.round((frames / seconds) * 10.0) / 10.0);
        section.addProperty("clientFps", client.getFps());
        section.addProperty("framesMeasured", frames);
        section.addProperty("secondsMeasured", Math.round(seconds * 100.0) / 100.0);
        section.addProperty("worldDraws", WorldPrograms.draws());
        section.addProperty("worldVariants", WorldPrograms.variants());
        section.addProperty("capturedSections", com.koper.greenmarine.client.terrain.TerrainMesher.capturedSections());
        section.addProperty("rejectedSections", com.koper.greenmarine.client.terrain.TerrainMesher.rejectedSections());
        section.addProperty("boundTerrainDraws", com.koper.greenmarine.client.terrain.TerrainDrawBindings.boundDraws());
        section.addProperty("unavailableTerrainDraws", com.koper.greenmarine.client.terrain.TerrainDrawBindings.unavailableDraws());
        section.addProperty("rayEffective", ShaderRuntime.rays().effective().name());
        section.addProperty("rayReason", ShaderRuntime.rays().reason());
        section.addProperty("rayReady", com.koper.greenmarine.client.rt.RayWorld.ready());
        section.addProperty("rayTriangles", com.koper.greenmarine.client.rt.RayWorld.triangles());
        section.addProperty("rayFrames", com.koper.greenmarine.client.rt.RayWorld.frames());
        var gson = new Gson();
        section.add("sceneGpu", gson.toJsonTree(PackRenderer.gpuTiming()));
        section.add("sceneCpu", gson.toJsonTree(PackRenderer.cpuTiming()));
        section.add("worldGpu", gson.toJsonTree(WorldPrograms.mainGpu()));
        REPORT.add(key, section);
    }

    private static void capture(Minecraft client, Path output, String name) {
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(output.resolve(name));
                GreenMarine.LOGGER.info("ImportedVisualProbe screenshot saved: {}", name);
            } catch (Exception error) {
                GreenMarine.LOGGER.error("ImportedVisualProbe screenshot failed", error);
                REPORT.addProperty("screenshotError_" + name, error.toString());
            } finally {
                CAPTURED.set(true);
            }
        });
    }

    private static void finish(Minecraft client, Path output) {
        done = true;
        try {
            Files.writeString(output.resolve("imported-visual-result.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(REPORT) + "\n");
        } catch (Exception error) {
            GreenMarine.LOGGER.error("Failed to save ImportedVisualProbe report", error);
        }
        if (saved != null) ShaderRuntime.apply(saved);
        client.stop();
    }
}
