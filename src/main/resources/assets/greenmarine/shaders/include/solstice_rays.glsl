#ifndef GREENMARINE_SOLSTICE_RAYS
#define GREENMARINE_SOLSTICE_RAYS
#include <greenmarine:surface.glsl>
#include <greenmarine:reflection_policy.glsl>
#include <greenmarine:rays.glsl>
#include <greenmarine:surface_rays.glsl>
#include <greenmarine:surface_extra.glsl>
float solRayCoverage(vec3 position) {
    vec3 edge=min(position-RayBoundsMin.xyz,RayBoundsMax.xyz-position);
    float boxFade=smoothstep(0.0,10.0,min(edge.x,min(edge.y,edge.z)));
    // Smooth radial fade inside SceneBounds guarantees shifting the RT box never snaps shadows.
    vec3 rel=position-SurfaceEye.xyz;
    float horizFade=1.0-smoothstep(26.0,36.0,length(rel.xz));
    float vertFade=1.0-smoothstep(16.0,22.0,abs(rel.y));
    return boxFade*horizFade*vertFade;
}
// Match each reduced ray texel to the full-resolution capture texel that produced it.
bool solSurfaceRays(vec2 uv,vec4 surface,vec4 material,bool needLighting,out vec4 lighting,out vec4 reflection,out float support,out float occlusion) {
    lighting=vec4(0);reflection=vec4(0);support=0.0;occlusion=1.0;float occlusionSum=0.0;
    if(!marineSurfaceRayReady()) return false;
    ivec2 outputSize=textureSize(RayReflection,0),captureSize=textureSize(MarineSurfaceNormalDepth,0);
    ivec2 first=ivec2(marineReflectionBase(uv.x,outputSize.x,captureSize.x),marineReflectionBase(uv.y,outputSize.y,captureSize.y));
    vec2 fraction=vec2(marineReflectionFraction(uv.x,first.x,outputSize.x,captureSize.x),
        marineReflectionFraction(uv.y,first.y,outputSize.y,captureSize.y));
    vec3 position=marineRelativeWorldPosition(uv,surface.w);
    vec3 eyeDelta=position-SurfaceEye.xyz;
    float eyeDistance=length(eyeDelta);
    float incidence=abs(dot(surface.xyz,eyeDelta))/max(eyeDistance,.00001);
    float total=0.0,lightingTotal=0.0,shadowTotal=0.0,footprint=0.0,lightingFootprint=0.0;vec4 reflectedSum=vec4(0);
    float shadowSum=0.0;
    float surfaceClass=floor(material.a+.0001);
    bool needReflection=marineNeedsSurfaceReflection(surfaceClass);
    float radius=marineQualityReflectionRadius(fract(material.a)*2.0,surfaceClass,Context.y);
    // Wider edge-aware gather for GI/AO smooths bounce light and contact occlusion across flat planes,
    // while sun shadow reconstruction stays tight and crisp.
    float lightingRadius=Context.y>=2.5?2.8:(Context.y>=1.5?2.0:1.25);
    float shadowRadius=1.05;
    float gatherRadius=needLighting?max(radius,lightingRadius):radius;
    int start=gatherRadius>2.001?-2:(gatherRadius>1.001?-1:0);
    int end=gatherRadius>2.001?4:(gatherRadius>1.001?3:2);
    for(int y=start;y<end;y++) for(int x=start;x<end;x++) {
        float weight=marineReflectionTapWeight(float(x)-fraction.x,radius)*marineReflectionTapWeight(float(y)-fraction.y,radius);
        float lightWeight=marineReflectionTapWeight(float(x)-fraction.x,lightingRadius)*marineReflectionTapWeight(float(y)-fraction.y,lightingRadius);
        float shadowWeight=marineReflectionTapWeight(float(x)-fraction.x,shadowRadius)*marineReflectionTapWeight(float(y)-fraction.y,shadowRadius);
        if(weight<=.00001 && (!needLighting || lightWeight<=.00001)) continue;
        footprint+=weight;lightingFootprint+=lightWeight;
        ivec2 texel=clamp(first+ivec2(x,y),ivec2(0),outputSize-1);
        ivec2 captured=ivec2(marineCaptureCoordinate(texel.x,outputSize.x,captureSize.x),
            marineCaptureCoordinate(texel.y,outputSize.y,captureSize.y));
        vec4 source=texelFetch(MarineSurfaceNormalDepth,captured,0);
        if(source.w<=1e-6 || dot(source.xyz,surface.xyz)<.95) continue;
        vec2 sourceUV=(vec2(captured)+.5)/vec2(captureSize);
        vec3 sourcePosition=marineRelativeWorldPosition(sourceUV,source.w);
        vec3 delta=sourcePosition-position;
        if(!marineReflectionFootprintMatches(dot(delta,surface.xyz),length(delta),eyeDistance,float(min(captureSize.x,captureSize.y)),incidence)) continue;
        if(needLighting) {
            // Lighting follows geometry, not albedo/material class. Coplanar grass,
            // stone and PBR texels must not punch holes into the shadow reconstruction.
            if(lightWeight>0.0) {
                vec4 sampledLight=texelFetch(RaySurfaceLighting,texel,0);
                lighting+=sampledLight*lightWeight;
                occlusionSum+=marineSurfaceOcclusion(texelFetch(RaySurfaceExtra,texel,0))*lightWeight;
                if(shadowWeight>0.0) {
                    shadowSum+=sampledLight.a*shadowWeight;
                    shadowTotal+=shadowWeight;
                }
            }
            lightingTotal+=lightWeight;
        }
        if(needReflection) {
            vec4 sourceMaterial=texelFetch(MarineSurfaceAlbedo,captured,0);
            if(floor(sourceMaterial.a+.0001)!=floor(material.a+.0001)
                || abs(sourceMaterial.a-material.a)>.08) continue;
            vec4 hit=texelFetch(RayReflection,texel,0);
            reflectedSum+=vec4(hit.rgb*hit.a,hit.a)*weight;
        }
        total+=weight;
    }
    if(needLighting && lightingTotal<.00001) {
        // On 1-pixel block corners/edges where every tent tap failed the strict plane test,
        // fall back to the nearest normal-compatible RT texel instead of leaking full fallback sun.
        ivec2 nearest=clamp(ivec2(floor(uv*vec2(outputSize))),ivec2(0),outputSize-1);
        ivec2 nearestCap=ivec2(marineCaptureCoordinate(nearest.x,outputSize.x,captureSize.x),
            marineCaptureCoordinate(nearest.y,outputSize.y,captureSize.y));
        vec4 nearestSrc=texelFetch(MarineSurfaceNormalDepth,nearestCap,0);
        if(nearestSrc.w>1e-6 && dot(nearestSrc.xyz,surface.xyz)>.7) {
            lighting=texelFetch(RaySurfaceLighting,nearest,0);
            occlusion=marineSurfaceOcclusion(texelFetch(RaySurfaceExtra,nearest,0));
            support=1.0;
            return true;
        }
        return false;
    }
    if(!needLighting && total<.00001) return false;
    if(needLighting) {
        lighting/=lightingTotal;
        if(shadowTotal>.00001) lighting.a=shadowSum/shadowTotal;
        occlusion=occlusionSum/lightingTotal;
    }
    // Rejected taps from another face are not missing shadow visibility. Renormalize
    // valid lighting on this plane; fading to an unshadowed lightmap drew bright seams.
    support=needLighting?1.0:marineSampleCoverage(total,footprint);
    // Keep reflection confidence independent of the wider lighting footprint. The
    // caller multiplies reflection alpha by support when composing native coverage.
    float reflectionCoverage=marineSampleCoverage(total,footprint);
    reflection=vec4(reflectedSum.a>.00001?reflectedSum.rgb/reflectedSum.a:vec3(0),
        total>.00001 && support>.00001?reflectedSum.a/total*reflectionCoverage/support:0.0);
    return true;
}
bool solSurfaceRays(vec2 uv,vec4 surface,vec4 material,bool needLighting,out vec4 lighting,out vec4 reflection,out float support) {
    float occlusion;
    return solSurfaceRays(uv,surface,material,needLighting,lighting,reflection,support,occlusion);
}
// Preserve the original include API; legacy callers receive faded hit validity.
bool solSurfaceRays(vec2 uv,vec4 surface,vec4 material,bool needLighting,out vec4 lighting,out vec4 reflection) {
    float support;
    bool ready=solSurfaceRays(uv,surface,material,needLighting,lighting,reflection,support);
    reflection.a*=support;
    return ready;
}
#endif
