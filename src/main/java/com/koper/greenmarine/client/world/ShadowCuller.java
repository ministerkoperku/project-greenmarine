package com.koper.greenmarine.client.world;

import com.koper.greenmarine.api.pack.PackShadow;
import org.joml.*;
import java.util.*;

/** Camera-relative caster test: the distance box, and the view volume swept towards the light. */
final class ShadowCuller {
    private final float distance,safe;
    private final float[] planes;

    /** @param distance infinite when the pack leaves the caster distance to the render distance
     *  @param light unit direction towards the light */
    ShadowCuller(PackShadow.Culling mode,float distance,float voxelDistance,Matrix4fc glViewProjection,Vector3fc light) {
        this.distance=distance;safe=mode==PackShadow.Culling.SAFE_ZONE?voxelDistance:0;
        planes=mode==PackShadow.Culling.DISTANCE?new float[0]:sweep(glViewProjection,light);
    }
    static float casterDistance(PackShadow shadow) {
        return shadow.renderMultiplier()<0?Float.POSITIVE_INFINITY:shadow.distance()*shadow.renderMultiplier();
    }
    boolean visible(float x0,float y0,float z0,float x1,float y1,float z1) {
        if(x1<-distance || x0>distance || y1<-distance || y0>distance || z1<-distance || z0>distance)return false;
        if(safe>0 && x1>=-safe && x0<=safe && y1>=-safe && y0<=safe && z1>=-safe && z0<=safe)return true;
        for(int i=0;i<planes.length;i+=4) {
            float a=planes[i],b=planes[i+1],c=planes[i+2];
            if(a*(a>0?x1:x0)+b*(b>0?y1:y0)+c*(c>0?z1:z0)+planes[i+3]<0)return false;
        }
        return true;
    }
    /** A caster at c darkens c-t*light. Planes facing the light bound every caster; the others only through silhouettes. */
    private static float[] sweep(Matrix4fc matrix,Vector3fc light) {
        var faces=new Vector4f[6];
        for(int i=0;i<6;i++) {
            var row=matrix.getRow(3,new Vector4f());var axis=matrix.getRow(i/2,new Vector4f());
            faces[i]=i%2==0?row.add(axis):row.sub(axis);
            faces[i].div((float)java.lang.Math.sqrt(faces[i].x*faces[i].x+faces[i].y*faces[i].y+faces[i].z*faces[i].z));
        }
        var inverse=new Matrix4f(matrix).invert();var center=new Vector3f();
        for(int i=0;i<8;i++)center.add(inverse.transformProject(new Vector3f((i&1)*2-1,(i&2)-1,(i&4)/2-1)));
        center.div(8);
        var kept=new ArrayList<Vector4f>();
        for(int i=0;i<6;i++) {
            if(facing(faces[i],light)<0)continue;
            kept.add(faces[i]);
            for(int k=0;k<6;k++)if(k/2!=i/2 && facing(faces[k],light)<0) {
                var na=new Vector3f(faces[i].x,faces[i].y,faces[i].z);var nb=new Vector3f(faces[k].x,faces[k].y,faces[k].z);
                var edge=na.cross(nb,new Vector3f());float length=edge.lengthSquared();
                if(length<1e-8f)continue;
                var normal=edge.cross(light,new Vector3f());
                if(normal.lengthSquared()<1e-10f)continue;
                normal.normalize();
                // Point shared by both planes, on the edge.
                var point=nb.cross(edge,new Vector3f()).mul(-faces[i].w).add(edge.cross(na,new Vector3f()).mul(-faces[k].w)).div(length);
                float offset=-normal.dot(point);
                if(normal.dot(center)+offset<0) {normal.negate();offset=-offset;}
                kept.add(new Vector4f(normal,offset));
            }
        }
        var result=new float[kept.size()*4];
        for(int i=0;i<kept.size();i++) {var p=kept.get(i);result[i*4]=p.x;result[i*4+1]=p.y;result[i*4+2]=p.z;result[i*4+3]=p.w;}
        return result;
    }
    private static float facing(Vector4f plane,Vector3fc light) {return plane.x*light.x()+plane.y*light.y()+plane.z*light.z();}
}
