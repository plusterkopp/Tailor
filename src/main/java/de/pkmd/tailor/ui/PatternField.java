package de.pkmd.tailor.ui;

import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;

/**
 * A field for a pattern that wraps it onto more lines instead of scrolling it sideways, so that it
 * can be seen whole: as high as its lines, up to {@value #MAX_LINES}, then it scrolls. Otherwise it
 * works like a text field: Enter presses the dialog's default button, Tab moves on, and line breaks
 * in pasted text become spaces.
 */
final class PatternField extends JScrollPane {

    /** Lines shown at most; longer patterns scroll. */
    static final int MAX_LINES = 4;

    private final JTextArea area = new JTextArea() {
        /**
         * As wide as its columns: wrapped, its preferred width would be its current one and widen
         * what it is in at every layout. As high as its lines, at most {@value #MAX_LINES}.
         */
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            Insets in = getInsets();
            int max = MAX_LINES * getRowHeight() + in.top + in.bottom;
            return new Dimension(getColumns() * getColumnWidth() + in.left + in.right,
                    Math.min(getPreferredSize().height, max));
        }
    };

    PatternField(int columns) {
        super(VERTICAL_SCROLLBAR_AS_NEEDED, HORIZONTAL_SCROLLBAR_NEVER);
        area.setColumns(columns);
        area.setLineWrap(true); // anywhere: patterns rarely have spaces to break at
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIManager.getFont("TextField.font").getSize()));
        area.getDocument().putProperty("filterNewlines", Boolean.TRUE);
        area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "none");
        area.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        area.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        setViewportView(area);
    }

    /** Not a validate root, so that the field grows when its pattern needs more lines. */
    @Override
    public boolean isValidateRoot() {
        return false;
    }

    JTextArea area() {
        return area;
    }

    String getText() {
        return area.getText();
    }

    /** Sets the pattern and shows its start. */
    void setText(String text) {
        area.setText(text);
        area.setCaretPosition(0);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        area.setEnabled(enabled);
    }

    @Override
    public boolean requestFocusInWindow() {
        return area.requestFocusInWindow();
    }
}
