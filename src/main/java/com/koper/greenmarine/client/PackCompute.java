package com.koper.greenmarine.client;

import com.koper.greenmarine.api.pack.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.backend.vulkan.*;
import org.joml.Vector4f;
import java.util.*;

/**
 * Pack-level compute: persistent pack images/buffers plus compute passes bound purely by name.
 * A compute shader just declares what it wants ({@code uniform MarineFrame}, {@code buffer SunData},
 * {@code image2D Sky}, {@code sampler2D SceneSampler}) and the matching resource is bound.
 */
public final class PackCompute {
    private record Image(PackResources.Image spec, GpuTexture texture, GpuTextureView view) {}
    private record CustomTexture(PackResources.Texture spec, GpuTexture texture, GpuTextureView view) {}
    private static final Map<String, Image> IMAGES = new LinkedHashMap<>();
    private static final Map<String, CustomTexture> TEXTURES = new LinkedHashMap<>();
    private static final Map<String, GpuBuffer> BUFFERS = new LinkedHashMap<>();
    private static final Map<String, ComputeBackend.Pipeline> PIPELINES = new HashMap<>();
    private static final Map<String,Map<String,UniformAbi.Block>> UNIFORM_ABI=new HashMap<>();
    private static final Map<PackPass,PackCatalog.LoadedPack> VALIDATED=new IdentityHashMap<>();
    private static final Map<String,GpuBufferSlice> BUFFER_SLICES=new LinkedHashMap<>();
    private static PackResources declared;
    private static int width, height;
    private static long dispatches;
    private static final Set<String> newlyCleared=new HashSet<>();
    private static boolean frameBegun;
    private static long clearEpoch;
    private PackCompute() {}

    static GpuFormat format(PackResources.Format format) {
        return switch (format) {
            case RGBA8 -> GpuFormat.RGBA8_UNORM; case RGBA16 -> GpuFormat.RGBA16_UNORM; case RGBA16F -> GpuFormat.RGBA16_FLOAT; case RGBA32F -> GpuFormat.RGBA32_FLOAT;
            case R8 -> GpuFormat.R8_UNORM; case RG8 -> GpuFormat.RG8_UNORM; case R16 -> GpuFormat.R16_UNORM; case RG16 -> GpuFormat.RG16_UNORM;
            case R32F -> GpuFormat.R32_FLOAT; case RG32F -> GpuFormat.RG32_FLOAT; case R16F -> GpuFormat.R16_FLOAT; case RG16F -> GpuFormat.RG16_FLOAT;
            case R8UI -> GpuFormat.R8_UINT; case R16UI -> GpuFormat.R16_UINT; case R32UI -> GpuFormat.R32_UINT; case RG32UI -> GpuFormat.RG32_UINT; case RGBA32UI -> GpuFormat.RGBA32_UINT;
            case R11G11B10F -> GpuFormat.RG11B10_FLOAT; case RGB10_A2 -> GpuFormat.RGB10A2_UNORM;
        };
    }
    private static boolean integer(PackResources.Format format) {
        return format == PackResources.Format.R8UI || format == PackResources.Format.R16UI || format == PackResources.Format.R32UI || format == PackResources.Format.RG32UI || format == PackResources.Format.RGBA32UI;
    }

    /** Allocates/clears declared resources; scaled images follow the scene size. */
    static void prepare(PackResources resources, CommandEncoder encoder, int sceneWidth, int sceneHeight) {
        if (resources.images().isEmpty() && resources.buffers().isEmpty()) {
            if (declared != null) closeResources();
            width=sceneWidth;height=sceneHeight;return;
        }
        boolean resized = width != sceneWidth || height != sceneHeight;
        if (declared == resources && !resized) return;
        var vk = ComputeBackend.vulkan(RenderSystem.getDevice());
        if (vk == null) throw new IllegalStateException("Pack resources require the Vulkan compute path");
        if (declared != resources) closeResources();
        declared = resources; width = sceneWidth; height = sceneHeight;
        var device = RenderSystem.getDevice();
        for (var entry : resources.images().entrySet()) {
            var spec = entry.getValue(); var existing = IMAGES.get(entry.getKey());
            int w = spec.width(sceneWidth), h = spec.height(sceneHeight);
            if (existing != null && existing.texture().getWidth(0) == w && existing.texture().getHeight(0) == h) continue;
            if (existing != null) { existing.view().close(); existing.texture().close(); }
            var format = format(spec.format());
            if (!ComputeBackend.storageFormat(vk, format)) throw new IllegalArgumentException("Image " + entry.getKey() + ": " + spec.format() + " is not a storage format on this device");
            var texture = spec.dimensions() == 1 ? HostImages.createLine(device, "GreenMarine pack line " + entry.getKey(), format, w)
                : spec.volume() ? HostImages.create(device, "GreenMarine pack volume " + entry.getKey(),
                new com.koper.greenmarine.api.render.VolumeSpec(format, w, h, spec.depth()))
                : HostStorage.create(() -> device.createTexture("GreenMarine pack image " + entry.getKey(),
                    GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_RENDER_ATTACHMENT, format, w, h, 1, 1));
            ComputeBackend.storage(texture);
            IMAGES.put(entry.getKey(), new Image(spec, texture, device.createTextureView(texture)));
            if (spec.dimensions() != 2) HostImages.clear(encoder, texture);
            else encoder.clearColorTexture(texture, new Vector4f());
            newlyCleared.add(entry.getKey());
        }
        for (var entry : resources.buffers().entrySet()) {
            if (BUFFERS.containsKey(entry.getKey())) continue;
            int size = entry.getValue().size();
            var buffer = HostStorage.create(() -> device.createBuffer(() -> "GreenMarine pack buffer " + entry.getKey(),
                GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC, size));
            ComputeBackend.storage(buffer); BUFFERS.put(entry.getKey(), buffer);BUFFER_SLICES.put(entry.getKey(), buffer.slice());
            var zero = org.lwjgl.system.MemoryUtil.memCalloc(size);
            try { encoder.writeToBuffer(buffer.slice(), zero); } finally { org.lwjgl.system.MemoryUtil.memFree(zero); }
        }
    }

    /** Before SETUP/BEGIN, once per renderer frame; allocation already initialized new images. */
    static void beginFrame(CommandEncoder encoder,long epoch) {
        if(frameBegun && clearEpoch==epoch)return;
        for(var entry:IMAGES.entrySet())if(entry.getValue().spec().clearEachFrame() && !newlyCleared.contains(entry.getKey())) {
            var image=entry.getValue();
            if(image.spec().dimensions()!=2)HostImages.clear(encoder,image.texture());
            else encoder.clearColorTexture(image.texture(),new Vector4f());
        }
        newlyCleared.clear();clearEpoch=epoch;frameBegun=true;
    }

    static void prepareTextures(PackCatalog.LoadedPack pack, CommandEncoder encoder) {
        var resources = pack.definition().resources();
        if (resources.textures().isEmpty()) {
            if (!TEXTURES.isEmpty()) { TEXTURES.values().forEach(t -> { t.view().close(); t.texture().close(); }); TEXTURES.clear(); }
            return;
        }
        var device = RenderSystem.getDevice();
        var pending = new ArrayList<Map.Entry<String, PackResources.Texture>>();
        for (var entry : resources.textures().entrySet()) {
            var existing = TEXTURES.get(entry.getKey());
            if (existing != null && existing.spec().equals(entry.getValue())) continue;
            if (existing != null) { existing.view().close(); existing.texture().close(); TEXTURES.remove(entry.getKey()); }
            pending.add(entry);
        }
        if (!pending.isEmpty()) {
            // Decode large custom PNG textures in parallel off the render thread before GPU upload.
            var decodedMap = new java.util.concurrent.ConcurrentHashMap<String, com.mojang.blaze3d.platform.NativeImage>();
            try {
                pending.parallelStream().forEach(entry -> {
                    byte[] png = pack.textures().get(entry.getKey());
                    if (png == null || png.length == 0) throw new IllegalArgumentException("Missing custom texture bytes: " + entry.getKey());
                    try {
                        decodedMap.put(entry.getKey(), com.mojang.blaze3d.platform.NativeImage.read(new java.io.ByteArrayInputStream(png)));
                    } catch (java.io.IOException error) {
                        throw new IllegalArgumentException("Unable to decode custom texture " + entry.getKey() + ": " + error.getMessage(), error);
                    }
                });
                for (var entry : pending) {
                    try (var decoded = decodedMap.remove(entry.getKey())) {
                        var texture = device.createTexture("GreenMarine pack texture " + entry.getKey(),
                            GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM,
                            decoded.getWidth(), decoded.getHeight(), 1, 1);
                        encoder.writeToTexture(texture, decoded);
                        TEXTURES.put(entry.getKey(), new CustomTexture(entry.getValue(), texture, device.createTextureView(texture)));
                    }
                }
            } finally {
                decodedMap.values().forEach(com.mojang.blaze3d.platform.NativeImage::close);
            }
        }
        TEXTURES.entrySet().removeIf(e -> {
            if (resources.textures().containsKey(e.getKey())) return false;
            e.getValue().view().close(); e.getValue().texture().close(); return true;
        });
    }
    public static GpuTextureView texture(String name) { var tex = TEXTURES.get(name); return tex == null ? null : tex.view(); }
    public static PackResources.Texture textureSpec(String name) { var tex = TEXTURES.get(name); return tex == null ? null : tex.spec(); }

    public static GpuBuffer buffer(String name) { return BUFFERS.get(name); }
    public static GpuTextureView image(String name) { var image = IMAGES.get(name); return image == null ? null : image.view(); }
    static boolean integerImage(String name) { var image = IMAGES.get(name); return image != null && integer(image.spec().format()); }

    /** Builtins hold the same samplers as a scene pass at this point of the chain. */
    static void dispatch(CommandEncoder encoder, PackCatalog.LoadedPack pack, PackPass pass, GpuBufferSlice frame,
                         Map<String, GpuTextureView> builtins, Map<String, GpuTextureView> inputs) {
        dispatch(encoder,pack,pass,frame,builtins,inputs,Map.of());
    }
    static void dispatch(CommandEncoder encoder, PackCatalog.LoadedPack pack, PackPass pass, GpuBufferSlice frame,
                         Map<String, GpuTextureView> builtins, Map<String, GpuTextureView> inputs,Map<String,GpuBufferSlice> uniformBindings) {
        var vk = ComputeBackend.vulkan(RenderSystem.getDevice());
        var pipeline = PIPELINES.computeIfAbsent(pass.fragment(), id -> {
            String source = pack.sources().get("compute|" + id);
            if (source == null) throw new IllegalArgumentException("Missing compute source: " + id);
            var expanded = ComputeBackend.expand(source, include -> pack.sources().get("include|" + include));
            byte[] spirv = ComputeBackend.compile(id, expanded);
            var created = ComputeBackend.create(vk, spirv, ComputeBackend.reflect(spirv));
            try {UNIFORM_ABI.put(id,UniformAbi.reflect(java.nio.ByteBuffer.wrap(spirv)));}
            catch(RuntimeException|LinkageError failure) {created.release(vk);throw failure;}
            com.koper.greenmarine.GreenMarine.LOGGER.info("Compiled pack compute {}: bindings={}, local={}x{}x{}", id,
                created.reflection().slots(), created.reflection().localX(), created.reflection().localY(), created.reflection().localZ());
            return created;
        });
        // The ABI depends only on the pass and its pack; both keep their identity until a reload.
        if(VALIDATED.get(pass)!=pack) {
            var uniformDefinitions=new LinkedHashMap<String,PackUniformBlock>();
            pass.uniforms().forEach((binding,resource)->uniformDefinitions.put(binding,pack.definition().resources().uniforms().get(resource)));
            UniformAbi.validate(UNIFORM_ABI.get(pass.fragment()),uniformDefinitions);VALIDATED.put(pass,pack);
        }
        var reflection = pipeline.reflection();
        var bound = new ArrayList<ComputeBackend.Bound>(); var written = new HashSet<String>(); var sampled = new HashSet<String>();
        for (var slot : reflection.slots()) {
            String name = slot.name();
            bound.add(switch (slot.kind()) {
                case UNIFORM_BUFFER -> {
                    var data=name.equals("MarineFrame")?frame:uniformBindings.get(name);
                    if(data==null)throw new IllegalArgumentException(pass.name()+": uniform block "+name+" is not bound to a declared pack uniform resource");
                    yield new ComputeBackend.BufferRange(((VulkanGpuBuffer) data.buffer()).vkBuffer(), data.offset(), data.length());
                }
                case STORAGE_BUFFER -> {
                    var buffer = BUFFERS.get(name);
                    if (buffer == null) throw new IllegalArgumentException(pass.name() + ": buffer block " + name + " is not a declared pack buffer");
                    yield new ComputeBackend.BufferRange(((VulkanGpuBuffer) buffer).vkBuffer(), 0, buffer.size());
                }
                case STORAGE_IMAGE -> {
                    var image = IMAGES.get(name);
                    if (image == null) throw new IllegalArgumentException(pass.name() + ": image " + name + " is not a declared pack image");
                    HostImages.requireDimensions(name, slot.dimensions(), image.texture());
                    written.add(name);
                    yield new ComputeBackend.StorageImage(((VulkanGpuTextureView) image.view()).vkImageView());
                }
                case SAMPLED_TEXTURE -> {
                    var view = inputs.containsKey(name) ? inputs.get(name) : builtins.containsKey(name) ? builtins.get(name) : image(name);
                    if (view == null) view = texture(name);
                    if (view == null) throw new IllegalArgumentException(pass.name() + ": sampler " + name + " is not a builtin, input or pack image");
                    HostImages.requireDimensions(name, slot.dimensions(), view.texture());
                    if (!inputs.containsKey(name) && !builtins.containsKey(name) && texture(name) == null) sampled.add(name);
                    boolean nearest = name.equals("DepthSampler") || integerImage(name)
                        || com.koper.greenmarine.api.pack.PackDepthSource.named(pass.inputs().get(name))!=null;
                    var texSpec = textureSpec(pass.inputs().getOrDefault(name, name));
                    if (texSpec != null) nearest = !texSpec.linear();
                    var filter = nearest ? FilterMode.NEAREST : FilterMode.LINEAR;
                    var sampler = (VulkanGpuSampler) (texSpec != null && texSpec.repeat()
                        ? RenderSystem.getSamplerCache().getRepeat(filter)
                        : RenderSystem.getSamplerCache().getClampToEdge(filter));
                    yield new ComputeBackend.SampledImage(((VulkanGpuTextureView) view).vkImageView(), sampler.vkSampler());
                }
            });
        }
        sampled.retainAll(written);
        if (!sampled.isEmpty()) throw new IllegalArgumentException(pass.name() + ": image both written and sampled in one dispatch: " + sampled);
        int[] groups = groups(pass.groups(), reflection);
        ComputeBackend.dispatch(encoder, pipeline, bound, groups[0], groups[1], groups[2]);
        dispatches++;
    }
    static int[] groups(String spec, ComputeBackend.Reflection reflection) {
        if (spec.equals("screen")) return new int[]{Math.ceilDiv(width, reflection.localX()), Math.ceilDiv(height, reflection.localY()), 1};
        if (spec.startsWith("image:")) {
            var image = IMAGES.get(spec.substring(6)).texture();
            return new int[]{Math.ceilDiv(image.getWidth(0), reflection.localX()), Math.ceilDiv(image.getHeight(0), reflection.localY()), Math.ceilDiv(HostImages.depth(image), reflection.localZ())};
        }
        var parts = spec.split(",");
        return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }
    /** Pack buffers/images for raster passes; names the shader doesn't declare are ignored by the host. */
    public static void bindRaster(com.mojang.renderpearl.api.commands.RenderPass pass) {
        if (declared == null) return;
        BUFFER_SLICES.forEach(pass::setUniform);
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        IMAGES.forEach((name, image) -> pass.setUniform(name, image.view(), sampler));
    }
    static void bindRaster(PassUniforms pass) {
        if (declared == null) return;
        BUFFER_SLICES.forEach(pass::setUniform);
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        IMAGES.forEach((name, image) -> pass.setUniform(name, image.view(), sampler));
    }
    public static long dispatches() { return dispatches; }

    /** Compiled pipelines stay: they depend on the pack, not on the window size that makes its resources start over. */
    static void closeResources() {
        IMAGES.values().forEach(image -> { image.view().close(); image.texture().close(); }); IMAGES.clear();
        TEXTURES.values().forEach(tex -> { tex.view().close(); tex.texture().close(); }); TEXTURES.clear();
        BUFFERS.values().forEach(GpuBuffer::close); BUFFERS.clear(); BUFFER_SLICES.clear();
        declared = null; width = height = 0;
        newlyCleared.clear();frameBegun=false;clearEpoch=0;
    }
    public static void close() {
        closeResources();
        var device = RenderSystem.tryGetDevice(); var vk = device == null ? null : ComputeBackend.vulkan(device);
        if (vk != null) PIPELINES.values().forEach(pipeline -> pipeline.release(vk));
        PIPELINES.clear(); dispatches = 0;
        UNIFORM_ABI.clear();VALIDATED.clear();
    }
}
