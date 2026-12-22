package com.koper.greenmarine.api.pack;

import java.util.Locale;
import java.util.Set;

/** Per-attachment blend state matching Iris/Renderpearl factor names. */
public record PackBlend(boolean enabled, String srcColor, String dstColor, String srcAlpha, String dstAlpha) {
    public static final PackBlend OFF = new PackBlend(false, "ONE", "ZERO", "ONE", "ZERO");
    private static final Set<String> FACTORS = Set.of(
        "ZERO", "ONE", "SRC_COLOR", "ONE_MINUS_SRC_COLOR", "DST_COLOR", "ONE_MINUS_DST_COLOR",
        "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "DST_ALPHA", "ONE_MINUS_DST_ALPHA",
        "CONSTANT_COLOR", "ONE_MINUS_CONSTANT_COLOR", "CONSTANT_ALPHA", "ONE_MINUS_CONSTANT_ALPHA",
        "SRC_ALPHA_SATURATE");

    public PackBlend {
        if (enabled) {
            srcColor = requireFactor(srcColor);
            dstColor = requireFactor(dstColor);
            srcAlpha = requireFactor(srcAlpha);
            dstAlpha = requireFactor(dstAlpha);
        } else {
            srcColor = "ONE"; dstColor = "ZERO"; srcAlpha = "ONE"; dstAlpha = "ZERO";
        }
    }

    public static PackBlend parse(String spec) {
        if (spec == null) return OFF;
        String text = spec.strip();
        if (text.equalsIgnoreCase("off") || text.equalsIgnoreCase("false")) return OFF;
        String[] parts = text.split("\\s+");
        if (parts.length == 2) return new PackBlend(true, parts[0], parts[1], parts[0], parts[1]);
        if (parts.length == 4) return new PackBlend(true, parts[0], parts[1], parts[2], parts[3]);
        throw new IllegalArgumentException("Invalid blend specification: " + spec);
    }

    private static String requireFactor(String factor) {
        if (factor == null) throw new IllegalArgumentException("Missing blend factor");
        String norm = factor.strip().toUpperCase(Locale.ROOT);
        if (!FACTORS.contains(norm)) throw new IllegalArgumentException("Unsupported blend factor: " + factor);
        return norm;
    }
}
