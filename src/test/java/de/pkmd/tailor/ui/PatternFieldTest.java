package de.pkmd.tailor.ui;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatternFieldTest {

    @BeforeAll
    static void theme() {
        Themes.apply("Light");
    }

    /** Lays out {@code c} and what is in it; validate() does nothing for components never shown. */
    private static void layout(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container kc) {
                layout(kc);
            }
        }
    }

    /** Lays out {@code f} with {@code text} at {@code width} pixels wide; returns its height. */
    private static int height(PatternField f, String text, int width) {
        JPanel p = new JPanel(new BorderLayout());
        p.add(f, BorderLayout.NORTH);
        p.setSize(width, 2000);
        f.setText(text);
        // the wrapped height is known once the text has its width
        for (int i = 0; i < 3; i++) {
            layout(p);
        }
        return f.getHeight();
    }

    private static int height(PatternField f, String text) {
        return height(f, text, 300);
    }

    @Test
    void takesNoLineBreaks() {
        PatternField f = new PatternField(30);
        f.setText("a\nb");
        assertEquals("a b", f.getText());
        f.area().setCaretPosition(3);
        f.area().dispatchEvent(new KeyEvent(f.area(), KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ENTER, '\n'));
        f.area().dispatchEvent(new KeyEvent(f.area(), KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, '\n'));
        assertEquals("a b", f.getText(), "Enter is left to the dialog's default button");
    }

    @Test
    void growsWithItsPatternUpToALimit() {
        PatternField f = new PatternField(30);
        int one = height(f, "ERROR");
        int some = height(f, "x".repeat(100));
        assertTrue(some > one, some + " > " + one);
        int line = f.area().getFontMetrics(f.area().getFont()).getHeight();
        int max = height(f, "x".repeat(5000));
        assertTrue(max > some);
        assertEquals(max, height(f, "x".repeat(10000)), "at most " + PatternField.MAX_LINES + " lines");
        assertTrue(max < (PatternField.MAX_LINES + 2) * line, max + " < " + (PatternField.MAX_LINES + 2) * line);
        assertEquals(0, f.area().getCaretPosition(), "shows the start");
        assertFalse(f.isValidateRoot());
    }

    @Test
    void wantsTheWidthOfItsColumnsWhateverItHas() {
        PatternField f = new PatternField(30);
        int columns = f.getPreferredSize().width;
        height(f, "x".repeat(100), 700);
        assertEquals(700, f.getWidth());
        assertEquals(columns, f.getPreferredSize().width, "laid out wider, it does not ask for more");
    }
}
