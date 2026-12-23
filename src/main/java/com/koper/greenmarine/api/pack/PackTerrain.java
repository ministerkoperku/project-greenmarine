package com.koper.greenmarine.api.pack;

import com.google.gson.*;
import java.util.*;

/** Ordered, immutable vanilla block-state material rules for captured Iris terrain. */
public final class PackTerrain {
    public static final Set<String> PIPELINES=Set.of("minecraft:pipeline/solid_terrain","minecraft:pipeline/cutout_terrain","minecraft:pipeline/translucent_terrain");
    /** Indirect draws: the section comes from instance attributes, records from a mirror of the host vertex heap. */
    public static final Set<String> INDIRECT_PIPELINES=Set.of("minecraft:pipeline/solid_terrain_multidraw","minecraft:pipeline/cutout_terrain_multidraw","minecraft:pipeline/translucent_terrain_multidraw");
    public static final PackTerrain NONE=new PackTerrain(false,Map.of());
    public record Rule(String block,Map<String,String> properties,int id) {
        public Rule {properties=Map.copyOf(properties);}
        boolean matches(Map<String,String> state) {
            return properties.entrySet().stream().allMatch(e->e.getValue().equals(state.get(e.getKey())));
        }
    }
    /** Vanilla elements a pack can replace with its own. */
    public enum Element { VIGNETTE, UNDERWATER_OVERLAY, SUN, MOON, WEATHER }
    private final Set<Element> hidden;
    private final String clouds;
    private final boolean enabled,indirect;
    private final Map<String,Integer> entities,items;
    private final Map<String,Integer> blocks;
    private final Map<String,List<Rule>> byBlock;
    public PackTerrain(boolean enabled,Map<String,Integer> blocks) {this(enabled,false,blocks);}
    public PackTerrain(boolean enabled,boolean indirect,Map<String,Integer> blocks) {this(enabled,indirect,blocks,null,null);}
    /** Entity and item IDs are null for packs whose feature programs expect untagged host vertices. */
    public PackTerrain(boolean enabled,boolean indirect,Map<String,Integer> blocks,Map<String,Integer> entities,Map<String,Integer> items) {this(enabled,indirect,blocks,entities,items,Set.of(),null);}
    public PackTerrain(boolean enabled,boolean indirect,Map<String,Integer> blocks,Map<String,Integer> entities,Map<String,Integer> items,Set<Element> hidden,String clouds) {
        this.hidden=Set.copyOf(hidden);
        if(clouds!=null && !Set.of("off","fast","fancy").contains(clouds))throw invalid("Unknown clouds mode: "+clouds);
        this.clouds=clouds;
        if((entities==null)!=(items==null) || !enabled && entities!=null)throw invalid("Entity and item IDs come together with a terrain profile");
        this.entities=entities==null?null:Map.copyOf(entities);this.items=items==null?null:Map.copyOf(items);
        if(blocks.size()>65536 || !enabled&&!blocks.isEmpty())throw invalid("Invalid terrain mapping count/profile");
        this.enabled=enabled;this.indirect=indirect;this.blocks=Collections.unmodifiableMap(new LinkedHashMap<>(blocks));
        var index=new LinkedHashMap<String,List<Rule>>();
        this.blocks.forEach((selector,id)->{
            if(id==null)throw invalid("Null material ID");
            var rule=parseRule(selector,id);index.computeIfAbsent(rule.block(),key->new ArrayList<>()).add(rule);
        });
        var snapshot=new HashMap<String,List<Rule>>();index.forEach((block,rules)->snapshot.put(block,List.copyOf(rules)));
        byBlock=Map.copyOf(snapshot);
    }
    public boolean enabled(){return enabled;}
    public boolean hides(Element element){return hidden.contains(element);}
    /** "off", "fast" or "fancy"; null keeps the player's setting. */
    public String clouds(){return clouds;}
    /** Feature programs decode entity, block-entity and item IDs from their vertices. */
    public boolean tagsFeatures(){return entities!=null;}
    public int entityId(String entity){return entities.getOrDefault(entity,-1);}
    public int itemId(String item){return items.getOrDefault(item,-1);}
    public boolean hasEntity(String entity){return entities.containsKey(entity);}
    public boolean indirect(){return indirect;}
    public Set<String> pipelines(){return indirect?INDIRECT_PIPELINES:PIPELINES;}
    public Map<String,Integer> blocks(){return blocks;}
    public boolean hasBlock(String block){return byBlock.containsKey(block);}
    public int materialId(String block,Map<String,String> properties) {
        for(var rule:byBlock.getOrDefault(block,List.of()))if(rule.matches(properties))return rule.id();
        return -1;
    }
    /** Native selectors have explicit namespaces and colon-separated exact state predicates. */
    public static Rule parseRule(String selector,int id) {
        if(selector==null || selector.length()>1024)throw invalid("Invalid block selector");
        String[] parts=selector.split(":",-1);
        if(parts.length<2)throw invalid("Block selector requires an explicit namespace: "+selector);
        String block=parts[0]+":"+parts[1];ShaderPack.requireId(block);
        var properties=new LinkedHashMap<String,String>();
        for(int i=2;i<parts.length;i++) {
            String[] pair=parts[i].split("=",-1);
            if(pair.length!=2 || !pair[0].matches("[a-z0-9_]+") || !pair[1].matches("[a-z0-9_-]+")
                || properties.putIfAbsent(pair[0],pair[1])!=null)throw invalid("Invalid block-state predicate: "+selector);
        }
        return new Rule(block,properties,id);
    }
    public static PackTerrain parse(JsonObject object) {
        if(object==null)return NONE;
        for(String key:object.keySet())if(!Set.of("profile","blocks","draws","entities","items","hidden","clouds").contains(key))throw invalid("Unknown terrain key: "+key);
        var profile=object.get("profile");
        if(profile==null || !profile.isJsonPrimitive() || !profile.getAsJsonPrimitive().isString()
            || !profile.getAsString().equals("iris_separate_ao"))throw invalid("Unknown terrain profile");
        var blocks=object.has("blocks")?ids(object,"blocks"):new LinkedHashMap<String,Integer>();
        var entities=object.has("entities")?ids(object,"entities"):null;var items=object.has("items")?ids(object,"items"):null;
        String draws=object.has("draws")?object.get("draws").getAsString():"separate";
        if(!draws.equals("separate") && !draws.equals("indirect"))throw invalid("Unknown draws mode: "+draws);
        var hidden=EnumSet.noneOf(Element.class);
        if(object.has("hidden"))for(var element:object.getAsJsonArray("hidden"))try {hidden.add(Element.valueOf(element.getAsString().toUpperCase(Locale.ROOT)));}
            catch(IllegalArgumentException unknown) {throw invalid("Unknown vanilla element: "+element);}
        return new PackTerrain(true,draws.equals("indirect"),blocks,entities,items,hidden,object.has("clouds")?object.get("clouds").getAsString():null);
    }
    private static Map<String,Integer> ids(JsonObject object,String key) {
        if(!object.get(key).isJsonObject())throw invalid(key+" must be an object");
        var result=new LinkedHashMap<String,Integer>();
        for(var entry:object.getAsJsonObject(key).entrySet())try {
            var value=entry.getValue();
            if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())throw invalid("Material IDs must be integers");
            result.put(entry.getKey(),value.getAsBigDecimal().intValueExact());
        }catch(ArithmeticException failure){throw invalid("Material ID outside signed 32-bit integer range");}
        return result;
    }
    private static IllegalArgumentException invalid(String message){return new IllegalArgumentException("Pack terrain: "+message);}
}
