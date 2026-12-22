package com.koper.greenmarine.development.iris;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

/** Lowers Iris shadow directives (PackShadowDirectives) with Iris's own defaults. */
public final class IrisNativeShadow {
    private static final Pattern NUMBER=Pattern.compile("([+-]?)\\s*((?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)[fF]?");
    private IrisNativeShadow() {}

    public static JsonObject lower(IrisPipelinePlan plan,IrisPipelinePlan.World world,JsonArray programs) {
        var constants=new LinkedHashMap<String,String>();
        boolean voxelizes=false;
        for(var program:world.programs())if(program.enabled() && !program.optionalIntegration()) {
            var stages=new ArrayList<IrisPipelinePlan.Stage>(program.stages().values());stages.addAll(program.computes());
            for(var stage:stages)stage.constants().forEach((name,value)->{if(name.toLowerCase(Locale.ROOT).startsWith("shadow") || name.equals("voxelDistance") || name.equals("entityShadowDistanceMul"))constants.put(name,value.expression());});
            if(program.phase()==IrisPipelinePlan.Phase.SHADOW)for(var stage:program.stages().values())
                voxelizes|=stage.kind()==IrisStage.GEOMETRY || Pattern.compile("\\buniform\\b[^;]*\\b[iu]?image[123]D\\b").matcher(stage.preprocessedText()).find();
        }
        if(constants.containsKey("shadowMapFov"))throw new IllegalArgumentException("Perspective shadow maps (shadowMapFov) are not implemented");
        var result=new JsonObject();
        float resolution=number(constants,"shadowMapResolution",1024);
        if(resolution!=Math.rint(resolution))throw new IllegalArgumentException("shadowMapResolution must be an integer");
        result.addProperty("resolution",(int)resolution);
        result.addProperty("distance",number(constants,"shadowDistance",160));
        result.addProperty("near",number(constants,"shadowNearPlane",-100.05f));
        result.addProperty("far",number(constants,"shadowFarPlane",156));
        result.addProperty("interval",number(constants,"shadowIntervalSize",2));
        result.addProperty("renderMultiplier",number(constants,"shadowDistanceRenderMul",-1));
        result.addProperty("voxelDistance",number(constants,"voxelDistance",0));
        result.addProperty("entityMultiplier",number(constants,"entityShadowDistanceMul",1));
        var settings=plan.properties();
        String culling=settings.getOrDefault("shadow.culling","");
        result.addProperty("culling",switch(culling) {
            case "false"->"distance";
            case "true"->"frustum";
            case "reversed"->"safe_zone";
            case ""->voxelizes?"distance":"frustum";
            default->throw new IllegalArgumentException("Unknown shadow.culling "+culling);
        });
        result.addProperty("terrain",flag(settings,"shadowTerrain",true));
        result.addProperty("translucent",flag(settings,"shadowTranslucent",true));
        result.addProperty("entities",flag(settings,"shadowEntities",true));
        result.addProperty("player",flag(settings,"shadowPlayer",false));
        result.addProperty("blockEntities",flag(settings,"shadowBlockEntities",true));
        var colors=new JsonObject();
        for(int i=0;i<2;i++) {
            String name="shadowcolor"+i;var color=new JsonObject();
            color.addProperty("format",IrisNativeResources.format(constants.getOrDefault(name+"Format","RGBA")));
            var clear=new JsonArray();
            String expression=constants.get(name+"ClearColor");
            if(expression==null)for(int c=0;c<4;c++)clear.add(1.0);
            else {
                String[] parts=expression.replaceAll("^\\s*vec4\\s*\\(|\\)\\s*$","").split(",");
                for(int c=0;c<4;c++)clear.add(number(parts[parts.length==1?0:c]));
            }
            color.add("clear",clear);
            color.addProperty("clearEachFrame",!"false".equals(constants.getOrDefault(name+"Clear","true").strip()));
            color.addProperty("linear",!"true".equals(constants.getOrDefault(name+"Nearest","false").strip()));
            colors.add("shadow_color"+i,color);
        }
        result.add("colors",colors);result.add("programs",programs);return result;
    }
    private static boolean flag(Map<String,String> settings,String name,boolean fallback) {
        String value=settings.get(name);
        if(value==null)return fallback;
        if(!value.equals("true") && !value.equals("false"))throw new IllegalArgumentException(name+"="+value);
        return value.equals("true");
    }
    private static float number(Map<String,String> constants,String name,float fallback) {
        String expression=constants.get(name);
        return expression==null?fallback:number(expression);
    }
    private static float number(String expression) {
        var matcher=NUMBER.matcher(expression.strip());
        if(!matcher.matches())throw new IllegalArgumentException("Unsupported shadow constant: "+expression);
        return Float.parseFloat(matcher.group(1)+matcher.group(2));
    }
}
