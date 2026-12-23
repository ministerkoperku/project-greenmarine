package com.koper.greenmarine.development.iris;

import com.google.gson.*;
import com.koper.greenmarine.api.pack.PackTerrain;
import java.util.*;
import java.util.regex.Pattern;

/** Generic host terrain routing and option-selected material rules. No pack-name special cases. */
public final class IrisNativeTerrain {
    public static final Map<String,String> REQUESTS,SHADOW_REQUESTS;
    static {
        var requests=new LinkedHashMap<String,String>();
        requests.put("minecraft:pipeline/solid_terrain_multidraw","gbuffers_terrain_solid");
        requests.put("minecraft:pipeline/cutout_terrain_multidraw","gbuffers_terrain_cutout");
        requests.put("minecraft:pipeline/translucent_terrain_multidraw","gbuffers_water");
        REQUESTS=Collections.unmodifiableMap(requests);
        var shadow=new LinkedHashMap<String,String>();
        shadow.put("minecraft:pipeline/solid_terrain_multidraw","shadow_solid");
        shadow.put("minecraft:pipeline/cutout_terrain_multidraw","shadow_cutout");
        shadow.put("minecraft:pipeline/translucent_terrain_multidraw","shadow_water");
        SHADOW_REQUESTS=Collections.unmodifiableMap(shadow);
    }
    /** Iris's own defaults per terrain layer; alphaTest.<program> in shaders.properties overrides them. */
    public static IrisTerrainAdapter.Draw draw(IrisPipelinePlan plan,String program,String pipeline,boolean shadow) {
        boolean cutout=pipeline.contains("cutout"),translucent=pipeline.contains("translucent");
        Float alpha=alphaTest(plan.renderSettings().get("alphaTest."+program),cutout?Float.valueOf(.5f):translucent?Float.valueOf(shadow?.1f:1e-4f):null);
        // Iris draws the whole opaque shadow group in its solid phase.
        int stage=translucent?17:cutout && !shadow?10:8;
        return new IrisTerrainAdapter.Draw(true,alpha,Map.of("renderStage",Integer.toString(stage),"alphaTestRef",Float.toString(alpha==null?0f:alpha)));
    }
    public static Float alphaTest(String property,Float fallback) {
        if(property==null)return fallback;
        String[] parts=property.strip().split("\\s+");
        if(parts[0].equalsIgnoreCase("off") || parts[0].equalsIgnoreCase("false") || parts[0].equalsIgnoreCase("ALWAYS"))return null;
        if(parts.length==2 && parts[0].equalsIgnoreCase("GREATER"))return Float.parseFloat(parts[1]);
        throw new IllegalArgumentException("Unsupported alpha test: "+property);
    }
    private IrisNativeTerrain() {}
    public static JsonObject capture(IrisSources sources,IrisPipelinePlan plan,List<String> diagnostics) {
        if(sources.text("block.properties").isEmpty() && plan.worlds().stream().flatMap(w->w.programs().stream()).filter(IrisPipelinePlan.Program::enabled)
            .flatMap(p->p.stages().values().stream()).anyMatch(s->s.kind()==IrisStage.VERTEX && java.util.regex.Pattern.compile("\\bmc_Entity\\b").matcher(s.preprocessedText()).find()))
            diagnostics.add("LEGACY_MATERIAL_DEFAULTS: missing block.properties requires the legacy Iris material map; an intentionally empty file is distinct");
        var selected=directives(sources,plan,"block.properties");
        var mappings=new JsonObject();
        for(var entry:selected.entrySet()) {
            if(entry.getKey().startsWith("layer."))continue;
            if(!entry.getKey().matches("block\\.-?[0-9]+")) {diagnostics.add("BLOCK_MAPPING: unsupported directive "+entry.getKey());continue;}
            int id;
            try{id=Integer.parseInt(entry.getKey().substring(6));}
            catch(NumberFormatException invalid){diagnostics.add("BLOCK_MAPPING: invalid ID "+entry.getKey());continue;}
            for(String selector:entry.getValue().split("\\s+")) {
                if(selector.isBlank() || selector.startsWith("#"))continue;
                String[] parts=selector.split(":",-1);
                if(parts.length==1 || parts[1].contains("="))selector="minecraft:"+selector;
                // Deduplicate repeated state predicate keys found in third-party modded block.properties rules.
                String[] tokens=selector.split(":",-1);
                if(tokens.length>2) {
                    var props=new LinkedHashMap<String,String>();
                    for(int i=2;i<tokens.length;i++) {
                        int pEq=tokens[i].indexOf('=');
                        if(pEq>0)props.put(tokens[i].substring(0,pEq),tokens[i].substring(pEq+1));
                    }
                    var rebuilt=new StringBuilder(tokens[0]).append(':').append(tokens[1]);
                    props.forEach((k,v)->rebuilt.append(':').append(k).append('=').append(v));
                    selector=rebuilt.toString();
                }
                try {
                    PackTerrain.parseRule(selector,id);
                    if(!mappings.has(selector))mappings.addProperty(selector,id);
                }catch(IllegalArgumentException invalid){diagnostics.add("BLOCK_MAPPING: "+invalid.getMessage());}
            }
        }
        var result=new JsonObject();result.addProperty("profile","iris_separate_ao");result.addProperty("draws","indirect");result.add("blocks",mappings);
        result.add("entities",ids(directives(sources,plan,"entity.properties"),"entity."));result.add("items",ids(directives(sources,plan,"item.properties"),"item."));
        var settings=plan.renderSettings();var hidden=new JsonArray();
        // Iris hides the first two unless a pack asks for them, and the others only on request.
        for(String element:List.of("vignette","underwaterOverlay"))if(!settings.getOrDefault(element,"false").equals("true"))hidden.add(element.equals("vignette")?"vignette":"underwater_overlay");
        for(String element:List.of("sun","moon","weather"))if(settings.getOrDefault(element,"true").split("\\s+")[0].equals("false"))hidden.add(element);
        result.add("hidden",hidden);
        if(Set.of("off","fast","fancy").contains(settings.getOrDefault("clouds","")))result.addProperty("clouds",settings.get("clouds"));
        return result;
    }
    /** As in Iris, a later mapping of the same name replaces an earlier one; names it cannot match are dropped. */
    private static JsonObject ids(Map<String,String> directives,String prefix) {
        var ids=new LinkedHashMap<String,Integer>();
        directives.forEach((key,value)->{
            if(!key.matches(Pattern.quote(prefix)+"[0-9]{1,9}"))return;
            for(String name:value.split("\\s+")) {
                if(name.isEmpty() || name.contains("="))continue;
                if(name.indexOf(':')<0)name="minecraft:"+name;
                if(name.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))ids.put(name,Integer.parseInt(key.substring(prefix.length())));
            }
        });
        var result=new JsonObject();ids.forEach(result::addProperty);return result;
    }
    private static Map<String,String> directives(IrisSources sources,IrisPipelinePlan plan,String file) {
        var selected=new LinkedHashMap<String,String>();
        var logicalLines=new ArrayList<String>();
        var current=new StringBuilder();
        boolean continuing=false;
        for(String raw:new MiniPreprocessor(plan.optionMacros()).processExpanded(sources.text(file).orElse(""))) {
            String stripped=raw.strip();
            if(!continuing && (stripped.isEmpty() || stripped.startsWith("#") || stripped.startsWith("!")))continue;
            if(stripped.endsWith("\\")) {
                current.append(' ').append(stripped,0,stripped.length()-1);
                continuing=true;
            } else {
                current.append(' ').append(stripped);
                logicalLines.add(current.toString().strip());
                current.setLength(0);
                continuing=false;
            }
        }
        if(current.length()>0)logicalLines.add(current.toString().strip());
        for(String text:logicalLines) {
            if(text.isEmpty() || text.startsWith("#") || text.startsWith("!"))continue;
            int eq=text.indexOf('=');
            if(eq<0)continue;
            String key=text.substring(0,eq).strip();
            String val=text.substring(eq+1);
            int hash=val.indexOf('#');
            if(hash>=0)val=val.substring(0,hash);
            selected.merge(key,val.strip(),(a,b)->a+" "+b);
        }
        return selected;
    }
}
