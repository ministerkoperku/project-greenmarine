package com.koper.greenmarine.api.pack;

import com.google.gson.JsonObject;
import java.util.*;

/** A pack-owned directional shadow map: its programs redraw captured terrain from the light. */
public record PackShadow(int resolution,float distance,float near,float far,float interval,float renderMultiplier,float voxelDistance,float entityMultiplier,
                         Culling culling,boolean terrain,boolean translucent,boolean entities,boolean player,boolean blockEntities,
                         Map<String,Color> colors,List<PackProgram> programs) {
    /** SAFE_ZONE keeps everything within voxelDistance and frustum-culls casters beyond it. */
    public enum Culling { DISTANCE, FRUSTUM, SAFE_ZONE }
    public record Color(PackResources.Format format,List<Double> clear,boolean clearEachFrame,boolean linear) {
        public Color {
            Objects.requireNonNull(format);clear=List.copyOf(clear);
            if(clear.size()!=4 || clear.stream().anyMatch(v->!Double.isFinite(v)))throw invalid("colour clear needs four finite components");
            if(PackTarget.integer(format))throw invalid("integer shadow colours are not supported");
        }
    }
    public PackShadow {
        Objects.requireNonNull(culling);colors=Collections.unmodifiableMap(new LinkedHashMap<>(colors));programs=List.copyOf(programs);
        if(resolution<16 || resolution>16384)throw invalid("resolution must be 16..16384");
        for(float value:new float[]{distance,near,far,interval,renderMultiplier,voxelDistance,entityMultiplier})if(!Float.isFinite(value))throw invalid("nonfinite setting");
        if(distance<=0 || far<=near)throw invalid("empty shadow volume");
        for(var name:colors.keySet())if(PackShadowSource.named(name)==null || PackShadowSource.named(name).depth())throw invalid("unknown colour "+name);
        if(programs.isEmpty())throw invalid("at least one program is required");
        var selected=new HashSet<String>();
        for(var program:programs) {
            boolean terrainCaster=program.target()==PackProgram.Target.SHADOW;
            if(program.vertex()==null || !program.stages().isEmpty())throw invalid("programs need exactly vertex and fragment stages");
            if(terrainCaster && (program.pipelines().isEmpty() || !PackTerrain.INDIRECT_PIPELINES.containsAll(program.pipelines())))throw invalid("terrain programs need multidraw terrain selectors");
            if(!terrainCaster && (program.target()!=PackProgram.Target.SHADOW_ENTITY && program.target()!=PackProgram.Target.SHADOW_BLOCK || !program.pipelines().isEmpty() || !selected.add(program.target().name())))
                throw invalid("feature programs need one unselective SHADOW_ENTITY or SHADOW_BLOCK target");
            for(String pipeline:program.pipelines())if(!selected.add(pipeline))throw invalid("overlapping selector "+pipeline);
            for(String output:program.outputs().values())if(!colors.containsKey(output))throw invalid("undeclared colour "+output);
        }
    }
    public PackProgram program(String pipeline) {
        for(var program:programs)if(program.pipelines().contains(pipeline))return program;
        return null;
    }
    /** Entity-format or block-format features, or null when the pack leaves them out of its shadow map. */
    public PackProgram feature(PackProgram.Target target) {
        for(var program:programs)if(program.target()==target)return program;
        return null;
    }
    static PackShadow parse(JsonObject json,List<PackProgram> programs) {
        if(json==null)return null;
        for(String key:json.keySet())if(!Set.of("resolution","distance","near","far","interval","renderMultiplier","voxelDistance","entityMultiplier","culling",
            "terrain","translucent","entities","player","blockEntities","colors","programs").contains(key))throw invalid("unknown key "+key);
        var colors=new LinkedHashMap<String,Color>();
        for(var entry:json.getAsJsonObject("colors").entrySet()) {
            var color=entry.getValue().getAsJsonObject();var clear=new ArrayList<Double>();
            color.getAsJsonArray("clear").forEach(v->clear.add(v.getAsDouble()));
            colors.put(entry.getKey(),new Color(PackResources.Format.valueOf(color.get("format").getAsString().toUpperCase(Locale.ROOT)),clear,
                color.get("clearEachFrame").getAsBoolean(),color.get("linear").getAsBoolean()));
        }
        return new PackShadow(json.get("resolution").getAsBigDecimal().intValueExact(),json.get("distance").getAsFloat(),json.get("near").getAsFloat(),json.get("far").getAsFloat(),
            json.get("interval").getAsFloat(),json.get("renderMultiplier").getAsFloat(),json.get("voxelDistance").getAsFloat(),json.get("entityMultiplier").getAsFloat(),
            Culling.valueOf(json.get("culling").getAsString().toUpperCase(Locale.ROOT)),json.get("terrain").getAsBoolean(),json.get("translucent").getAsBoolean(),
            json.get("entities").getAsBoolean(),json.get("player").getAsBoolean(),json.get("blockEntities").getAsBoolean(),colors,programs);
    }
    private static IllegalArgumentException invalid(String message) {return new IllegalArgumentException("Pack shadow: "+message);}
}
