package de.pkmd.tailor.highlight;

import java.awt.Color;
import java.util.function.DoubleFunction;

/**
 * Adapts highlight colors to the background they are shown on.
 * <p>
 * Every color is chosen on a light or on a dark background. Shown on the other kind, it keeps its
 * OKLCH hue and gets the OKLCH lightness at which it stands out from the background as much as it
 * did where it was chosen (in WCAG contrast), on the other side: dark text on light becomes light
 * text on dark, a pale band on light a dim band on dark. Text gets at least
 * {@value #MIN_TEXT_CONTRAST}:1 there, so it is readable even if it was chosen fainter. Text keeps
 * how colorful it is compared to the most sRGB has at its lightness, so a vivid red stays vivid
 * both ways although light colors cannot be as colorful as darker ones; backgrounds keep their
 * chroma, so pale bands stay muted. On the kind of background it was chosen on, a color is shown
 * as chosen.
 *
 * @param shownOn       the background colors are shown on; null shows them all as chosen
 * @param darkReference the background colors chosen on dark were chosen on; those chosen on light
 *                      were chosen on {@link #LIGHT_REFERENCE}
 */
public record ColorAdapter(Color shownOn, Color darkReference) {

    public static final Color LIGHT_REFERENCE = Color.WHITE;
    /** Contrast text gets at least on the other kind of background. */
    public static final double MIN_TEXT_CONTRAST = 4.5;
    /** Contrast a background gets at least on the other kind of background, so it can still be seen. */
    public static final double MIN_BACKGROUND_CONTRAST = 1.12;
    /** Shows all colors as chosen. */
    public static final ColorAdapter NONE = new ColorAdapter(null, null);

    /** True for a background on which white text has more contrast than black text. */
    public static boolean isDark(Color background) {
        return Oklch.contrast(background, Color.WHITE) > Oklch.contrast(background, Color.BLACK);
    }

    /** True if colors are shown on a dark background. */
    public boolean isDark() {
        return shownOn != null && isDark(shownOn);
    }

    /** The background colors chosen on dark, or on light, were chosen on. */
    public Color reference(boolean dark) {
        return dark ? darkReference : LIGHT_REFERENCE;
    }

    /** Text color {@code c}, chosen on a dark or a light background, as shown here. */
    public Color text(Color c, boolean chosenOnDark) {
        if (c == null || shownOn == null) {
            return c;
        }
        return adapt(c, reference(chosenOnDark), shownOn, MIN_TEXT_CONTRAST, true);
    }

    /** Background color {@code c}, chosen on a dark or a light background, as shown here. */
    public Color background(Color c, boolean chosenOnDark) {
        if (c == null || shownOn == null) {
            return c;
        }
        return adapt(c, reference(chosenOnDark), shownOn, MIN_BACKGROUND_CONTRAST, false);
    }

    /**
     * {@code c}, chosen on {@code from}, for showing on {@code to}.
     *
     * @param relativeChroma keep the chroma relative to the most sRGB has at the lightness, rather
     *                       than the chroma itself
     */
    static Color adapt(Color c, Color from, Color to, double minContrast, boolean relativeChroma) {
        if (isDark(from) == isDark(to)) {
            return c;
        }
        double target = Math.max(Oklch.contrast(c, from), minContrast);
        boolean lighter = Oklch.luminance(c) <= Oklch.luminance(from);
        Oklch o = Oklch.of(c);
        DoubleFunction<Oklch> at = o::withL;
        if (relativeChroma) {
            double max = o.maxChroma();
            double colorful = max <= 0 ? 0 : Math.min(1, o.c() / max);
            at = l -> {
                Oklch x = o.withL(l);
                return x.withC(colorful * x.maxChroma());
            };
        }
        return withContrast(at, to, target, lighter);
    }

    /**
     * The color {@code at} gives for the lightness that gives it contrast {@code target} to
     * {@code background}, being lighter or darker than it; if none gives that much, the one giving
     * the most.
     */
    static Color withContrast(DoubleFunction<Oklch> at, Color background, double target, boolean lighter) {
        double near = Oklch.of(background).l();
        double far = lighter ? 1 : 0;
        Color most = at.apply(far).toColor();
        if (Oklch.contrast(most, background) <= target) {
            return most;
        }
        for (int i = 0; i < 30; i++) {
            double mid = (near + far) / 2;
            if (Oklch.contrast(at.apply(mid).toColor(), background) < target) {
                near = mid;
            } else {
                far = mid;
            }
        }
        return at.apply(far).toColor();
    }
}
