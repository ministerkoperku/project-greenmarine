package com.koper.greenmarine.api.pack;

import com.google.gson.JsonParser;
import com.koper.greenmarine.api.LightRegistry;
import com.koper.greenmarine.api.material.MaterialAddons;
import com.koper.greenmarine.script.PackScript;
import java.util.*;
import java.util.function.Function;

public final class PackCatalog {
    private static final int MAX_INCLUDES = 512;
    private static final java.util.regex.Pattern INCLUDE = java.util.regex.Pattern.compile("(?m)^\\s*#include\\s*[<\"]([^>\"]+)[>\"]");
    public record LoadedPack(ShaderPack definition, String script, Map<String, String> sources,Map<String,ShaderBinary> binaries,List<MaterialAddons.Source> materialAddons,Map<String,byte[]> textures) {
        public LoadedPack { sources = Map.copyOf(sources); binaries=Map.copyOf(binaries); materialAddons=List.copyOf(materialAddons); textures=Map.copyOf(textures); }
        public LoadedPack(ShaderPack definition,String script,Map<String,String> sources,Map<String,ShaderBinary> binaries,List<MaterialAddons.Source> materialAddons) { this(definition,script,sources,binaries,materialAddons,Map.of()); }
        public LoadedPack(ShaderPack definition,String script,Map<String,String> sources,Map<String,ShaderBinary> binaries) { this(definition,script,sources,binaries,List.of(),Map.of()); }
        public LoadedPack(ShaderPack definition,String script,Map<String,String> sources) { this(definition,script,sources,Map.of(),List.of(),Map.of()); }
    }
    private Map<String, LoadedPack> snapshot = Map.of();
    private final Map<String,LoadedPack> registered=new LinkedHashMap<>();
    private long generation;
    private String error = "";

    public synchronized boolean reload(Map<String, String> manifests, Function<String, String> resources) {
        return reload(manifests,resources,id->null);
    }
    public synchronized boolean reload(Map<String,String> manifests,Function<String,String> resources,Function<String,byte[]> binaryResources) {
        return reload(manifests.entrySet().stream().map(entry ->
            new PackSource(entry.getKey(), entry.getValue(), resources, binaryResources)).toList());
    }

    /** Atomically replaces resource packs; independent sources may reuse shader resource names. */
    public synchronized boolean reload(List<PackSource> manifests) {
        var staging = new LinkedHashMap<String, LoadedPack>();
        String origin = "catalog";
        try {
            if (manifests.size() > 64) throw new IllegalArgumentException("At most 64 shaderpacks are supported");
            for (var input : manifests) {
                origin = input.origin();
                String source = input.manifest();
                var cache = new HashMap<String, String>();
                Function<String, String> resources = id -> cache.computeIfAbsent(id, input.resources());
                var binaryResources = input.binaries();
                if (source.length() > 4 * 1024 * 1024) throw new IllegalArgumentException("Pack manifest exceeds 4 MiB");
                var pack = ShaderPack.parse(JsonParser.parseString(source).getAsJsonObject());
                var shaders = new LinkedHashMap<String, String>();
                var binaries=new LinkedHashMap<String,ShaderBinary>();
                for (var pass : pack.passes()) {
                    if (pass.stage() == PackPass.Stage.COMPUTE) {
                        shaders.put("compute|" + pass.fragment(), require(resources, computeResource(pass.fragment()), 262_144));
                        continue;
                    }
                    shaders.put(pass.fragment(), require(resources, shaderResource(pass.fragment()), 262_144));
                    if(pass.vertex()!=null)shaders.put("vertex|"+pass.vertex(),require(resources,shaderResource(pass.vertex()).replaceFirst("\\.fsh$",".vsh"),262_144));
                    if (pass.fallback() != null) shaders.put(pass.fallback(), require(resources, shaderResource(pass.fallback()), 262_144));
                    if(pass.spirv()!=null) {
                        var binary=new ShaderBinary(binaryResources.apply(pass.spirv()));
                        if(binaries.putIfAbsent(pass.fragment(),binary)!=null) throw new IllegalArgumentException("Duplicate SPIR-V fragment mapping");
                    }
                }
                var programs=new ArrayList<>(pack.programs());
                if(pack.shadow()!=null)programs.addAll(pack.shadow().programs());
                for(var program:programs) {
                    shaders.put(program.fragment(),require(resources,shaderResource(program.fragment()),262_144));
                    if(program.surface()!=null) shaders.put(program.surface(),require(resources,shaderResource(program.surface()),262_144));
                    if(program.vertex()!=null) shaders.put("vertex|"+program.vertex(),require(resources,
                        shaderResource(program.vertex()).replaceFirst("\\.fsh$",".vsh"),262_144));
                    program.stages().forEach((stage,id)->shaders.put(stageKey(stage,id),require(resources,stageResource(stage,id),262_144)));
                }
                // Declared root stages have their own schema limits; count only distinct includes here.
                var includes=new LinkedHashMap<String,String>();
                for(String shader:shaders.values()) loadIncludes(shader,includes,resources,new HashSet<>(),0);
                shaders.putAll(includes);
                String script = pack.script() == null ? "function update(frame) end" : require(resources, pack.script(), 65_536);
                try (var validation = new PackScript(pack, script, new LightRegistry())) { /* Validate compilation and initialization before publishing. */ }
                var customTextures=new LinkedHashMap<String,byte[]>();
                for(var entry:pack.resources().textures().entrySet()) {
                    byte[] data=binaryResources.apply(entry.getValue().resource());
                    if(data==null || data.length==0)throw new IllegalArgumentException("Missing custom texture resource: "+entry.getValue().resource());
                    if(data.length>32*1024*1024)throw new IllegalArgumentException("Custom texture exceeds 32 MiB: "+entry.getValue().resource());
                    customTextures.put(entry.getKey(),data);
                }
                if (staging.putIfAbsent(pack.id(), new LoadedPack(pack, script, shaders,binaries,materialAddons(input,pack,resources),customTextures)) != null) {
                    throw new IllegalArgumentException("Duplicate shaderpack: " + pack.id());
                }
            }
            snapshot = Collections.unmodifiableMap(staging); generation++; error = ""; return true;
        } catch (RuntimeException exception) {
            error = origin + ": " + exception.getMessage(); return false;
        }
    }

    private static List<MaterialAddons.Source> materialAddons(PackSource input,ShaderPack pack,Function<String,String> resources) {
        var addons=new ArrayList<MaterialAddons.Source>();
        for(String id:pack.materialAddons()) {
            String json;
            try {json=require(resources,id,65_536);}
            catch(RuntimeException error) {
                // Preserve an invalid isolated source for the material loader's diagnostics.
                addons.add(new MaterialAddons.Source(input.origin()+"!/"+id,"",key->{throw error;},pack.id()));
                continue;
            }
            var source=new MaterialAddons.Source(input.origin()+"!/"+id,json,key->{
                ShaderPack.requireId(key);
                byte[] bytes=input.binaries().apply(key);
                if(bytes!=null && bytes.length>262_144)throw new IllegalArgumentException("Material addon binary exceeds 256 KiB: "+key);
                return bytes;
            },pack.id());
            try {addons.add(MaterialAddons.snapshot(source));}
            catch(RuntimeException error) {
                addons.add(new MaterialAddons.Source(source.origin(),json,key->{throw error;},pack.id()));
            }
        }
        return List.copyOf(addons);
    }

    private static void loadIncludes(String text,Map<String,String> sources,Function<String,String> resources,Set<String> visiting,int depth) {
        if(depth>16) throw new IllegalArgumentException("Shader include limit exceeded");
        var matcher=INCLUDE.matcher(text);
        while(matcher.find()) {
            String id=matcher.group(1); ShaderPack.requireId(id);
            if(!visiting.add(id)) throw new IllegalArgumentException("Cyclic shader include: "+id);
            String key="include|"+id;
            if(!sources.containsKey(key)) {
                if(sources.size()>=MAX_INCLUDES) throw new IllegalArgumentException("Shader include limit exceeded");
                int colon=id.indexOf(':');
                String included=require(resources,id.substring(0,colon+1)+"shaders/include/"+id.substring(colon+1),262_144);
                sources.put(key,included); loadIncludes(included,sources,resources,visiting,depth+1);
            }
            visiting.remove(id);
        }
    }

    public synchronized AutoCloseable register(LoadedPack pack) {
        Objects.requireNonNull(pack);
        if(registered.containsKey(pack.definition().id()) || registered.size()>=64) throw new IllegalArgumentException("Duplicate registered pack or registration limit exceeded");
        for(var pass:pack.definition().passes()) {
            if(pass.stage()==PackPass.Stage.COMPUTE) { if(!pack.sources().containsKey("compute|"+pass.fragment())) throw new IllegalArgumentException("Registered pack compute source is missing"); continue; }
            if(!pack.sources().containsKey(pass.fragment()) || (pass.fallback()!=null && !pack.sources().containsKey(pass.fallback()))) throw new IllegalArgumentException("Registered pack shader source is missing");
            if(pass.vertex()!=null && !pack.sources().containsKey("vertex|"+pass.vertex()))throw new IllegalArgumentException("Registered scene vertex source is missing");
        }
        for(var program:pack.definition().programs()) {
            if(!pack.sources().containsKey(program.fragment())
            || (program.surface()!=null && !pack.sources().containsKey(program.surface()))
            || (program.vertex()!=null && !pack.sources().containsKey("vertex|"+program.vertex())))
            throw new IllegalArgumentException("Registered world program source is missing");
            program.stages().forEach((stage,id)->{
                if(!pack.sources().containsKey(stageKey(stage,id)))throw new IllegalArgumentException("Registered intermediate world source is missing: "+stage+" "+id);
            });
        }
        try(var validation=new PackScript(pack.definition(),pack.script(),new LightRegistry())) { /* Validate the owned script before registration. */ }
        registered.put(pack.definition().id(),pack); generation++;
        return () -> { synchronized(PackCatalog.this) { if(registered.remove(pack.definition().id(),pack)) generation++; } };
    }

    private static String require(Function<String,String> resources, String id, int max) {
        String text = resources.apply(id);
        if (text == null || text.length() > max) throw new IllegalArgumentException("Missing or excessive shaderpack resource: " + id);
        return text;
    }

    public static String shaderResource(String shader) {
        requireId(shader);
        int colon = shader.indexOf(':');
        return shader.substring(0, colon + 1) + "shaders/" + shader.substring(colon + 1) + ".fsh";
    }
    /** Compute programs use Iris' extension: {@code assets/<ns>/shaders/<path>.csh}. */
    public static String computeResource(String shader) { return shaderResource(shader).replaceFirst("\\.fsh$", ".csh"); }
    public static String stageKey(com.koper.greenmarine.api.render.GraphicsStage stage,String id) {
        if(!stage.intermediate())throw new IllegalArgumentException("Expected an intermediate world stage");
        return stage.name().toLowerCase(Locale.ROOT)+"|"+id;
    }
    public static String stageResource(com.koper.greenmarine.api.render.GraphicsStage stage,String id) {
        String extension=switch(stage){case GEOMETRY->".gsh";case TESS_CONTROL->".tcs";case TESS_EVALUATION->".tes";default->throw new IllegalArgumentException("Expected an intermediate world stage");};
        return shaderResource(id).replaceFirst("\\.fsh$",extension);
    }
    private static void requireId(String id) { ShaderPack.requireId(id); }
    public synchronized Optional<LoadedPack> get(String id) { return Optional.ofNullable(registered.containsKey(id)?registered.get(id):snapshot.get(id)); }
    public synchronized List<LoadedPack> packs() { var all=new LinkedHashMap<>(snapshot); all.putAll(registered); return List.copyOf(all.values()); }
    public synchronized long generation() { return generation; }
    public synchronized String error() { return error; }
}
