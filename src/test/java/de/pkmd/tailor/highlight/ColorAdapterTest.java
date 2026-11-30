package de.pkmd.tailor.highlight;

import org.junit.jupiter.api.Test;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorAdapterTest {

    private static final Color DARK = new Oklch(0.25, 0, 0).toColor();
    private static final ColorAdapter ON_LIGHT = new ColorAdapter(Color.WHITE, DARK);
    private static final ColorAdapter ON_DARK = new ColorAdapter(DARK, DARK);

    private static double hueDistance(Color a, Color b) {
        double d = Math.abs(Oklch.of(a).h() - Oklch.of(b).h()) % 360;
        return Math.min(d, 360 - d);
    }

    @Test
    void convertsToOklchAndBack() {
        // OKLab of sRGB red, from Björn Ottosson's reference implementation
        Oklch red = Oklch.of(Color.RED);
        assertEquals(0.62796, red.l(), 1e-4);
        assertEquals(Math.hypot(0.22486, 0.12585), red.c(), 1e-4);
        assertEquals(1, Oklch.of(Color.WHITE).l(), 1e-6);
        assertEquals(0, Oklch.of(Color.WHITE).c(), 1e-6);
        for (int rgb : new int[]{0x000000, 0xFFFFFF, 0x7F7F7F, 0xB00020, 0x2E7D32, 0x1565C0, 0xF9A825, 0xFFCCCC,
                0x46494B, 0x00FFFF}) {
            Color c = new Color(rgb);
            assertEquals(c, Oklch.of(c).toColor(), Integer.toHexString(rgb));
        }
    }

    @Test
    void reducesChromaOfColorsOutsideSrgb() {
        Oklch vivid = new Oklch(0.7, 0.4, 150);
        assertFalse(vivid.inGamut());
        Color c = vivid.toColor();
        Oklch shown = Oklch.of(c);
        assertEquals(0.7, shown.l(), 0.01);
        assertEquals(150, shown.h(), 2);
        assertEquals(vivid.maxChroma(), shown.c(), 0.01);
    }

    @Test
    void measuresContrastAsWcagDoes() {
        assertEquals(21, Oklch.contrast(Color.BLACK, Color.WHITE), 1e-9);
        assertEquals(1, Oklch.contrast(Color.GRAY, Color.GRAY), 1e-9);
        assertEquals(4.54, Oklch.contrast(new Color(0x767676), Color.WHITE), 0.01);
    }

    @Test
    void showsColorsAsChosenOnTheirKindOfBackground() {
        Color red = new Color(0xB00020);
        assertEquals(red, ON_LIGHT.text(red, false));
        assertEquals(red, ON_DARK.text(red, true));
        assertEquals(red, ColorAdapter.NONE.text(red, true));
        assertEquals(red, new ColorAdapter(new Color(0xFDF6E3), DARK).text(red, false)); // a cream background
    }

    @Test
    void darkTextOnLightBecomesLightTextOnDark() {
        for (int rgb : new int[]{0xB00020, 0x2E7D32, 0x1565C0, 0x000000, 0x6A1B9A}) {
            Color c = new Color(rgb);
            Color shown = ON_DARK.text(c, false);
            String what = Integer.toHexString(rgb) + " → " + Integer.toHexString(shown.getRGB() & 0xFFFFFF);
            assertTrue(Oklch.of(shown).l() > Oklch.of(DARK).l(), what);
            double was = Oklch.contrast(c, Color.WHITE);
            double is = Oklch.contrast(shown, DARK);
            assertTrue(is >= Math.min(was, Oklch.contrast(Color.WHITE, DARK)) - 0.05, what + " contrast " + is);
            if (Oklch.of(c).c() > 0.05) {
                assertTrue(hueDistance(c, shown) < 8, what);
            }
        }
    }

    @Test
    void faintTextGetsEnoughContrastOnTheOtherKind() {
        Color yellow = new Color(0xF9A825); // 1.9:1 on white
        assertTrue(Oklch.contrast(ON_LIGHT.text(yellow, false), Color.WHITE) < 2);
        Color onDark = ON_DARK.text(yellow, false);
        assertEquals(ColorAdapter.MIN_TEXT_CONTRAST, Oklch.contrast(onDark, DARK), 0.1);
        Color dimOnDark = new Color(0x5A5A5A);
        assertTrue(Oklch.contrast(ON_LIGHT.text(dimOnDark, true), Color.WHITE) >= ColorAdapter.MIN_TEXT_CONTRAST - 0.1);
    }

    @Test
    void paleBandsOnLightBecomeDimBandsOnDark() {
        Color pale = new Color(0xFFCCCC);
        Color band = ON_DARK.background(pale, false);
        Oklch b = Oklch.of(band);
        assertTrue(b.l() > Oklch.of(DARK).l() && b.l() < 0.45, "lightness " + b.l());
        assertEquals(Oklch.contrast(pale, Color.WHITE), Oklch.contrast(band, DARK), 0.05);
        assertTrue(hueDistance(pale, band) < 10);
        // light text on it stays readable
        assertTrue(Oklch.contrast(ON_DARK.text(new Color(0x550000), false), band) >= 4.5);
    }

    @Test
    void colorsChosenOnDarkComeBackToLight() {
        Color lightRed = new Color(0xFF8A80);
        Color onLight = ON_LIGHT.text(lightRed, true);
        assertTrue(Oklch.of(onLight).l() < 0.65);
        assertTrue(Oklch.contrast(onLight, Color.WHITE) >= Oklch.contrast(lightRed, DARK) - 0.05);
        Color band = ON_LIGHT.background(new Color(0x4A2A2A), true);
        assertTrue(Oklch.of(band).l() > 0.8);
    }

    @Test
    void vividTextStaysVividThereAndBack() {
        for (int rgb : new int[]{0xB00020, 0x1565C0, 0x2E7D32, 0x6A1B9A}) {
            Color c = new Color(rgb);
            Color back = ON_LIGHT.text(ON_DARK.text(c, false), true);
            Oklch o = Oklch.of(c);
            Oklch b = Oklch.of(back);
            String what = Integer.toHexString(rgb) + " → " + Integer.toHexString(back.getRGB() & 0xFFFFFF);
            assertEquals(o.l(), b.l(), 0.03, what);
            assertEquals(o.c(), b.c(), 0.02, what);
            assertTrue(hueDistance(c, back) < 4, what);
        }
    }

    @Test
    void tellsDarkFromLightBackgrounds() {
        assertTrue(ColorAdapter.isDark(DARK));
        assertTrue(ColorAdapter.isDark(new Color(0x46494B)));
        assertFalse(ColorAdapter.isDark(Color.WHITE));
        assertFalse(ColorAdapter.isDark(new Color(0xFDF6E3)));
        assertTrue(ON_DARK.isDark());
        assertFalse(ColorAdapter.NONE.isDark());
    }

    @Test
    void rulesAdaptTheirColorsAndRememberWhereTheyWereChosen() {
        HighlightRule r = new HighlightRule("e", "ERROR", HighlightRule.Scope.LINE, "#550000", "#FFCCCC");
        assertFalse(r.isForegroundOnDark());
        assertEquals(new Color(0xFFCCCC), r.style().background());
        TextStyle dark = r.style(ON_DARK);
        assertTrue(Oklch.of(dark.background()).l() < 0.45);
        assertTrue(Oklch.of(dark.foreground()).l() > 0.7);
        r.setForeground(new Color(0xFFB4AB), true);
        assertTrue(r.copy().isForegroundOnDark());
        assertEquals(new Color(0xFFB4AB), r.style(ON_DARK).foreground());
        r.setForeground(null, true);
        assertFalse(r.isForegroundOnDark());
    }
}
