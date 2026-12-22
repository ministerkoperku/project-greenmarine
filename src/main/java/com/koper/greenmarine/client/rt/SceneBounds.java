package com.koper.greenmarine.client.rt;

/** Loaded-model scene extent and stable world grid anchor. */
public record SceneBounds(int x, int y, int z) {
    public static final int WIDTH=96, HEIGHT=64;
    private static final int HORIZONTAL_HYSTERESIS=12, VERTICAL_HYSTERESIS=10;
    public static SceneBounds around(int x,int y,int z) {
        // Two sections below and above the camera's: with one below, rising a few blocks dropped the
        // ground out of the traced scene (and its 8-block fade) and every shadow vanished.
        return new SceneBounds(Math.floorDiv(x,16)*16-32,Math.floorDiv(y,16)*16-32,Math.floorDiv(z,16)*16-32);
    }
    /** Keep current bounds until the camera moves far enough from its centre to avoid chunk-border thrashing. */
    public static SceneBounds retarget(SceneBounds current,int x,int y,int z) {
        if(current==null) return around(x,y,z);
        int cx=current.x+WIDTH/2, cy=current.y+HEIGHT/2, cz=current.z+WIDTH/2;
        if(Math.abs(x-cx)<HORIZONTAL_HYSTERESIS && Math.abs(y-cy)<VERTICAL_HYSTERESIS && Math.abs(z-cz)<HORIZONTAL_HYSTERESIS)
            return current;
        return around(x,y,z);
    }
}
