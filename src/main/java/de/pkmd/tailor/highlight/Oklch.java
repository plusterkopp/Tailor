package de.pkmd.tailor.highlight;

import java.awt.Color;

/**
 * A color in OKLCH: Björn Ottosson's OKLab color space in polar form.
 * <p>
 * Lightness (0 black to 1 white) is perceptually even, and changing it keeps the hue, which HSL
 * does not: a lighter or darker red in OKLCH still looks like the same red. Chroma is the
 * colorfulness, from 0 (gray) to about 0.37 for the most vivid sRGB colors; how much of it a color
 * can have depends on its lightness and hue. Hue is an angle in degrees.
 */
public record Oklch(double l, double c, double h) {

    public static Oklch of(Color color) {
        double r = linear(color.getRed());
        double g = linear(color.getGreen());
        double b = linear(color.getBlue());
        double lm = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double mm = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double sm = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        double l = 0.2104542553 * lm + 0.7936177850 * mm - 0.0040720468 * sm;
        double a = 1.9779984951 * lm - 2.4285922050 * mm + 0.4505937099 * sm;
        double bb = 0.0259040371 * lm + 0.7827717662 * mm - 0.8086757660 * sm;
        double c = Math.hypot(a, bb);
        double h = c < 1e-6 ? 0 : (Math.toDegrees(Math.atan2(bb, a)) + 360) % 360;
        return new Oklch(l, c, h);
    }

    public Oklch withL(double l) {
        return new Oklch(l, c, h);
    }

    public Oklch withC(double c) {
        return new Oklch(l, c, h);
    }

    public Oklch withH(double h) {
        return new Oklch(l, c, h);
    }

    /**
     * The color in sRGB. Colors sRGB cannot show are shown with the chroma reduced until it can,
     * keeping lightness and hue.
     */
    public Color toColor() {
        if (l >= 1) {
            return Color.WHITE;
        }
        if (l <= 0) {
            return Color.BLACK;
        }
        double[] rgb = linearRgb(l, Math.max(0, c), h);
        if (!inGamut(rgb)) {
            rgb = linearRgb(l, maxChroma(), h);
        }
        return new Color(srgb(rgb[0]), srgb(rgb[1]), srgb(rgb[2]));
    }

    /** True if sRGB can show the color without reducing its chroma. */
    public boolean inGamut() {
        return l >= 0 && l <= 1 && inGamut(linearRgb(l, Math.max(0, c), h));
    }

    /** The largest chroma sRGB can show at this lightness and hue. */
    public double maxChroma() {
        if (l <= 0 || l >= 1) {
            return 0;
        }
        double lo = 0;
        double hi = 0.5;
        for (int i = 0; i < 24; i++) {
            double mid = (lo + hi) / 2;
            if (inGamut(linearRgb(l, mid, h))) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** Relative luminance as WCAG 2 defines it: 0 for black to 1 for white. */
    public static double luminance(Color c) {
        return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) + 0.0722 * linear(c.getBlue());
    }

    /**
     * Contrast ratio as WCAG 2 defines it, from 1 (none) to 21 (black on white). Text needs 4.5 to
     * be comfortably readable, 3 at least.
     */
    public static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double[] linearRgb(double l, double c, double h) {
        double a = c * Math.cos(Math.toRadians(h));
        double b = c * Math.sin(Math.toRadians(h));
        double lm = l + 0.3963377774 * a + 0.2158037573 * b;
        double mm = l - 0.1055613458 * a - 0.0638541728 * b;
        double sm = l - 0.0894841775 * a - 1.2914855480 * b;
        double l3 = lm * lm * lm;
        double m3 = mm * mm * mm;
        double s3 = sm * sm * sm;
        return new double[]{
                4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
                -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
                -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3};
    }

    private static boolean inGamut(double[] rgb) {
        for (double v : rgb) {
            if (v < -1e-5 || v > 1 + 1e-5) {
                return false;
            }
        }
        return true;
    }

    private static double linear(int c8) {
        double c = c8 / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int srgb(double linear) {
        double v = Math.max(0, Math.min(1, linear));
        double c = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
        return (int) Math.round(c * 255);
    }
}
