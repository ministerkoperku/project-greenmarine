package com.koper.scene;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import java.nio.file.*;
import java.util.Arrays;

/**
 * Replays identical scenes for A/B comparison. Depends on vanilla only, so the same code drives
 * the real Iris (with GreenMarine disabled) and GreenMarine running the converted pack.
 */
public final class SceneRunner {
    private static final Path OUTPUT = Path.of(System.getProperty("scene.output", "scene-output"));
    private static JsonObject script;
    private static JsonArray scenes;
    private static final JsonObject REPORT = new JsonObject();
    private static int index = -1, ticks, warmup, clicks;
    private static boolean measuring, done, ending, drying;
    private static volatile boolean captured;
    private static long last, started = System.nanoTime();
    private static final long[] TIMES = new long[1 << 20];
    private static int count;
    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory.getThreadMXBean();
    private static long cpuLast, cpuTotal;

    public static void frame() {
        long now = System.nanoTime();
        if (measuring && last != 0 && count < TIMES.length) TIMES[count++] = now - last;
        long wall = last == 0 ? 0 : now - last;
        last = now;
        long busy = CPU.getCurrentThreadCpuTime();
        if (measuring && wall > HITCH) hitch(wall, cpuLast == 0 ? 0 : busy - cpuLast);
        if (measuring) { if (cpuLast != 0) cpuTotal += busy - cpuLast; cpuLast = busy; }
        GpuMarks.frame(measuring);
    }

    private static final long HITCH = Long.getLong("scene.hitchMicros", 6000) * 1000;
    private static final java.util.List<java.lang.management.GarbageCollectorMXBean> COLLECTORS = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();
    private static long collected;

    /** Low render-thread CPU with collections means a GC pause; low CPU without them means waiting on the GPU or a lock. */
    private static void hitch(long wall, long busy) {
        long total = 0;
        for (var collector : COLLECTORS) total += collector.getCollectionCount();
        System.out.printf(java.util.Locale.ROOT, "HITCH %s frame %d at %s: %.1f ms, cpu %.1f ms, collections since last hitch %d%n",
            scenes.get(index).getAsJsonObject().get("name").getAsString(), count, java.time.LocalTime.now(), wall / 1e6, busy / 1e6, total - collected);
        collected = total;
    }

    public static void tick(Minecraft client) {
        if (done) return;
        try {
            step(client);
        } catch (Throwable failure) {
            failure.printStackTrace();
            REPORT.addProperty("error", failure.toString());
            finish(client);
        }
    }

    private static void step(Minecraft client) throws Exception {
        if (script == null) {
            script = JsonParser.parseString(Files.readString(Path.of(System.getProperty("scene.script")))).getAsJsonObject();
            scenes = script.getAsJsonArray("scenes");
            Files.createDirectories(OUTPUT);
        }
        if ((System.nanoTime() - started) / 1_000_000_000L > script.get("timeout").getAsLong()) throw new IllegalStateException("Scene run timed out");
        client.options.pauseOnLostFocus = false;
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        boolean menu = index >= 0 && scenes.get(index).getAsJsonObject().has("click");
        if (client.gui.screen() != null && !menu) client.gui.setScreen(null);
        client.player.input = new net.minecraft.client.player.ClientInput();
        if (index < 0) {
            if (warmup++ == 0) {
                client.options.enableVsync().set(false);
                client.options.framerateLimit().set(260);
                client.getWindow().setWindowed(script.get("width").getAsInt(), script.get("height").getAsInt());
                script.getAsJsonArray("setup").forEach(c -> command(client, c.getAsString()));
            }
            if (warmup > 40) begin(client, 0);
            return;
        }
        if (ending) { if (!clearing(client)) finish(client); return; }
        var scene = scenes.get(index).getAsJsonObject();
        ticks++;
        hold(client, scene);
        if (menu && !menu(client, scene.getAsJsonArray("click"))) return;
        int settle = scene.has("settle") ? scene.get("settle").getAsInt() : 160;
        int measure = scene.has("measure") ? scene.get("measure").getAsInt() : 100;
        if (ticks == settle) { captured = false; capture(client, scene.get("name").getAsString());
            UniformDump.write(OUTPUT.resolve(scene.get("name").getAsString() + ".uniforms.json"), net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")); }
        if (ticks <= settle) return;
        if (!captured) { ticks = settle; return; }
        // The readback stall must not land in the measured window.
        if (ticks == settle + 10) { count = 0; last = 0; cpuLast = cpuTotal = 0; measuring = true; }
        if (ticks == settle + 10 + measure) {
            measuring = false;
            record(scene.get("name").getAsString(), client);
            if (index + 1 < scenes.size()) begin(client, index + 1);
            else ending = true;
        }
    }

    private static void begin(Minecraft client, int next) {
        index = next;
        ticks = clicks = 0;
        client.gui.setScreen(null);
        var scene = scenes.get(next).getAsJsonObject();
        if (scene.has("packs")) scene.getAsJsonArray("packs").forEach(id -> select(id.getAsString()));
        if (scene.has("commands")) scene.getAsJsonArray("commands").forEach(c -> command(client, c.getAsString()));
        var p = scene.getAsJsonArray("pos");
        command(client, "tp @a " + p.get(0) + " " + p.get(1) + " " + p.get(2) + " " + p.get(3) + " " + p.get(4));
        hud(client, !scene.has("gui") || !scene.get("gui").getAsBoolean());
        restartClock();
    }

    /** Drives the shader menu by button text, one press every few ticks; "back:" presses with the right button. */
    private static boolean menu(Minecraft client, JsonArray labels) throws ReflectiveOperationException {
        if (clicks == 0 && client.gui.screen() == null) {
            client.gui.setScreen((net.minecraft.client.gui.screens.Screen)Class.forName("com.koper.greenmarine.client.ShaderScreen").getConstructor().newInstance());
            ticks = 0;
        }
        if (clicks < labels.size()) {
            if (ticks < 5) return false;
            ticks = 0;
            String label = labels.get(clicks++).getAsString();
            boolean back = label.startsWith("back:");
            String wanted = back ? label.substring(5) : label;
            var target = client.gui.screen().children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.AbstractWidget widget
                && widget.active && widget.getMessage().getString().contains(wanted)).map(child -> (net.minecraft.client.gui.components.AbstractWidget)child).findFirst()
                .orElseThrow(() -> new IllegalStateException("No button: " + wanted));
            System.out.println("SCENE click " + target.getMessage().getString());
            var info = new net.minecraft.client.input.MouseButtonInfo(back ? 3 : 1, 0);
            var event = new net.minecraft.client.input.MouseButtonEvent(target.getX() + 5, target.getY() + 5, info);
            client.gui.screen().mouseClicked(event, false); client.gui.screen().mouseReleased(event);
            return false;
        }
        if ((boolean)Class.forName("com.koper.greenmarine.development.IrisPackSettings").getMethod("busy").invoke(null)) { ticks = 0; return false; }
        return true;
    }

    /** Switches the GreenMarine pack the way the settings screen does; several ids in a row apply one after another. */
    private static void select(String id) {
        try {
            var runtime = Class.forName("com.koper.greenmarine.client.ShaderRuntime");
            var settings = runtime.getMethod("settings").invoke(null);
            var parts = settings.getClass().getRecordComponents();
            var types = new Class<?>[parts.length];
            var values = new Object[parts.length];
            for (int i = 0; i < parts.length; i++) {
                types[i] = parts[i].getType();
                values[i] = parts[i].getName().equals("pack") ? id : parts[i].getAccessor().invoke(settings);
            }
            var changed = settings.getClass().getDeclaredConstructor(types).newInstance(values);
            runtime.getMethod("apply", settings.getClass()).invoke(null, changed);
            runtime.getMethod("tick", Minecraft.class).invoke(null, Minecraft.getInstance());
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    /** Animation time counts from the scene's start in both renderers, so waves and leaves are captured in the same phase. */
    private static void restartClock() {
        try {
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")) {
                var timer = Class.forName("net.irisshaders.iris.uniforms.SystemTimeUniforms").getField("TIMER").get(null);
                timer.getClass().getMethod("reset").invoke(timer);
            } else {
                var inputs = Class.forName("com.koper.greenmarine.client.PackRenderer").getDeclaredField("HOST_INPUTS");
                inputs.setAccessible(true);
                var counter = inputs.getType().getDeclaredField("frameTimeCounter");
                counter.setAccessible(true);
                counter.setFloat(inputs.get(null), 0);
            }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    /** Pins the exact view so both renderers see the same camera even after interpolation. */
    private static void hold(Minecraft client, JsonObject scene) {
        if (ticks < 20) return;
        var p = scene.getAsJsonArray("pos");
        float spin = scene.has("spin") && measuring ? scene.get("spin").getAsFloat() * (ticks % 1000) : 0;
        var player = client.player;
        player.setDeltaMovement(0, 0, 0);
        player.setYRot(p.get(3).getAsFloat() + spin);
        player.setXRot(p.get(4).getAsFloat());
        player.setYHeadRot(player.getYRot());
    }

    private static void hud(Minecraft client, boolean hidden) {
        try {
            var field = client.gui.hud.getClass().getDeclaredField("isHidden");
            field.setAccessible(true);
            field.setBoolean(client.gui.hud, hidden);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private static void command(Minecraft client, String text) {
        var server = client.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), text));
    }

    private static void capture(Minecraft client, String name) {
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(OUTPUT.resolve(name + ".png"));
            } catch (Exception error) {
                error.printStackTrace();
            } finally {
                captured = true;
            }
        });
    }

    private static void record(String name, Minecraft client) {
        long[] times = Arrays.copyOf(TIMES, count);
        Arrays.sort(times);
        var out = new JsonObject();
        if (count > 0) {
            double total = Arrays.stream(times).sum() / 1e9;
            out.addProperty("frames", count);
            out.addProperty("fps", round(count / total));
            out.addProperty("cpuMs", round(cpuTotal / 1e6 / count));
            if (GpuMarks.ENABLED) out.add("gpu", GpuMarks.report());
            out.addProperty("low1", low(times, .01));
            out.addProperty("low01", low(times, .001));
            out.addProperty("medianMs", round(times[count / 2] / 1e6));
            out.addProperty("maxMs", round(times[count - 1] / 1e6));
        }
        out.addProperty("size", client.getWindow().getWidth() + "x" + client.getWindow().getHeight());
        REPORT.add(name, out);
        System.out.println("SCENE " + name + " " + out);
    }
    private static double low(long[] sorted, double fraction) {
        int n = Math.max(1, (int)(sorted.length * fraction));
        long sum = 0;
        for (int i = 0; i < n; i++) sum += sorted[sorted.length - 1 - i];
        return round(1e9 * n / sum);
    }
    private static double round(double value) { return Math.round(value * 100) / 100.0; }

    /** The world is saved on exit, and a run that starts in fading rain would not match one that starts dry. */
    private static boolean clearing(Minecraft client) {
        if (client.level == null || client.level.getRainLevel(1) == 0) return false;
        if (!drying) { drying = true; command(client, "weather clear"); }
        return true;
    }
    private static void finish(Minecraft client) {
        done = true;
        try {
            Files.writeString(OUTPUT.resolve("scenes.json"), new GsonBuilder().setPrettyPrinting().create().toJson(REPORT) + "\n");
        } catch (Exception error) {
            error.printStackTrace();
        }
        client.stop();
    }
}
