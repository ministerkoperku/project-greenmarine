package com.koper.greenmarine.api.pack;

/** Renderer-owned shadow map and optional empty-volume sources for Iris compatibility and RT shadow integration. */
public enum PackShadowSource {
    SHADOW_DEPTH0("shadow_depth0", true, 2),
    SHADOW_DEPTH1("shadow_depth1", true, 2),
    SHADOW_COLOR0("shadow_color0", false, 2),
    SHADOW_COLOR1("shadow_color1", false, 2),
    EMPTY_3D("empty_3d", false, 3);

    private static final PackShadowSource[] VALUES = values();
    private final String source;
    private final boolean depth;
    private final int dimensions;

    PackShadowSource(String source, boolean depth, int dimensions) {
        this.source = source;
        this.depth = depth;
        this.dimensions = dimensions;
    }

    public String source() { return source; }
    public boolean depth() { return depth; }
    public int dimensions() { return dimensions; }

    public static PackShadowSource named(String name) {
        for (var value : VALUES) if (value.source.equals(name)) return value;
        return null;
    }
}
