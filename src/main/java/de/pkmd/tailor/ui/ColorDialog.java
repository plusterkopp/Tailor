package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.ColorAdapter;
import de.pkmd.tailor.highlight.HighlightRule;
import de.pkmd.tailor.highlight.Oklch;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JColorChooser;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import javax.swing.colorchooser.AbstractColorChooserPanel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.TexturePaint;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleFunction;

/**
 * Color chooser for highlight colors. Its first section picks colors by OKLCH lightness, chroma
 * and hue; below every section, the color is shown on the current log background and, adapted
 * as {@link ColorAdapter} does, on a background of the other kind.
 */
final class ColorDialog {

    /** What the color is for. */
    enum Role { TEXT, BACKGROUND }

    private static final String SAMPLE_START = "10:15:09,042 ";
    private static final String SAMPLE = "ERROR Request failed";

    private ColorDialog() {
    }

    /**
     * Lets the user choose a color as shown on the current background.
     *
     * @param initial the color as shown now, or null
     * @param partner the other color of the rule as shown now (the background below the text, or
     *                the text on the background), or null
     * @return the chosen color, or null if cancelled
     */
    static Color show(Component parent, String title, Color initial, Role role, Color partner, ViewConfig cfg) {
        Color start = initial != null ? initial : role == Role.TEXT ? cfg.foreground() : cfg.background();
        JColorChooser chooser = new JColorChooser(start);
        List<AbstractColorChooserPanel> panels = new ArrayList<>();
        panels.add(new OklchPanel());
        panels.addAll(Arrays.asList(chooser.getChooserPanels()));
        chooser.setChooserPanels(panels.toArray(new AbstractColorChooserPanel[0]));
        Preview preview = new Preview(role, partner, cfg);
        chooser.setPreviewPanel(preview);
        chooser.getSelectionModel().addChangeListener(e -> preview.setColor(chooser.getColor()));
        preview.setColor(start);
        Color[] result = new Color[1];
        JDialog d = JColorChooser.createDialog(parent, title, true, chooser,
                e -> result[0] = new Color(chooser.getColor().getRGB()), null);
        d.setVisible(true);
        d.dispose();
        return result[0];
    }

    // ------------------------------------------------------------------ OKLCH section

    /** Picks a color by OKLCH lightness, chroma and hue, on gradient bars or by number. */
    static final class OklchPanel extends AbstractColorChooserPanel {
        private static final double MAX_CHROMA = 0.37;

        private double l = 0.6;
        private double c = 0.1;
        private double h = 30;
        /** The color last put into the model from here, to tell own changes from others. */
        private Color emitted;
        private boolean adjusting;

        private final Ramp lightness = new Ramp(0, 1, 0.005, v -> new Oklch(v, c, h));
        private final Ramp chroma = new Ramp(0, MAX_CHROMA, 0.002, v -> new Oklch(l, v, h));
        private final Ramp hue = new Ramp(0, 360, 1, v -> new Oklch(l, c, v));
        private final JSpinner lightnessField = spinner(60, 100, 0.5, "0.0");
        private final JSpinner chromaField = spinner(0.1, MAX_CHROMA, 0.005, "0.000");
        private final JSpinner hueField = spinner(30, 360, 1, "0.0");
        private final JLabel gamut = new JLabel(" ");

        @Override
        protected void buildChooser() {
            setLayout(new GridBagLayout());
            setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));
            row(0, "Lightness", lightness, lightnessField, "%");
            row(1, "Chroma", chroma, chromaField, "");
            row(2, "Hue", hue, hueField, "°");
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 1;
            g.gridy = 3;
            g.gridwidth = 3;
            g.anchor = GridBagConstraints.LINE_START;
            g.insets = new Insets(4, 0, 0, 0);
            gamut.setForeground(UIManager.getColor("Label.disabledForeground"));
            add(gamut, g);
            JLabel hint = new JLabel("<html><small>Lightness is even to the eye; changing it keeps the hue. "
                    + "Chroma is how colorful, hue the angle on the color wheel.</small></html>");
            hint.setForeground(UIManager.getColor("Label.disabledForeground"));
            g.gridy = 4;
            g.insets = new Insets(6, 0, 0, 0);
            add(hint, g);

            lightness.onChange(() -> fromRamps());
            chroma.onChange(() -> fromRamps());
            hue.onChange(() -> fromRamps());
            lightnessField.addChangeListener(e -> fromFields());
            chromaField.addChangeListener(e -> fromFields());
            hueField.addChangeListener(e -> fromFields());
        }

        private void row(int y, String label, Ramp ramp, JSpinner field, String unit) {
            GridBagConstraints g = new GridBagConstraints();
            g.gridy = y;
            g.insets = new Insets(4, 0, 4, 8);
            g.anchor = GridBagConstraints.LINE_END;
            add(new JLabel(label), g);
            g.gridx = 1;
            g.weightx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            add(ramp, g);
            g.gridx = 2;
            g.weightx = 0;
            g.fill = GridBagConstraints.NONE;
            g.insets = new Insets(4, 4, 4, 2);
            add(field, g);
            g.gridx = 3;
            g.anchor = GridBagConstraints.LINE_START;
            g.insets = new Insets(4, 0, 4, 0);
            add(new JLabel(unit + " "), g);
        }

        private static JSpinner spinner(double value, double max, double step, String format) {
            JSpinner s = new JSpinner(new SpinnerNumberModel(value, 0, max, step));
            s.setEditor(new JSpinner.NumberEditor(s, format));
            ((JSpinner.DefaultEditor) s.getEditor()).getTextField().setColumns(5);
            return s;
        }

        private void fromRamps() {
            if (!adjusting) {
                l = lightness.value();
                c = chroma.value();
                h = hue.value();
                changed();
            }
        }

        private void fromFields() {
            if (!adjusting) {
                l = ((Number) lightnessField.getValue()).doubleValue() / 100;
                c = ((Number) chromaField.getValue()).doubleValue();
                h = ((Number) hueField.getValue()).doubleValue() % 360;
                changed();
            }
        }

        private void changed() {
            showValues();
            emitted = new Oklch(l, c, h).toColor();
            getColorSelectionModel().setSelectedColor(emitted);
        }

        @Override
        public void updateChooser() {
            Color m = getColorFromModel();
            if (m == null || m.equals(emitted)) {
                return;
            }
            Oklch o = Oklch.of(m);
            l = o.l();
            c = o.c();
            if (c > 0.002) {
                h = o.h(); // grays have no hue: keep the one there was
            }
            emitted = null;
            showValues();
        }

        private void showValues() {
            adjusting = true;
            try {
                lightness.setValue(l);
                chroma.setValue(c);
                hue.setValue(h);
                lightnessField.setValue(Math.round(l * 1000) / 10.0);
                chromaField.setValue(Math.round(c * 1000) / 1000.0);
                hueField.setValue(Math.round(h * 10) / 10.0);
                Oklch o = new Oklch(l, c, h);
                gamut.setText(o.inGamut() ? " "
                        : String.format("Outside of what screens show (sRGB): shown with chroma %.3f", o.maxChroma()));
            } finally {
                adjusting = false;
            }
        }

        @Override
        public String getDisplayName() {
            return "OKLCH";
        }

        @Override
        public Icon getSmallDisplayIcon() {
            return null;
        }

        @Override
        public Icon getLargeDisplayIcon() {
            return null;
        }
    }

    /**
     * A bar showing the colors one OKLCH component gives, the others staying as they are, with a
     * knob at the current value; colors outside sRGB are hatched. Mouse and arrow keys move the knob.
     */
    static final class Ramp extends JComponent {
        private static final int KNOB = 8;
        private static TexturePaint hatch;

        private final double min;
        private final double max;
        private final double step;
        private final DoubleFunction<Oklch> colorAt;
        private double value;
        private Runnable listener = () -> { };

        Ramp(double min, double max, double step, DoubleFunction<Oklch> colorAt) {
            this.min = min;
            this.max = max;
            this.step = step;
            this.colorAt = colorAt;
            setFocusable(true);
            setPreferredSize(new Dimension(300, 24));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    setFromX(e.getX());
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    setFromX(e.getX());
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            key("LEFT", -step);
            key("RIGHT", step);
            key("DOWN", -step);
            key("UP", step);
            key("PAGE_DOWN", -10 * step);
            key("PAGE_UP", 10 * step);
            key("HOME", min - max);
            key("END", max - min);
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    repaint();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    repaint();
                }
            });
        }

        private void key(String key, double delta) {
            getInputMap().put(KeyStroke.getKeyStroke(key), key);
            getActionMap().put(key, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    change(value + delta);
                }
            });
        }

        void onChange(Runnable r) {
            listener = r;
        }

        double value() {
            return value;
        }

        void setValue(double v) {
            value = Math.max(min, Math.min(max, v));
            repaint();
        }

        private void change(double v) {
            setValue(v);
            listener.run();
        }

        private void setFromX(int x) {
            Rectangle bar = bar();
            change(min + (max - min) * (x - bar.x) / Math.max(1.0, bar.width - 1));
        }

        private Rectangle bar() {
            return new Rectangle(KNOB / 2, 5, Math.max(1, getWidth() - KNOB), Math.max(1, getHeight() - 10));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle bar = bar();
            RoundRectangle2D shape = new RoundRectangle2D.Double(bar.x, bar.y, bar.width, bar.height, 6, 6);
            Graphics2D clipped = (Graphics2D) g.create();
            clipped.clip(shape);
            int outFrom = -1;
            for (int x = 0; x <= bar.width; x++) {
                boolean out = false;
                if (x < bar.width) {
                    Oklch o = colorAt.apply(min + (max - min) * x / Math.max(1.0, bar.width - 1));
                    clipped.setColor(o.toColor());
                    clipped.fillRect(bar.x + x, bar.y, 1, bar.height);
                    out = !o.inGamut();
                }
                if (out && outFrom < 0) {
                    outFrom = x;
                } else if (!out && outFrom >= 0) {
                    clipped.setPaint(hatch());
                    clipped.fillRect(bar.x + outFrom, bar.y, x - outFrom, bar.height);
                    outFrom = -1;
                }
            }
            clipped.dispose();
            Color border = UIManager.getColor("Component.borderColor");
            g.setColor(border != null ? border : Color.GRAY);
            g.draw(shape);
            double kx = bar.x + (value - min) / (max - min) * (bar.width - 1);
            RoundRectangle2D knob = new RoundRectangle2D.Double(kx - KNOB / 2.0, 1, KNOB, getHeight() - 2, 4, 4);
            g.setColor(colorAt.apply(value).toColor());
            g.fill(knob);
            g.setStroke(new BasicStroke(isFocusOwner() ? 2.5f : 1.5f));
            g.setColor(isFocusOwner() ? UIManager.getColor("Component.focusColor") : Color.WHITE);
            g.draw(knob);
            g.setStroke(new BasicStroke(1f));
            g.setColor(new Color(0, 0, 0, 140));
            g.draw(new RoundRectangle2D.Double(kx - KNOB / 2.0 - 1, 0, KNOB + 2, getHeight(), 5, 5));
            g.dispose();
        }

        private static TexturePaint hatch() {
            if (hatch == null) {
                BufferedImage img = new BufferedImage(6, 6, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = img.createGraphics();
                g.setColor(new Color(128, 128, 128, 150));
                for (int i = 0; i < 6; i++) {
                    g.fillRect(i, 5 - i, 1, 1);
                    g.fillRect(i, (11 - i) % 6, 1, 1);
                }
                g.dispose();
                hatch = new TexturePaint(img, new Rectangle(0, 0, 6, 6));
            }
            return hatch;
        }
    }

    // ------------------------------------------------------------------ preview

    /** The color on the current background, and adapted on the other kind of background. */
    static final class Preview extends JPanel {
        private final Role role;
        private final Color partner;
        private final ViewConfig cfg;
        private final Color other;
        private final Sample here;
        private final Sample there;
        private final JLabel hereInfo = new JLabel(" ");
        private final JLabel thereInfo = new JLabel(" ");

        Preview(Role role, Color partner, ViewConfig cfg) {
            super(new GridLayout(1, 2, 14, 0));
            this.role = role;
            this.partner = partner;
            this.cfg = cfg;
            boolean dark = cfg.colors().isDark();
            other = dark ? ColorAdapter.LIGHT_REFERENCE : cfg.colors().darkReference();
            here = new Sample(cfg.font());
            there = new Sample(cfg.font());
            String otherKind = dark ? "a light background"
                    : String.format("the dark background (%d %%)", Math.round(Oklch.of(other).l() * 100));
            add(column("On this " + (dark ? "dark" : "light") + " background", here, hereInfo));
            add(column("Adapted for " + otherKind, there, thereInfo));
            setBorder(BorderFactory.createEmptyBorder(4, 6, 6, 6));
        }

        private static JPanel column(String title, Sample sample, JLabel info) {
            JPanel p = new JPanel(new BorderLayout(0, 4));
            JLabel t = new JLabel(title);
            t.setFont(t.getFont().deriveFont(Font.BOLD));
            p.add(t, BorderLayout.NORTH);
            p.add(sample, BorderLayout.CENTER);
            p.add(info, BorderLayout.SOUTH);
            return p;
        }

        void setColor(Color color) {
            boolean dark = cfg.colors().isDark();
            Color text = role == Role.TEXT ? color : partner;
            Color band = role == Role.BACKGROUND ? color : partner;
            here.set(cfg.background(), cfg.foreground(), text != null ? text : cfg.foreground(), band);
            info(hereInfo, color, text != null ? text : cfg.foreground(), band != null ? band : cfg.background());

            ColorAdapter adapted = new ColorAdapter(other, cfg.colors().darkReference());
            Color otherFg = adapted.text(cfg.foreground(), dark);
            Color text2 = text == null ? otherFg : adapted.text(text, dark);
            Color band2 = band == null ? null : adapted.background(band, dark);
            there.set(other, otherFg, text2, band2);
            info(thereInfo, role == Role.TEXT ? text2 : band2, text2, band2 != null ? band2 : other);
        }

        private static void info(JLabel label, Color color, Color text, Color below) {
            double contrast = Oklch.contrast(text, below);
            label.setText(String.format("%s   text contrast %.1f:1%s", HighlightRule.formatColor(color), contrast,
                    contrast < 3 ? "  (hard to read)" : contrast < ColorAdapter.MIN_TEXT_CONTRAST ? "  (low)" : ""));
        }
    }

    /** A log line on a background, with its last part in the colors being chosen. */
    static final class Sample extends JComponent {
        private final Font font;
        private Color page = Color.WHITE;
        private Color plain = Color.BLACK;
        private Color text = Color.BLACK;
        private Color band;

        Sample(Font font) {
            this.font = font;
            setPreferredSize(new Dimension(getFontMetrics(font).stringWidth(SAMPLE_START + SAMPLE) + 24,
                    font.getSize() * 3));
        }

        void set(Color page, Color plain, Color text, Color band) {
            this.page = page;
            this.plain = plain;
            this.text = text;
            this.band = band;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(page);
            g.fill(new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, 8, 8));
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            int x = 10;
            int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
            g.setColor(plain);
            g.drawString(SAMPLE_START, x, y);
            x += fm.stringWidth(SAMPLE_START);
            int w = fm.stringWidth(SAMPLE);
            if (band != null) {
                g.setColor(band);
                g.fillRect(x - 2, y - fm.getAscent() - 2, w + 4, fm.getHeight() + 4);
            }
            g.setColor(text);
            g.drawString(SAMPLE, x, y);
            Color border = UIManager.getColor("Component.borderColor");
            g.setColor(border != null ? border : Color.GRAY);
            g.draw(new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, 8, 8));
            g.dispose();
        }
    }
}
