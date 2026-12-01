package de.pkmd.tailor.ui;

import com.formdev.flatlaf.util.UIScale;
import de.pkmd.tailor.highlight.Oklch;

import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;

/** Gray explanatory text below controls, wrapped to the width it gets. */
final class Hint extends JLabel {

    /** The least contrast of hints to the background: what WCAG asks of text. */
    static final double MIN_CONTRAST = 4.5;

    private final int maxWidth;
    private int laidOutWidth = -1;

    private Hint(String text, int maxWidth) {
        super("<html>" + text + "</html>");
        this.maxWidth = maxWidth;
    }

    /**
     * The theme's gray for secondary text, moved towards the text color until it has a contrast of
     * {@value #MIN_CONTRAST} to the background: FlatLaf's has 3.5 in light themes.
     */
    static Color color() {
        Color gray = UIManager.getColor("Label.disabledForeground");
        Color text = UIManager.getColor("Label.foreground");
        Color background = UIManager.getColor("Panel.background");
        if (gray == null || text == null || background == null) {
            return gray != null ? gray : text;
        }
        Color c = gray;
        for (int i = 1; i <= 10 && Oklch.contrast(c, background) < MIN_CONTRAST; i++) {
            double t = i / 10.0;
            c = new Color((int) Math.round(gray.getRed() + (text.getRed() - gray.getRed()) * t),
                    (int) Math.round(gray.getGreen() + (text.getGreen() - gray.getGreen()) * t),
                    (int) Math.round(gray.getBlue() + (text.getBlue() - gray.getBlue()) * t));
        }
        return c;
    }

    /** Takes the gray of the new theme too. */
    @Override
    public void updateUI() {
        super.updateUI();
        setForeground(color());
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
        // from the view of the text: the renderer around it answers the width it was last laid out to
        int full = (int) Math.ceil(v.getView(0).getPreferredSpan(View.X_AXIS));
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
