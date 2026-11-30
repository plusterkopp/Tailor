package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.ColorAdapter;
import de.pkmd.tailor.highlight.Oklch;
import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViewConfigTest {

    @AfterAll
    static void restoreTheme() {
        Themes.apply("Light");
    }

    @Test
    void darkThemesGetTheDarkBackgroundOfTheSettings() {
        Settings s = new Settings();
        Themes.apply("Dark");
        for (int l : new int[]{0, 12, 25, 50}) {
            s.darkBackgroundLightness = l;
            ViewConfig cfg = ViewConfig.from(s);
            assertEquals(l / 100.0, Oklch.of(cfg.background()).l(), 0.01, l + " %");
            assertTrue(cfg.colors().isDark());
        }
        s.textBackground = "#102030";
        assertEquals(new Color(0x102030), ViewConfig.from(s).background());
    }

    @Test
    void lightThemesKeepTheirBackgroundAndPreviewTheDarkOne() {
        Settings s = new Settings();
        s.darkBackgroundLightness = 18;
        Themes.apply("Light");
        ViewConfig cfg = ViewConfig.from(s);
        assertEquals(Color.WHITE, cfg.background());
        assertFalse(cfg.colors().isDark());
        ViewConfig dark = ViewConfig.darkPreview(s);
        assertEquals(0.18, Oklch.of(dark.background()).l(), 0.01);
        assertTrue(ColorAdapter.isDark(dark.background()));
        assertTrue(Oklch.contrast(dark.foreground(), dark.background()) > 7);
    }
}
