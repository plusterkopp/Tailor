package de.pkmd.tailor.ui;

import com.formdev.flatlaf.util.UIScale;
import de.pkmd.tailor.highlight.Oklch;
import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HintTest {

    @AfterAll
    static void restoreTheme() {
        Themes.apply("Light");
    }

    @Test
    void hintsAreLegibleInEveryTheme() {
        for (String theme : Settings.THEMES) {
            Themes.apply(theme);
            double contrast = Oklch.contrast(Hint.color(), UIManager.getColor("Panel.background"));
            assertTrue(contrast >= Hint.MIN_CONTRAST, theme + ": " + contrast);
            assertTrue(contrast < Oklch.contrast(UIManager.getColor("Label.foreground"),
                    UIManager.getColor("Panel.background")), theme + ": still lighter than text");
        }
    }

    @Test
    void hintsWrapAtTheWidthTheyGet() {
        Themes.apply("Light");
        JLabel hint = Hint.label("How dark the log background gets in dark themes: its OKLCH lightness, 0 % is "
                + "black. Highlight colors chosen on a light background are adapted to it.", 100);
        int atMaximum = hint.getPreferredSize().height;
        JPanel p = new JPanel(new BorderLayout());
        p.add(hint);
        p.setSize(UIScale.scale(2000), 500);
        for (int i = 0; i < 2; i++) {
            p.doLayout();
        }
        int wide = hint.getPreferredSize().height;
        assertTrue(wide * 3 < atMaximum, "one line: " + wide + ", wrapped at the maximum: " + atMaximum);
        assertEquals(UIScale.scale(100), hint.getPreferredSize().width, "asks for no more than its maximum");
    }

    @Test
    void hintsTakeTheGrayOfANewTheme() {
        Themes.apply("Light");
        JLabel hint = Hint.label("Takes effect when Tailor is started again.", 300);
        Color light = hint.getForeground();
        assertEquals(Hint.color(), light);
        Themes.apply("Dark");
        SwingUtilities.updateComponentTreeUI(hint);
        assertNotEquals(light, hint.getForeground());
        assertEquals(Hint.color(), hint.getForeground());
    }
}
