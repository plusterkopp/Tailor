package de.pkmd.tailor.ui;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import java.awt.Dimension;
import java.awt.Insets;

/** Gray explanatory text below controls, wrapped to the width it gets. */
final class Hint extends JLabel {

    private final int maxWidth;
    private int laidOutWidth = -1;

    private Hint(String text, int maxWidth) {
        super("<html>" + text + "</html>");
        this.maxWidth = maxWidth;
        setForeground(UIManager.getColor("Label.disabledForeground"));
    }

    /**
     * A hint showing {@code text}, asking for at most {@code width} pixels (scaled with the user
     * interface), so that long texts do not widen the layout but wrap.
     */
    static JLabel label(String text, int width) {
        return new Hint(text, UIScale.scale(width));
    }

    /** As wide as the text up to the maximum; as high as the text wrapped at the current width. */
    @Override
    public Dimension getPreferredSize() {
        View v = (View) getClientProperty(BasicHTML.propertyKey);
        if (v == null) {
            return super.getPreferredSize();
        }
        Insets in = getInsets();
        int full = (int) Math.ceil(v.getPreferredSpan(View.X_AXIS));
        int w = Math.min(full, getWidth() > 0 ? getWidth() - in.left - in.right : maxWidth);
        v.setSize(Math.max(1, w), 0);
        int h = (int) Math.ceil(v.getPreferredSpan(View.Y_AXIS));
        return new Dimension(Math.min(full, maxWidth) + in.left + in.right, h + in.top + in.bottom);
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        super.setBounds(x, y, width, height);
        if (width != laidOutWidth) {
            laidOutWidth = width;
            revalidate(); // the height depends on the width
        }
    }
}
