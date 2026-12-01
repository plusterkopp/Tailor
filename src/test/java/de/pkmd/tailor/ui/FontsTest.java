package de.pkmd.tailor.ui;

import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.geom.AffineTransform;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FontsTest {

    @Test
    void typefacesLeaveOutTheWeight() {
        assertEquals("fira sans condensed", Fonts.typeface("Fira Sans Condensed ExtraLight"));
        assertEquals(Fonts.typeface("Fira Sans Condensed"), Fonts.typeface("Fira Sans Condensed Black"));
        assertEquals(Fonts.typeface("Noto Sans ExtraCondensed"), Fonts.typeface("Noto Sans ExtraCondensed SemiBold"));
        assertNotEquals(Fonts.typeface("Noto Sans Condensed"), Fonts.typeface("Noto Sans SemiCondensed"));
        assertEquals(Fonts.typeface("Franklin Gothic Medium Cond"), Fonts.typeface("Franklin Gothic Demi Cond"));
        assertEquals(Fonts.typeface("Segoe UI"), Fonts.typeface("Segoe UI Semilight"));
        assertEquals(Fonts.typeface("Cantarell"), Fonts.typeface("Cantarell Extra Bold"));
        assertEquals(Fonts.typeface("Minion Pro Cond"), Fonts.typeface("Minion Pro SmBd Cond"));
        assertEquals(Fonts.typeface("Myriad Pro SemiCond"), Fonts.typeface("Myriad Pro Light SemiCond"));
        assertEquals("frutiger 47 condensed", Fonts.typeface("Frutiger47-CondensedLight"));
        assertEquals("times new roman", Fonts.typeface("Times New Roman"));
        assertEquals("black", Fonts.typeface("Black"), "a name that is only a weight stays");
    }

    @Test
    void namesSayWhetherTheyAreNarrow() {
        for (String n : List.of("Arial Narrow", "Fira Sans Condensed Light", "Noto Sans SemiCondensed",
                "Myriad Pro SemiCond", "MyriadPro-BoldCond", "Frutiger47-CondensedLight", "Swis721 Cn BT",
                "Fira Sans Compressed", "Bahnschrift SemiBold SemiConden")) {
            assertTrue(Fonts.saysNarrow(n), n);
        }
        for (String n : List.of("Arial", "Segoe UI Semibold", "Condor", "Second Sans", "Encode Sans Expanded")) {
            assertFalse(Fonts.saysNarrow(n), n);
        }
    }

    @Test
    void narrowTypefacesComeInAllTheirWeights() {
        // only the most regular family of each typeface is measured
        Map<String, Double> widths = Map.of("Foo Condensed", 21.0, "Bar", 25.0, "Baz Narrow", 26.0,
                "Squiggle Condensed", Double.POSITIVE_INFINITY, "Lite Sans Medium", 23.0);
        List<String> families = List.of("Foo Condensed Light", "Foo Condensed", "Foo Condensed Black",
                "Bar Light", "Bar", "Bar Black", "Baz Narrow", "Baz Narrow Bold", "Squiggle Condensed",
                "Lite Sans Light", "Lite Sans Medium");
        Set<String> narrow = Fonts.narrow(families, f -> {
            Double w = widths.get(f);
            assertNotNull(w, f + " measured");
            return w;
        });
        assertEquals(Set.of("Foo Condensed Light", "Foo Condensed", "Foo Condensed Black", "Baz Narrow",
                "Baz Narrow Bold", "Lite Sans Light", "Lite Sans Medium"), narrow);
    }

    @Test
    void widthIsInHeightsOfTheXWhateverTheSize() {
        Font dialog = new Font(Font.DIALOG, Font.PLAIN, 100);
        double w = Fonts.width(dialog);
        assertTrue(w > Fonts.NARROW && w < 30, "Dialog: " + w);
        assertEquals(w, Fonts.width(dialog.deriveFont(40f)), 0.5);
        double squeezed = Fonts.width(dialog.deriveFont(AffineTransform.getScaleInstance(0.75, 1)));
        assertEquals(0.75 * w, squeezed, 0.5);
        assertTrue(squeezed < Fonts.NARROW, "squeezed: " + squeezed);
    }

    @Test
    void lettersOffTheBaselineAreNotOrdinary() {
        Font dialog = new Font(Font.DIALOG, Font.PLAIN, 100);
        assertEquals(Double.POSITIVE_INFINITY, Fonts.width(dialog.deriveFont(AffineTransform.getScaleInstance(1, -1))));
        assertEquals(Double.POSITIVE_INFINITY, Fonts.width(dialog.deriveFont(AffineTransform.getTranslateInstance(0, 20))));
    }

    @Test
    void javaShowsItsOwnFontsButNotMadeUpOnes() {
        assertTrue(Fonts.shows(Font.DIALOG));
        assertTrue(Fonts.shows(Font.MONOSPACED));
        assertFalse(Fonts.shows("No Such Font 4711"), "Java would show Dialog instead");
        assertTrue(Fonts.shown().contains(Font.DIALOG));
        assertTrue(Fonts.shown().containsAll(Fonts.narrow()));
    }
}
