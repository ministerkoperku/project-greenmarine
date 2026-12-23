package com.koper.greenmarine.development;

import com.google.gson.*;
import com.koper.greenmarine.development.iris.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.*;

/** Generic automatic lowering into native manifests. Unsupported requirements block publication. */
public final class IrisExecutableExporter {
    public record Result(boolean executable,List<String> diagnostics) {
        public Result {diagnostics=List.copyOf(diagnostics);}
    }
    private static final Set<String> HOSTS;
    static {
        var hosts=new HashSet<>(List.of(
            "viewWidth","viewHeight","aspectRatio","frameCounter","frameTime","frameTimeCounter","worldTime","worldDay",
            "moonPhase","rainStrength","thunderStrength","cameraPosition","previousCameraPosition","cameraPositionInt","cameraPositionFract",
            "eyeAltitude","eyeBrightness","eyeBrightnessSmooth","wetness","centerDepthSmooth","alphaTestRef",
            "near","far","farPlane","fogEnd","fogColor","iris_FogColor","sunAngle","sunPosition","moonPosition","upPosition",
            "gbufferModelView","gbufferModelViewInverse","gbufferProjection","gbufferProjectionInverse",
            "gbufferPreviousModelView","gbufferPreviousModelViewInverse","gbufferPreviousProjection","gbufferPreviousProjectionInverse",
            "shadowModelView","shadowModelViewI","shadowModelViewInverse","shadowProjection","shadowProjectionInverse",
            "dhProjection","dhProjectionInverse","dhPreviousProjection","dhNearPlane","dhFarPlane","dhRenderDistance",
            "vxProj","vxProjInv","vxProjPrev",
            "hideGUI","firstPersonCamera","isEyeInWater","feetInWater","vehicleInWater",
            "relativeEyePosition","textureFilteringMode","relativeVehiclePosition","playerLookVector","vehicleLookVector","isRiding","is_burning","is_hurt","is_invisible",
            "is_on_ground","is_sneaking","is_sprinting","temperature","biome","biome_category","biome_precipitation","screenBrightness","lightningBoltPosition",
            "currentPlayerHealth","maxPlayerHealth","currentPlayerAir","blindness","nightVision","darknessFactor","darknessLightFactor",
            "heldItemId","heldItemId2","heldBlockLightValue","heldBlockLightValue2","currentRenderedItemId","entityId","blockEntityId","vehicleId","entityColor",
            "PPT_NONE","PPT_RAIN","PPT_SNOW"));
        for(String b:("the_void plains sunflower_plains snowy_plains ice_spikes desert swamp mangrove_swamp forest flower_forest birch_forest dappled_forest dark_forest pale_garden old_growth_birch_forest old_growth_pine_taiga old_growth_spruce_taiga taiga snowy_taiga savanna savanna_plateau windswept_hills windswept_gravelly_hills windswept_forest windswept_savanna jungle sparse_jungle bamboo_jungle badlands eroded_badlands wooded_badlands meadow cherry_grove grove snowy_slopes frozen_peaks jagged_peaks stony_peaks river frozen_river beach snowy_beach stony_shore warm_ocean lukewarm_ocean deep_lukewarm_ocean ocean deep_ocean cold_ocean deep_cold_ocean frozen_ocean deep_frozen_ocean mushroom_fields dripstone_caves lush_caves deep_dark sulfur_caves nether_wastes warped_forest crimson_forest soul_sand_valley basalt_deltas the_end end_highlands end_midlands small_end_islands end_barrens").split(" "))
            hosts.add("BIOME_"+b.toUpperCase(Locale.ROOT));
        for(String c:"NONE TAIGA EXTREME_HILLS JUNGLE MESA PLAINS SAVANNA ICY THE_END BEACH FOREST OCEAN DESERT RIVER SWAMP MUSHROOM NETHER MOUNTAIN UNDERGROUND".split(" "))
            hosts.add("CAT_"+c);
        HOSTS=Collections.unmodifiableSet(hosts);
    }
    /** MC_RENDER_STAGE_* of families that Iris always draws in one phase. */
    private static final Map<String,String> FAMILY_STAGES=Map.of("entity","11","block_entity","12","hand","16","particles","19","clouds","20","weather","21","hand_water","23");
    /** One world shader family: the program Iris asks for, the host draws it covers and Iris's default alpha test. */
    private static final String SHADOW_FEATURE_STAGE="11";
    private record Family(String request,String target,List<String> pipelines,Float alpha) {}
    private static final List<String> TRANSLUCENT_ENTITIES=List.of("minecraft:pipeline/entity_translucent","minecraft:pipeline/entity_translucent_cull","minecraft:pipeline/entity_shadow",
        "minecraft:pipeline/item_translucent","minecraft:pipeline/item_translucent_glint","minecraft:pipeline/breeze_wind","minecraft:pipeline/banner_pattern");
    private static final List<Family> FAMILIES=List.of(new Family("gbuffers_block","block",List.of(),.1f),new Family("gbuffers_block_translucent","block_entity",TRANSLUCENT_ENTITIES,.1f),new Family("gbuffers_block","block_entity",List.of(),.1f),
        new Family("gbuffers_entities_translucent","entity",TRANSLUCENT_ENTITIES,.1f),new Family("gbuffers_spidereyes","entity",List.of("minecraft:pipeline/eyes"),1e-4f),
        new Family("gbuffers_entities","entity",List.of(),.1f),new Family("gbuffers_hand","hand",List.of(),.1f),new Family("gbuffers_hand_water","hand_water",List.of(),.1f),
        new Family("gbuffers_skybasic","sky",List.of(),null),new Family("gbuffers_clouds","clouds",List.of(),.1f),new Family("gbuffers_weather","weather",List.of(),.1f),
        new Family("gbuffers_particles_translucent","particles",List.of("minecraft:pipeline/translucent_particle"),.1f),new Family("gbuffers_particles","particles",List.of(),.1f));
    private static final Map<String,String> COLOR_ALIASES=Map.of("gcolor","colortex0","gdepth","colortex1","gnormal","colortex2","composite","colortex3","gaux1","colortex4","gaux2","colortex5","gaux3","colortex6","gaux4","colortex7");
    @FunctionalInterface public interface Output {
        void write(String relative,String text) throws IOException;
        default void writeBinary(String relative,byte[] data) throws IOException {}
    }
    private IrisExecutableExporter() {}
    public static Result export(IrisSources sources,IrisPipelinePlan plan,List<IrisProjectExporter.Group> inventory,Output output) throws IOException {
        var nativeResources=IrisNativeResources.compile(plan,inventory);var all=new ArrayList<String>();boolean installed=false;
        var inputs=IrisNativeInputs.export(plan).getAsJsonArray("worlds");
        var writtenTextures=new HashSet<String>();
        boolean variants=plan.worlds().stream().anyMatch(w->!w.folder().isEmpty()&&!w.programs().isEmpty());
        for(var world:plan.worlds()) {
            if(world.programs().isEmpty())continue;
            var lowered=nativeResources.worlds().stream().filter(w->w.folder().equals(world.folder())).findFirst().orElseThrow();
            var diagnostics=new ArrayList<String>();
            for(var d:lowered.diagnostics())diagnostics.add(d.code()+": "+d.path()+": "+d.message());
            for(var setting:plan.renderSettings().entrySet()) {
                String k=setting.getKey(), v=setting.getValue();
                if(k.startsWith("flip.") || k.startsWith("scale.") || k.startsWith("size.buffer.") || k.equals("allowConcurrentCompute")
                    || (k.equals("separateAo") && Set.of("true","false").contains(v)) || (k.equals("oldLighting") && v.equals("false"))
                    || k.startsWith("alphaTest.") || Set.of("clouds","shadow.enabled","vignette","sun","moon","stars","weather","rain.depth","beacon.beam.depth","entityShadow","particles.before.deferred","waterShadowEnabled","ambientOcclusionLevel","sunPathRotation","shadowMapResolution","shadowDistance","shadowIntervalSize","noiseTextureResolution","underwaterOverlay","dynamicHandLight","sky","shadow.culling","separateEntityDraws","particles.ordering").contains(k))continue;
                if(k.startsWith("blend.")) {
                    try { com.koper.greenmarine.api.pack.PackBlend.parse(v); continue; }
                    catch(IllegalArgumentException invalid) { diagnostics.add("NATIVE_RENDER_STATE: "+k+"="+v); continue; }
                }
                diagnostics.add("NATIVE_RENDER_STATE: "+k+"="+v);
            }
            // Per-dimension variants are exported alongside root under conversion/native/ and linked in dimensions.
            var manifest=new JsonObject();manifest.addProperty("schema",1);
            String tag=hash(world.folder()+"|"+lowered.targets()+"|"+world.programs().size());
            manifest.addProperty("id","iris_imported:native_"+tag);manifest.addProperty("name","Converted Iris programs");
            manifest.add("targets",lowered.targets());var resources=lowered.resources();var uniformResources=new JsonObject();resources.add("uniforms",uniformResources);manifest.add("resources",resources);
            for(var tex:lowered.textureBindings())if(tex.descriptor().size()>=2) {
                var bytes=sources.binary(tex.path());
                if(bytes.isPresent()) {
                    String rel=tex.descriptor().get(1);
                    int colon=rel.indexOf(':');
                    String assetPath="assets/"+rel.substring(0,colon)+"/"+rel.substring(colon+1);
                    if(writtenTextures.add(assetPath))output.writeBinary(assetPath,bytes.get());
                } else diagnostics.add("MISSING_CUSTOM_TEXTURE: "+tex.path());
            }
            JsonObject configuration=null;
            for(var entry:inputs)if(entry.getAsJsonObject().get("folder").getAsString().equals(world.folder())) {
                var selected=entry.getAsJsonObject();
                if(selected.get("configurationValid").getAsBoolean()&&selected.get("optionConstantsComplete").getAsBoolean())configuration=selected.getAsJsonObject("uniformInputs").deepCopy();
                else diagnostics.add("UNIFORM_INPUT_CONFIGURATION: "+selected.get("diagnostics"));
                for(var reference:selected.getAsJsonArray("requiredHostReferences")) {
                    String name=reference.getAsString().split("\\.",2)[0];
                    if(!HOSTS.contains(name))diagnostics.add("EXPRESSION_HOST_INPUT: "+reference.getAsString());
                }
            }
            if(configuration==null)configuration=new JsonObject();
            manifest.add("uniformInputs",configuration);
            var passes=new JsonArray();manifest.add("passes",passes);
            var programs=new JsonArray();manifest.add("programs",programs);
            var terrainRoutes=new LinkedHashMap<String,List<String>>();
            IrisNativeTerrain.REQUESTS.forEach((pipeline,requested)->world.resolve(requested).ifPresent(p->terrainRoutes.computeIfAbsent(p.name(),key->new ArrayList<>()).add(pipeline)));
            var familyRoutes=new LinkedHashMap<String,List<Family>>();
            FAMILIES.forEach(family->world.resolve(family.request()).ifPresent(p->{if(!terrainRoutes.containsKey(p.name()))familyRoutes.computeIfAbsent(p.name(),key->new ArrayList<>()).add(family);}));
            // A pipeline-specific family that falls back to the general program of its target needs no copy of it.
            familyRoutes.values().forEach(families->families.removeIf(f->!f.pipelines().isEmpty() && families.stream().anyMatch(g->g.pipelines().isEmpty() && g.target().equals(f.target()))));
            if(!terrainRoutes.isEmpty()) {
                manifest.add("terrain",IrisNativeTerrain.capture(sources,plan,diagnostics));
                if(lowered.targets().has("colortex0"))manifest.addProperty("worldColor","colortex0");
                else diagnostics.add("WORLD_COLOR_TARGET: native terrain requires colortex0 for host world composition");
            }
            boolean shadows=!terrainRoutes.isEmpty() && !plan.renderSettings().getOrDefault("shadow.enabled","true").equals("false");
            var shadowRoutes=new LinkedHashMap<String,List<String>>();var shadowPrograms=new JsonArray();
            if(shadows)IrisNativeTerrain.SHADOW_REQUESTS.forEach((pipeline,requested)->world.resolve(requested).ifPresent(p->shadowRoutes.computeIfAbsent(p.name(),key->new ArrayList<>()).add(pipeline)));
            var shadowFeatures=new LinkedHashMap<String,List<String>>();
            if(shadows) {
                // Iris draws entities, block entities and items with the entity program here, block-format models with the cutout one.
                world.resolve("shadow_entities").ifPresent(p->shadowFeatures.computeIfAbsent(p.name(),key->new ArrayList<>()).add("entity"));
                world.resolve("shadow_cutout").ifPresent(p->shadowFeatures.computeIfAbsent(p.name(),key->new ArrayList<>()).add("block"));
            }
            boolean seeded=false;int sequence=0;var firstWrites=new HashSet<String>();
            var writtenByPhase=new EnumMap<IrisPipelinePlan.Phase,Set<String>>(IrisPipelinePlan.Phase.class);
            for(var program:world.programs()) {
                if(!program.enabled())continue;
                // Optional third-party mod integrations (DH, Colorwheel, VoxelMap) do not block base pack execution.
                if(program.optionalIntegration())continue;
                if(program.phase()==IrisPipelinePlan.Phase.SHADOW) {
                    if(!shadowRoutes.containsKey(program.name()) && !shadowFeatures.containsKey(program.name()))continue;
                    try {
                        if(!program.computes().isEmpty())throw new IllegalArgumentException("Shadow compute siblings require host dispatch");
                        var stageSources=new EnumMap<IrisStage,String>(IrisStage.class);
                        for(var stage:program.stages().values()) {
                            if(!stage.preprocessed())throw new IllegalArgumentException("Source preprocessing failed: "+stage.path());
                            stageSources.put(stage.kind(),stage.preprocessedText());
                        }
                        dropDisabledStages(plan,program.name(),stageSources);
                        var original=IrisProgramLinker.link(stageSources);
                        var execution=lowered.passes().stream().filter(p->p.program().equals(program.name())&&p.kind().equals("SHADOW")).findFirst().orElseThrow(()->new IllegalArgumentException("Missing native shadow mapping"));
                        var profile=plan.renderSettings().getOrDefault("separateAo","false").equals("true")?IrisTerrainAdapter.ColorProfile.IRIS_SEPARATE_AO:IrisTerrainAdapter.ColorProfile.IRIS_MULTIPLIED_AO;
                        for(String feature:shadowFeatures.getOrDefault(program.name(),List.of())) {
                            Float alpha=IrisNativeTerrain.alphaTest(plan.renderSettings().get("alphaTest."+program.name()),.1f);
                            var linked=IrisTerrainAdapter.adaptNonTerrain(original,feature,profile,IrisTerrainAdapter.ClipDepth.ZERO_TO_ONE,
                                Map.of("renderStage",SHADOW_FEATURE_STAGE,"alphaTestRef",Float.toString(alpha==null?0f:alpha)),alpha).program();
                            var emitted=pass(plan,world.folder(),output,tag,sequence++,program.name(),program.phase(),linked,execution,configuration,resources,lowered,writtenByPhase.computeIfAbsent(program.phase(),k->new HashSet<>()),diagnostics);
                            for(String key:List.of("name","phase","stage","vertices"))emitted.remove(key);
                            emitted.addProperty("target","shadow_"+feature);shadowPrograms.add(emitted);
                        }
                        for(String pipeline:shadowRoutes.getOrDefault(program.name(),List.of())) {
                            // The shadow map keeps OpenGL's forward depth, which is what pack shaders compare against.
                            var linked=IrisTerrainAdapter.adapt(original,profile,IrisTerrainAdapter.ClipDepth.ZERO_TO_ONE,IrisNativeTerrain.draw(plan,program.name(),pipeline,true)).program();
                            var emitted=pass(plan,world.folder(),output,tag,sequence++,program.name(),program.phase(),linked,execution,configuration,resources,lowered,writtenByPhase.computeIfAbsent(program.phase(),k->new HashSet<>()),diagnostics);
                            for(String key:List.of("name","phase","stage","vertices"))emitted.remove(key);
                            emitted.addProperty("target","shadow");var selectors=new JsonArray();selectors.add(pipeline);emitted.add("pipelines",selectors);shadowPrograms.add(emitted);
                        }
                    }catch(IllegalArgumentException unsupported){diagnostics.add(program.name()+": "+unsupported.getMessage());}
                    continue;
                }
                if(program.phase()==IrisPipelinePlan.Phase.GBUFFERS && (terrainRoutes.containsKey(program.name()) || familyRoutes.containsKey(program.name()))) {
                    try {
                        if(!program.computes().isEmpty())throw new IllegalArgumentException("Terrain compute siblings require host dispatch");
                        var stageSources=new EnumMap<IrisStage,String>(IrisStage.class);
                        for(var stage:program.stages().values()) {
                            if(!stage.preprocessed())throw new IllegalArgumentException("Source preprocessing failed: "+stage.path());
                            stageSources.put(stage.kind(),stage.preprocessedText());
                        }
                        dropDisabledStages(plan,program.name(),stageSources);
                        var original=IrisProgramLinker.link(stageSources);
                        var execution=lowered.passes().stream().filter(p->p.program().equals(program.name())&&p.kind().equals("WORLD")).findFirst().orElseThrow(()->new IllegalArgumentException("Missing native world mapping"));
                        var profile=plan.renderSettings().getOrDefault("separateAo","false").equals("true")?IrisTerrainAdapter.ColorProfile.IRIS_SEPARATE_AO:IrisTerrainAdapter.ColorProfile.IRIS_MULTIPLIED_AO;
                        if(terrainRoutes.containsKey(program.name())) {
                            for(String pipeline:terrainRoutes.get(program.name())) {
                                var linked=IrisTerrainAdapter.adapt(original,profile,IrisTerrainAdapter.ClipDepth.ZERO_TO_ONE_REVERSED,IrisNativeTerrain.draw(plan,program.name(),pipeline,false)).program();
                                var emitted=pass(plan,world.folder(),output,tag,sequence++,program.name(),program.phase(),linked,execution,configuration,resources,lowered,writtenByPhase.computeIfAbsent(program.phase(),k->new HashSet<>()),diagnostics);
                                for(String key:List.of("name","phase","stage","vertices"))emitted.remove(key);
                                emitted.addProperty("target","terrain");var selectors=new JsonArray();selectors.add(pipeline);emitted.add("pipelines",selectors);programs.add(emitted);
                            }
                        } else {
                            // Non-terrain world family (block, entity, sky, clouds, weather, particles) uses DynamicTransforms + Projection.
                            for(var family:familyRoutes.get(program.name())) {
                                Float alpha=IrisNativeTerrain.alphaTest(plan.renderSettings().get("alphaTest."+program.name()),family.alpha());
                                var constants=new LinkedHashMap<String,String>();
                                if(FAMILY_STAGES.containsKey(family.target()))constants.put("renderStage",FAMILY_STAGES.get(family.target()));
                                constants.put("alphaTestRef",Float.toString(alpha==null?0f:alpha));
                                var linked=IrisTerrainAdapter.adaptNonTerrain(original,family.target().startsWith("hand") || family.target().equals("block_entity")?"entity":family.target(),profile,IrisTerrainAdapter.ClipDepth.ZERO_TO_ONE_REVERSED,constants,alpha).program();
                                var emitted=pass(plan,world.folder(),output,tag,sequence++,program.name(),program.phase(),linked,execution,configuration,resources,lowered,writtenByPhase.computeIfAbsent(program.phase(),k->new HashSet<>()),diagnostics);
                                for(String key:List.of("name","phase","stage","vertices"))emitted.remove(key);
                                emitted.addProperty("target",family.target());
                                if(!family.pipelines().isEmpty()) {var selectors=new JsonArray();family.pipelines().forEach(selectors::add);emitted.add("pipelines",selectors);}
                                programs.add(emitted);
                            }
                        }
                    }catch(IllegalArgumentException unsupported){diagnostics.add(program.name()+": "+unsupported.getMessage());}
                    continue;
                }
                if(program.phase()==IrisPipelinePlan.Phase.GBUFFERS)continue;
                if(!seeded && program.phase().ordinal()>=IrisPipelinePlan.Phase.DEFERRED.ordinal()) {
                    if(terrainRoutes.isEmpty() && lowered.targets().has("colortex0"))passes.add(seed(output,tag,program.phase()==IrisPipelinePlan.Phase.DEFERRED?"deferred":"composite"));
                    seeded=true;
                }
                for(var compute:program.computes()) {
                    var execution=lowered.passes().stream().filter(p->p.source().equals(compute.path())&&p.kind().equals("COMPUTE")).findFirst();
                    if(execution.isEmpty() || execution.get().groups()==null){diagnostics.add("COMPUTE_DISPATCH: "+compute.path());continue;}
                    try {
                        var linked=IrisProgramLinker.link(Map.of(IrisStage.COMPUTE,compute.preprocessedText()));
                        passes.add(pass(plan,world.folder(),output,tag,sequence++,program.name()+"_compute",program.phase(),linked,execution.get(),configuration,resources,lowered,writtenByPhase.computeIfAbsent(program.phase(),k->new HashSet<>()),diagnostics));
                    }catch(IllegalArgumentException unsupported){diagnostics.add(compute.path()+": "+unsupported.getMessage());}
                }
                if(!program.stages().isEmpty())try {
                    var preprocessed=new EnumMap<IrisStage,String>(IrisStage.class);
                    for(var stage:program.stages().values()) {
                        if(!stage.preprocessed())throw new IllegalArgumentException("Source preprocessing failed: "+stage.path());
                        preprocessed.put(stage.kind(),stage.preprocessedText());
                    }
                    var linked=IrisFullscreenAdapter.link(preprocessed).program();
                    var execution=lowered.passes().stream().filter(p->p.program().equals(program.name())&&p.kind().equals("SCENE")).findFirst().orElseThrow(()->new IllegalArgumentException("Missing native scene mapping"));
                    // Two versions of a target only need reconciling between frames if stale pixels can survive its first write.
                    var targets=manifest.getAsJsonObject("targets");boolean covers=IrisFullscreenAdapter.coversTarget(linked);
                    var ownBlends=resolveBlends(plan.renderSettings(),world.folder(),program.name(),execution.outputs());
                    execution.outputs().forEach((location,target)->{
                        if(firstWrites.add(target) && covers && !ownBlends.containsKey(location) && targets.has(target))
                            targets.getAsJsonObject(target).addProperty("reconcile",false);
                    });
                    var writtenInPhase=writtenByPhase.computeIfAbsent(program.phase(),k->new HashSet<>());
                    passes.add(pass(plan,world.folder(),output,tag,sequence++,program.name(),program.phase(),linked,execution,configuration,resources,lowered,writtenInPhase,diagnostics));
                    writtenInPhase.addAll(execution.outputs().values());
                }catch(IllegalArgumentException unsupported){diagnostics.add(program.name()+": "+unsupported.getMessage());}
            }
            if(!shadowPrograms.isEmpty())try {manifest.add("shadow",IrisNativeShadow.lower(plan,world,shadowPrograms));}
            catch(IllegalArgumentException unsupported){diagnostics.add("SHADOW_CONFIGURATION: "+unsupported.getMessage());}
            if(passes.isEmpty())diagnostics.add("NO_NATIVE_PASSES: no executable source programs");
            long computes=passes.asList().stream().filter(p->p.getAsJsonObject().has("compute")).count();
            if(computes>256 || passes.size()-computes>256)diagnostics.add("NATIVE_PASS_LIMIT: at most 256 raster and 256 compute passes");
            if(manifest.toString().length()>4*1024*1024)diagnostics.add("NATIVE_MANIFEST_LIMIT: manifest exceeds the runtime 4 MiB limit");
            if(passes.asList().stream().noneMatch(p->p.getAsJsonObject().get("phase").getAsString().equals("final")))diagnostics.add("FINAL_PRESENTATION: explicit original final program required");
            if(diagnostics.isEmpty())try {com.koper.greenmarine.api.pack.ShaderPack.parse(manifest);}
            catch(IllegalArgumentException invalid){diagnostics.add("NATIVE_MANIFEST: "+invalid.getMessage());}
            String folder=world.folder().isEmpty()?"root":hash(world.folder());
            var candidate=new JsonObject();candidate.add("manifest",manifest);candidate.addProperty("executable",diagnostics.isEmpty());candidate.addProperty("runtimeVerified",false);
            var messages=new JsonArray();diagnostics.forEach(messages::add);candidate.add("diagnostics",messages);
            write(output,"conversion/native/"+folder+".json",new GsonBuilder().setPrettyPrinting().create().toJson(candidate));
            all.addAll(diagnostics.stream().map(message->(world.folder().isEmpty()?"root":world.folder())+": "+message).toList());
            boolean primaryWorld=world.folder().isEmpty() || (world.folder().equals("world0") && !installed);
            if(diagnostics.isEmpty() && primaryWorld) {
                write(output,"assets/iris_imported/greenmarine/packs/native.json",new GsonBuilder().setPrettyPrinting().create().toJson(manifest));installed=true;
            }
        }
        return new Result(installed,all);
    }
    private static JsonObject pass(IrisPipelinePlan plan,String worldFolder,Output output,String tag,int index,String name,IrisPipelinePlan.Phase phase,IrisProgramLinker.Program linked,IrisNativeResources.Pass execution,JsonObject configuration,JsonObject manifestResources,IrisNativeResources.World resources,Set<String> writtenInPhase,List<String> diagnostics) throws IOException {
        var uniformResources=manifestResources.getAsJsonObject("uniforms");var images=manifestResources.getAsJsonObject("images");
        boolean compute=linked.stages().containsKey(IrisStage.COMPUTE);String asset="native/"+tag+"/p"+index;
        var pass=new JsonObject();pass.addProperty("name","imported_"+index);pass.addProperty("phase",phase.name().toLowerCase(Locale.ROOT));
        pass.addProperty("stage",compute?"compute":"scene");pass.addProperty(compute?"compute":"fragment","iris_imported:"+asset);
        if(compute)pass.addProperty("groups",execution.groups());
        else {pass.addProperty("vertex","iris_imported:"+asset);pass.addProperty("vertices",6);}
        if(geometry(execution)) {
            for(var stage:linked.stages().keySet()) {
                String key=switch(stage){case GEOMETRY->"geometry";case TESS_CONTROL->"tessControl";case TESS_EVALUATION->"tessEvaluation";default->null;};
                if(key!=null)pass.addProperty(key,"iris_imported:"+asset);
            }
            if(linked.stages().containsKey(IrisStage.TESS_CONTROL))pass.addProperty("patchVertices",3);
            // Ordinary terrain draws use Minecraft's existing triangular index stream.
            for(var stage:List.of(IrisStage.GEOMETRY,IrisStage.TESS_EVALUATION))if(linked.stages().containsKey(stage)
                && !Pattern.compile("layout\\s*\\([^)]*\\btriangles\\b[^)]*\\)\\s*in\\s*;").matcher(linked.stages().get(stage).text()).find())
                diagnostics.add("WORLD_INPUT_PRIMITIVE: "+name+" "+stage+" requires a triangular host stream");
        }
        var values=new JsonArray();var supported=new HashSet<>(HOSTS);
        if(configuration.has("constants"))supported.addAll(configuration.getAsJsonObject("constants").keySet());
        if(configuration.has("expressions"))for(var expression:configuration.getAsJsonArray("expressions"))supported.add(expression.getAsJsonObject().get("name").getAsString());
        for(var uniform:linked.uniforms()) {
            if(!supported.contains(uniform.name())) {
                // In OpenGL/Iris, uniforms declared in GLSL without a host/shaders.properties source default to zero
                // when a pack already supplies its own shaders.properties custom expressions (e.g. legacy uniforms migrated to SSBOs).
                if(configuration.has("expressions") && configuration.getAsJsonArray("expressions").size()>0 && uniform.array().isBlank()
                    && uniform.type().matches("float|int|uint|bool|[biu]?vec[234]")) {
                    var constants=configuration.has("constants")?configuration.getAsJsonObject("constants"):new JsonObject();
                    if(!configuration.has("constants"))configuration.add("constants",constants);
                    constants.add(uniform.name(),zeroConstant(uniform.type()));
                    supported.add(uniform.name());
                } else diagnostics.add("HOST_UNIFORM: "+name+": "+uniform.name());
            }
            if(!uniform.type().matches("float|int|uint|bool|[biu]?vec[234]|mat[234](?:x[234])?"))diagnostics.add("UNIFORM_TYPE: "+name+": "+uniform.type());
            var member=new JsonObject();member.addProperty("name",uniform.name());member.addProperty("type",uniform.type());member.addProperty("source",uniform.name());
            if(!uniform.array().isBlank()) {
                var extent=Pattern.compile("\\[\\s*([1-9][0-9]*)\\s*]").matcher(uniform.array());
                if(!extent.matches())diagnostics.add("UNIFORM_ARRAY: "+name+": "+uniform.name()+uniform.array());else member.addProperty("arrayLength",Integer.parseInt(extent.group(1)));
            }
            values.add(member);
        }
        if(!values.isEmpty()) {
            String block="IrisInputs"+index;uniformResources.add(block,values);var uniforms=new JsonObject();uniforms.addProperty("IrisUniforms",block);pass.add("uniforms",uniforms);
        }
        var samplers=new JsonObject();var unused=unusedOpaques(linked);
        var shadowHwSamplers=new HashSet<String>();
        for(var opaque:linked.opaques()) {
            if(geometry(execution) && IrisTerrainAdapter.hostSampler(opaque)!=null || unused.contains(opaque.name()))continue;
            String source=COLOR_ALIASES.getOrDefault(opaque.name(),opaque.name());
            String depth=switch(opaque.name()) {case "depthtex0","gdepthtex"->"world_depth";case "depthtex1"->"opaque_depth";case "depthtex2"->"opaque_no_hand_depth";default->null;};
            String shadow=switch(opaque.name()) {
                case "shadowtex0","shadowtex0HW","shadow"->"shadow_depth0";
                case "shadowtex1","shadowtex1HW"->"shadow_depth1";
                case "shadowcolor0","shadowcolor"->"shadow_color0";
                case "shadowcolor1"->"shadow_color1";
                case "radiosity_direct","radiosity_direct_soft","radiosity_handheld"->"empty_3d";
                default->null;
            };
            String customTex=writtenInPhase.contains(source)?null:findCustomTexture(resources,phase,opaque.name());
            if(depth!=null && opaque.type().equals("sampler2D"))samplers.addProperty(opaque.name(),depth);
            else if(shadow!=null && (opaque.type().equals("sampler2D") || opaque.type().equals("sampler3D") || opaque.type().equals("sampler2DShadow"))) {
                samplers.addProperty(opaque.name(),shadow);
                if(opaque.type().equals("sampler2DShadow"))shadowHwSamplers.add(opaque.name());
            } else if(customTex!=null && opaque.type().equals("sampler2D"))samplers.addProperty(opaque.name(),customTex);
            else if(opaque.type().matches("[iu]?sampler2D") && resources.targets().has(source))samplers.addProperty(opaque.name(),source);
            else if(opaque.type().matches("[iu]?sampler[123]D")) {
                var image=resources.imageBindings().stream().filter(i->opaque.name().equals(i.sampler())).findFirst();
                String empty=image.isPresent()?null:switchedOff(plan,images,opaque);
                if(image.isPresent())samplers.addProperty(opaque.name(),image.get().image());
                else if(empty!=null)samplers.addProperty(opaque.name(),empty);
                else diagnostics.add("HOST_SAMPLER: "+name+": "+opaque.name());
            } else if(opaque.type().matches("[iu]?image[123]D")) {
                if(!images.has(opaque.name()) && switchedOff(plan,images,opaque)==null)diagnostics.add("STORAGE_IMAGE: "+name+": "+opaque.name());
            } else diagnostics.add("OPAQUE_RESOURCE: "+name+": "+opaque.name()+" "+opaque.type());
        }
        pass.add("inputs",samplers);
        for(var block:linked.blocks()) {
            if(geometry(execution) && Set.of("TerrainUniform","Projection","Globals","ChunkSection","MarineTerrainVertices","MarineTerrainDraws","DynamicTransforms").contains(block.name()))continue;
            if(!block.storage().equals("buffer") || !resources.resources().getAsJsonObject("buffers").has(block.name()))diagnostics.add("RESOURCE_BLOCK: "+name+": "+block.name());
        }
        if(!execution.outputs().isEmpty()) {
            var outputs=new JsonObject();execution.outputs().forEach((location,target)->outputs.addProperty(location.toString(),target));pass.add("outputs",outputs);
        }
        var blends=resolveBlends(plan.renderSettings(),worldFolder,name,execution.outputs());
        if(!blends.isEmpty()) {
            var blendJson=new JsonObject();blends.forEach((loc,spec)->blendJson.addProperty(loc.toString(),spec));pass.add("blends",blendJson);
        }
        for(var stage:linked.stages().entrySet()) {
            String stageText=stage.getValue().text();
            for(var opaque:stage.getValue().opaques())if(unused.contains(opaque.name()))stageText=stageText.replace(opaque.declaration(),"");
            if(!shadowHwSamplers.isEmpty()) stageText=adaptShadowSamplers(stageText,shadowHwSamplers);
            if(stage.getKey()==IrisStage.FRAGMENT && !execution.outputs().isEmpty()) stageText=compactFragmentLocations(stageText);
            if(stageText.length()>262144)diagnostics.add("NATIVE_SOURCE_LIMIT: "+name+" "+stage.getKey()+" exceeds the runtime source limit");
            var compiled=IrisCompiler.compileExplicit(stageText,stage.getKey(),name);
            if(!compiled.success())diagnostics.add("NATIVE_STAGE_COMPILE: "+name+" "+stage.getKey()+": "+compiled.diagnostics());
            write(output,"assets/iris_imported/shaders/"+asset+"."+stage.getKey().extension,stageText);
        }
        return pass;
    }
    private static final Pattern DECLARED_IMAGE=Pattern.compile("(?m)^\\s*image\\.(\\w+)\\s*=\\s*(\\S+)\\s+\\S+\\s+(\\S+)");
    /**
     * Options can remove an image from shaders.properties while programs still mention it. Iris leaves such a uniform unbound, so
     * it reads as zero and drops writes; one cleared texel does the same here. Images the pack never declares stay an error.
     */
    private static String switchedOff(IrisPipelinePlan plan,JsonObject images,IrisTranslator.Opaque opaque) {
        boolean storage=opaque.type().contains("image");
        var declared=DECLARED_IMAGE.matcher(plan.rawProperties());
        while(declared.find()) {
            if(!declared.group(storage?1:2).equals(opaque.name()))continue;
            String image=declared.group(1);
            if(images.has(image))return image;
            var layout=Pattern.compile("layout\\s*\\(([^)]*)\\)").matcher(opaque.declaration());String format=declared.group(3);
            if(storage && layout.find())for(String part:layout.group(1).split(","))if(part.strip().matches("(rgba|rgb|rg|r)[0-9]\\w*"))format=part.strip();
            var empty=new JsonObject();empty.addProperty("format",format.toUpperCase(Locale.ROOT));empty.addProperty("clearEachFrame",true);
            var size=new JsonArray();for(int i=opaque.type().charAt(opaque.type().length()-2)-'0';i>0;i--)size.add(1);
            empty.add("size",size);images.add(image,empty);return image;
        }
        return null;
    }
    /**
     * Samplers and images that are declared but never mentioned again. Packs share declaration blocks, so most programs
     * carry some, and binding one the program also writes would cost a full-screen copy.
     */
    private static Set<String> unusedOpaques(IrisProgramLinker.Program linked) {
        var result=new HashSet<String>();
        for(var opaque:linked.opaques()) {
            var mention=Pattern.compile("\\b"+Pattern.quote(opaque.name())+"\\b");
            boolean used=linked.stages().values().stream().anyMatch(stage->{
                String text=stage.text();
                for(var own:stage.opaques())if(own.name().equals(opaque.name()))text=text.replace(own.declaration(),"");
                return mention.matcher(text).find();
            });
            if(!used)result.add(opaque.name());
        }
        return result;
    }
    private static boolean geometry(IrisNativeResources.Pass execution) {return execution.kind().equals("WORLD") || execution.kind().equals("SHADOW");}
    private static JsonObject seed(Output output,String tag,String phase) throws IOException {
        String asset="native/"+tag+"/host_color";
        write(output,"assets/iris_imported/shaders/"+asset+".fsh","#version 450\nuniform sampler2D SceneSampler;layout(location=0)out vec4 color;void main(){color=texelFetch(SceneSampler,ivec2(gl_FragCoord.xy),0);}\n");
        var pass=new JsonObject();pass.addProperty("name","host_color");pass.addProperty("phase",phase);pass.addProperty("fragment","iris_imported:"+asset);
        var outputs=new JsonObject();outputs.addProperty("0","colortex0");pass.add("outputs",outputs);return pass;
    }
    /** The pack itself switches optional geometry/tessellation stages off (iext.<stage>.<program>=false). */
    static void dropDisabledStages(IrisPipelinePlan plan,String program,Map<IrisStage,String> stages) {
        if("false".equals(plan.unhandledProperties().get("iext.tessellation."+program))) {stages.remove(IrisStage.TESS_CONTROL);stages.remove(IrisStage.TESS_EVALUATION);}
        if("false".equals(plan.unhandledProperties().get("iext.geometry."+program)))stages.remove(IrisStage.GEOMETRY);
    }
    private static JsonElement zeroConstant(String type) {
        if(type.equals("bool"))return new JsonPrimitive(false);
        if(type.equals("int")||type.equals("uint"))return new JsonPrimitive(0);
        if(type.equals("float"))return new JsonPrimitive(0.0);
        int n=type.charAt(type.length()-1)-'0';
        var arr=new JsonArray();
        boolean isBool=type.startsWith("bvec"), isInt=type.startsWith("ivec")||type.startsWith("uvec");
        for(int i=0;i<n;i++) {
            if(isBool)arr.add(false);else if(isInt)arr.add(0);else arr.add(0.0);
        }
        return arr;
    }
    private static String adaptShadowSamplers(String source,Set<String> names) {
        String out=source;
        boolean changed=false;
        for(String s:names) {
            String next=out.replaceAll("\\bsampler2DShadow\\s+"+Pattern.quote(s)+"\\b","sampler2D "+s)
                .replaceAll("\\btexture\\s*\\(\\s*"+Pattern.quote(s)+"\\s*,","gm_shadow2D("+s+",");
            if(!next.equals(out)){out=next;changed=true;}
        }
        if(!changed)return out;
        String helper="\nvec4 gm_shadow2D(sampler2D s, vec3 p){vec2 sz=vec2(textureSize(s,0));vec2 tc=p.xy*sz-0.5;vec2 f=fract(tc);vec2 base=(floor(tc)+0.5)/sz;vec2 step=1.0/sz;float s00=texture(s,base).r>=p.z?1.0:0.0;float s10=texture(s,base+vec2(step.x,0.0)).r>=p.z?1.0:0.0;float s01=texture(s,base+vec2(0.0,step.y)).r>=p.z?1.0:0.0;float s11=texture(s,base+step).r>=p.z?1.0:0.0;return vec4(mix(mix(s00,s10,f.x),mix(s01,s11,f.x),f.y));}\nvec4 gm_shadow2D(sampler2D s, vec2 p){return texture(s,p);}\n";
        int insert=0;
        var m=Pattern.compile("(?m)^\\s*#(?:version|extension)\\b[^\\n]*\\n").matcher(out);
        while(m.find())insert=m.end();
        return out.substring(0,insert)+helper+out.substring(insert);
    }
    private static Map<Integer,String> resolveBlends(Map<String,String> settings,String worldFolder,String program,Map<Integer,String> outputs) {
        var result=new TreeMap<Integer,String>();
        String prefix=worldFolder.isEmpty()?"":worldFolder+"/";
        String progBlend=settings.getOrDefault("blend."+prefix+program,settings.get("blend."+program));
        if(outputs.isEmpty()) {
            if(progBlend!=null)result.put(0,progBlend);
            return result;
        }
        for(var entry:outputs.entrySet()) {
            String target=entry.getValue();
            String perTarget=settings.getOrDefault("blend."+prefix+program+"."+target,settings.get("blend."+program+"."+target));
            String chosen=perTarget!=null?perTarget:progBlend;
            if(chosen!=null)result.put(entry.getKey(),chosen);
        }
        return result;
    }
    private static String compactFragmentLocations(String source) {
        var pat=Pattern.compile("(layout\\s*\\([^)]*\\blocation\\s*=\\s*)(\\d+)([^)]*\\)\\s*(?:(?:flat|smooth|noperspective|centroid|sample|invariant|precise)\\s+)*out\\s+)");
        var locs=new TreeSet<Integer>();
        var m=pat.matcher(source);
        while(m.find())locs.add(Integer.parseInt(m.group(2)));
        if(locs.isEmpty())return source;
        boolean compact=true;int expected=0;
        for(int l:locs){if(l!=expected++){compact=false;break;}}
        if(compact)return source;
        var remap=new HashMap<Integer,Integer>();int next=0;
        for(int l:locs)remap.put(l,next++);
        var sb=new StringBuilder();m=pat.matcher(source);
        while(m.find()) {
            int oldLoc=Integer.parseInt(m.group(2));
            m.appendReplacement(sb,Matcher.quoteReplacement(m.group(1)+remap.get(oldLoc)+m.group(3)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
    private static String findCustomTexture(IrisNativeResources.World resources,IrisPipelinePlan.Phase phase,String sampler) {
        String phaseKey=phase.name().toLowerCase(Locale.ROOT);
        for(var tex:resources.textureBindings()) {
            if(tex.descriptor().size()<2)continue;
            if(tex.key().equals("texture.noise") && sampler.equals("noisetex"))return tex.descriptor().get(0);
            if(tex.sampler().equals(sampler) && (tex.scope().isEmpty() || tex.scope().equals("custom") || tex.scope().equalsIgnoreCase(phaseKey)))
                return tex.descriptor().get(0);
        }
        return null;
    }
    private static void write(Output output,String path,String text) throws IOException {output.write(path,text);}
    private static String hash(String text) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))).substring(0,16);}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
}
