package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.ColorAdapter;
import de.pkmd.tailor.highlight.Oklch;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;

/**
 * The colors that show which file a line of a merged log comes from: a pale tint behind its time
 * stamp and a stronger stripe at the edge of the gutter. All are equally light and only slightly
 * colored, a little darker than the background on light ones and a little lighter on dark ones;
 * the hues follow one another so that the files listed next to each other differ most, and keep
 * clear of the red and yellow of error and warning lines where there are few files.
 */
final class OriginColors {

    /** OKLCH hues: blue, green, lavender, teal, sand, rose, then those in between. */
    private static final double[] HUES = {250, 150, 310, 200, 75, 20, 280, 120, 340, 225, 100, 50};
    private static final double TINT_CHROMA = 0.045;
    private static final double STRIPE_CHROMA = 0.085;

    private record Key(int background, int index, boolean stripe) {
    }

    private static final Map<Key, Color> CACHE = new HashMap<>();

    private OriginColors() {
    }

    /** Hue of the file at {@code index}; after the twelve hues they repeat, shifted a little. */
    static double hue(int index) {
        return HUES[index % HUES.length] + 13.0 * (index / HUES.length);
    }

    /** The tint behind the time stamps of the file at {@code index}, on {@code background}. */
    static Color tint(int index, Color background) {
        return color(index, background, false);
    }

    /** The stripe in the gutter for the file at {@code index}, on a view with {@code background}. */
    static Color stripe(int index, Color background) {
        return color(index, background, true);
    }

    private static synchronized Color color(int index, Color background, boolean stripe) {
        return CACHE.computeIfAbsent(new Key(background.getRGB(), index, stripe), k -> {
            double bg = Oklch.of(background).l();
            boolean dark = ColorAdapter.isDark(background);
            double l = dark ? bg + (stripe ? 0.25 : 0.10) : bg - (stripe ? 0.21 : 0.07);
            double c = stripe ? STRIPE_CHROMA : TINT_CHROMA;
            return new Oklch(Math.clamp(l, 0.05, 0.97), c, hue(index)).toColor();
        });
    }

    /** "#rrggbb", for colors in HTML tooltips. */
    static String hex(Color c) {
        return String.format("#%06x", c.getRGB() & 0xFFFFFF);
    }
}
