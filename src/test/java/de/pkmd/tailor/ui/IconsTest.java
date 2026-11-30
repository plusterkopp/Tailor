package de.pkmd.tailor.ui;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import javax.swing.Icon;
import javax.swing.JButton;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IconsTest {

    private static final Map<String, Supplier<Icon>> THEMED = Map.of("open", Icons::open, "file sets",
            Icons::fileSets, "wrap", Icons::wrap, "find", Icons::find, "filter", Icons::filter);
    private static final Map<String, Supplier<Icon>> FIXED = Map.of("follow", Icons::follow, "rules", Icons::rules);

    @AfterAll
    static void restoreTheme() {
        Themes.apply("Light");
    }

    private static int[] pixels(String theme, Supplier<Icon> icon) {
        Themes.apply(theme);
        Icon i = icon.get();
        BufferedImage img = new BufferedImage(i.getIconWidth(), i.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        i.paintIcon(new JButton(), g, 0, 0);
        g.dispose();
        return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
    }

    @Test
    void themedIconsHaveALightAndADarkVersion() {
        THEMED.forEach((name, icon) -> {
            int[] light = pixels("Light", icon);
            int[] dark = pixels("Dark", icon);
            assertTrue(Arrays.stream(light).anyMatch(p -> p >>> 24 != 0), name + " paints nothing");
            assertFalse(Arrays.equals(light, dark), name + " looks the same in light and dark");
        });
    }

    @Test
    void followAndRulesLookTheSameInEveryTheme() {
        FIXED.forEach((name, icon) -> {
            int[] light = pixels("Light", icon);
            assertTrue(Arrays.stream(light).anyMatch(p -> p >>> 24 != 0), name + " paints nothing");
            assertTrue(Arrays.equals(light, pixels("Dark", icon)), name);
            assertTrue(Arrays.equals(light, pixels("macOS Dark", icon)), name);
        });
    }

    @Test
    void disabledIconsAreFaded() {
        Themes.apply("Light");
        Icon icon = Icons.find();
        JButton b = new JButton();
        b.setEnabled(false);
        int w = icon.getIconWidth();
        int h = icon.getIconHeight();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        icon.paintIcon(b, g, 0, 0);
        g.dispose();
        int maxAlpha = Arrays.stream(img.getRGB(0, 0, w, h, null, 0, w)).map(p -> p >>> 24).max().orElse(0);
        assertEquals(102, maxAlpha, 1);
    }
}
