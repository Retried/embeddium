package me.jellysquid.mods.sodium.client.util.color;

/**
 * Embeddium: the location this class had before Sodium 0.5 (and still has in the official Embeddium for 1.19.2). Kept
 * for mods built against it, e.g. Fusion. Embeddium itself uses {@link net.caffeinemc.mods.sodium.api.util.ColorARGB}.
 */
@Deprecated
public class ColorARGB {
    public static int pack(int r, int g, int b, int a) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.pack(r, g, b, a);
    }

    public static int unpackAlpha(int color) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.unpackAlpha(color);
    }

    public static int unpackRed(int color) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.unpackRed(color);
    }

    public static int unpackGreen(int color) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.unpackGreen(color);
    }

    public static int unpackBlue(int color) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.unpackBlue(color);
    }

    public static int toABGR(int color, int alpha) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.toABGR(color, alpha);
    }

    public static int toABGR(int color) {
        return net.caffeinemc.mods.sodium.api.util.ColorARGB.toABGR(color);
    }
}
