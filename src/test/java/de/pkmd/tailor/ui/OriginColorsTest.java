package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Oklch;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OriginColorsTest {

    private static final Color LIGHT = Color.WHITE;
    private static final Color DARK = new Color(0x1E1F22);

    @Test
    void theFirstFilesGetDifferentHuesTheNeighboursMost() {
        Set<Double> hues = new HashSet<>();
        for (int i = 0; i < 24; i++) {
            hues.add(OriginColors.hue(i) % 360);
        }
        assertEquals(24, hues.size());
        for (int i = 0; i < 5; i++) {
            double d = Math.abs(OriginColors.hue(i) - OriginColors.hue(i + 1)) % 360;
            assertTrue(Math.min(d, 360 - d) >= 50, "files " + i + " and " + (i + 1) + " too alike");
        }
    }

    @Test
    void tintsAreMutedAndEquallyLight() {
        for (Color bg : new Color[]{LIGHT, DARK}) {
            double l = Oklch.of(bg).l();
            Set<Integer> rgb = new HashSet<>();
            for (int i = 0; i < 12; i++) {
                Oklch tint = Oklch.of(OriginColors.tint(i, bg));
                Oklch stripe = Oklch.of(OriginColors.stripe(i, bg));
                rgb.add(OriginColors.tint(i, bg).getRGB());
                assertTrue(tint.c() < 0.06, "tint " + i + " not muted: " + tint);
                assertTrue(stripe.c() < 0.11, "stripe " + i + " not muted: " + stripe);
                double dt = Math.abs(tint.l() - l);
                double ds = Math.abs(stripe.l() - l);
                assertTrue(dt > 0.03 && dt < 0.13, "tint " + i + " lightness " + tint.l() + " on " + l);
                assertTrue(ds > dt, "stripe " + i + " not stronger than the tint");
                if (bg == LIGHT) {
                    assertTrue(tint.l() < l, "darker than a light background");
                } else {
                    assertTrue(tint.l() > l, "lighter than a dark background");
                }
            }
            assertEquals(12, rgb.size(), "distinct tints");
        }
    }

    @Test
    void hexForTooltips() {
        assertEquals("#0a0b0c", OriginColors.hex(new Color(10, 11, 12)));
    }
}
