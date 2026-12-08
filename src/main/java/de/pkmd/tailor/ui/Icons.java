package de.pkmd.tailor.ui;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.icons.FlatAbstractIcon;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Programmatically drawn icons, so the application needs no image resources.
 * <p>
 * Toolbar icons are 16 × 16 vector drawings, scaled with the user interface. Most are drawn in
 * the theme's icon colors, so they have a light and a dark version; those whose colors carry
 * meaning (follow, highlight rules) look the same in every theme.
 */
final class Icons {

    private Icons() {
    }

    /** Application icon: a page of colored log lines. */
    static List<Image> appIcons() {
        return List.of(appIcon(16), appIcon(32), appIcon(48), appIcon(128));
    }

    /** The application icon at {@code s} × {@code s} pixels; also written as Windows icon by {@link WindowsIcon}. */
    static BufferedImage appIcon(int s) {
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float u = s / 16f;
        g.setColor(new Color(0x2B3A4A));
        g.fillRoundRect(0, 0, s, s, Math.round(4 * u), Math.round(4 * u));
        Color[] colors = {new Color(0x9FB3C8), new Color(0xF2C14E), new Color(0x9FB3C8), new Color(0xE05A5A),
                new Color(0x9FB3C8)};
        int[] widths = {10, 8, 11, 9, 6};
        g.setStroke(new BasicStroke(Math.max(1f, 1.4f * u), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < colors.length; i++) {
            g.setColor(colors[i]);
            float y = (3 + i * 2.5f) * u;
            g.drawLine(Math.round(3 * u), Math.round(y), Math.round((3 + widths[i]) * u), Math.round(y));
        }
        g.dispose();
        return img;
    }

    /** Small color swatch for buttons and table cells; null color draws a "none" marker. */
    static Icon swatch(Color c, int w, int h) {
        return new Icon() {
            @Override
            public void paintIcon(Component comp, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (c != null) {
                    g.setColor(c);
                    g.fillRoundRect(x, y, w - 1, h - 1, 4, 4);
                } else {
                    g.setColor(comp.getForeground());
                    g.drawLine(x + 2, y + h - 3, x + w - 3, y + 2);
                }
                g.setColor(comp.getForeground().darker());
                g.drawRoundRect(x, y, w - 1, h - 1, 4, 4);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return w;
            }

            @Override
            public int getIconHeight() {
                return h;
            }
        };
    }

    // ------------------------------------------------------------------ toolbar icons

    /** An open folder. */
    static Icon open() {
        return new ToolIcon(true, (g, p) -> {
            Shape flap = closed(1.5, 12.5, 3.5, 7.5, 14.5, 7.5, 12.5, 12.5);
            g.setColor(p.fill());
            g.fill(flap);
            g.setColor(p.glyph());
            g.draw(path(1.5, 12.5, 1.5, 3.5, 5.5, 3.5, 7, 5, 12.5, 5, 12.5, 7.5));
            g.draw(flap);
        });
    }

    /** Two pages, one behind the other. */
    static Icon fileSets() {
        return new ToolIcon(true, (g, p) -> {
            g.setColor(p.glyph());
            g.draw(path(5.5, 3, 5.5, 1.5, 13.5, 1.5, 13.5, 10.5, 12, 10.5));
            Shape page = closed(2.5, 4.5, 7.5, 4.5, 10.5, 7.5, 10.5, 14.5, 2.5, 14.5);
            g.setColor(p.fill());
            g.fill(page);
            g.setColor(p.glyph());
            g.draw(page);
            g.draw(path(7.5, 4.5, 7.5, 7.5, 10.5, 7.5));
        });
    }

    /** An arrow down to the end. */
    static Icon follow() {
        return new ToolIcon(false, (g, p) -> {
            g.setStroke(stroke(2f));
            g.setColor(p.green());
            g.draw(line(8, 2, 8, 10));
            g.draw(path(4.5, 6.5, 8, 10, 11.5, 6.5));
            g.draw(line(3, 14, 13, 14));
        });
    }

    /** A line wrapped onto the next one. */
    static Icon wrap() {
        return new ToolIcon(true, (g, p) -> {
            g.setColor(p.glyph());
            g.draw(line(1.5, 3.5, 14.5, 3.5));
            Path2D hook = path(1.5, 8.5, 11.5, 8.5);
            hook.curveTo(14.8, 8.5, 14.8, 13.5, 11.5, 13.5);
            hook.lineTo(7.5, 13.5);
            g.draw(hook);
            g.draw(path(9.5, 11.5, 7.5, 13.5, 9.5, 15.5));
        });
    }

    /** A magnifying glass. */
    static Icon find() {
        return new ToolIcon(true, (g, p) -> {
            g.setColor(p.glyph());
            g.setStroke(stroke(1.4f));
            g.draw(new Ellipse2D.Double(2, 2, 9, 9));
            g.setStroke(stroke(2f));
            g.draw(line(10.2, 10.2, 14, 14));
        });
    }

    /** Two lines joining into one: a merged log. */
    static Icon merged() {
        return new ToolIcon(true, (g, p) -> {
            g.setColor(p.glyph());
            g.setStroke(stroke(1.6f));
            g.draw(path(3, 2, 3, 5, 8, 10, 8, 14));
            g.draw(path(13, 2, 13, 5, 8, 10));
        });
    }

    /** A funnel. */
    static Icon filter() {
        return new ToolIcon(true, (g, p) -> {
            Shape funnel = closed(1.5, 2.5, 14.5, 2.5, 9.5, 8.5, 9.5, 13.5, 6.5, 12, 6.5, 8.5);
            g.setColor(p.fill());
            g.fill(funnel);
            g.setColor(p.glyph());
            g.draw(funnel);
        });
    }

    /** A star: empty for a filter that can be saved, filled for a saved one. */
    static Icon star(boolean filled) {
        return new ToolIcon(true, (g, p) -> {
            Path2D star = new Path2D.Double();
            for (int k = 0; k < 10; k++) {
                double a = Math.toRadians(-90 + k * 36);
                double r = k % 2 == 0 ? 7 : 2.9;
                double x = 8 + r * Math.cos(a);
                double y = 8.6 + r * Math.sin(a);
                if (k == 0) {
                    star.moveTo(x, y);
                } else {
                    star.lineTo(x, y);
                }
            }
            star.closePath();
            if (filled) {
                g.setColor(p.yellow());
                g.fill(star);
                g.setColor(p.yellowDark());
            } else {
                g.setColor(p.glyph());
            }
            g.draw(star);
        });
    }

    /** A highlighter pen marking a line. */
    static Icon rules() {
        return new ToolIcon(false, (g, p) -> {
            g.setColor(withAlpha(p.yellow(), 0.55));
            g.fill(new RoundRectangle2D.Double(1, 12, 11, 3.5, 1.5, 1.5));
            Graphics2D r = (Graphics2D) g.create();
            r.rotate(Math.toRadians(45), 8.5, 7);
            Shape body = new RoundRectangle2D.Double(6, -1, 5, 8.5, 2, 2);
            r.setColor(p.yellow());
            r.fill(body);
            r.setColor(p.grey());
            r.fill(new Rectangle2D.Double(6, 7.5, 5, 2));
            Shape tip = closed(6.75, 9.5, 10.25, 9.5, 10.25, 11.5, 6.75, 13.5);
            r.setColor(p.yellowDark());
            r.fill(tip);
            r.dispose();
        });
    }

    /**
     * Colors to draw with. Themed icons use FlatLaf's icon colors, which differ between light and
     * dark themes; the others colors that work on both.
     */
    private record Palette(Color glyph, Color fill, Color grey, Color red, Color yellow, Color yellowDark,
                           Color green) {

        static final Palette FIXED = new Palette(new Color(0x7F8B91), withAlpha(new Color(0x7F8B91), 0.25),
                new Color(0x9AA7B0), new Color(0xE05A5A), new Color(0xF4AF3D), new Color(0xD9A343),
                new Color(0x59A869));

        static Palette theme() {
            boolean dark = FlatLaf.isLafDark();
            Color glyph = color("Actions.Grey", dark ? 0xAFB1B3 : 0x6E6E6E);
            return new Palette(glyph, withAlpha(glyph, dark ? 0.3 : 0.22), FIXED.grey,
                    color("Actions.Red", dark ? 0xC75450 : 0xDB5860), FIXED.yellow, FIXED.yellowDark,
                    color("Actions.Green", dark ? 0x499C54 : 0x59A869));
        }

        private static Color color(String key, int fallback) {
            Color c = UIManager.getColor(key);
            return c != null ? c : new Color(fallback);
        }
    }

    /** A 16 × 16 icon drawn by {@code painter}, faded when its component is disabled. */
    private static final class ToolIcon extends FlatAbstractIcon {
        private final boolean themed;
        private final BiConsumer<Graphics2D, Palette> painter;

        ToolIcon(boolean themed, BiConsumer<Graphics2D, Palette> painter) {
            super(16, 16, null);
            this.themed = themed;
            this.painter = painter;
        }

        @Override
        protected void paintIcon(Component c, Graphics2D g) {
            if (c == null || c.isEnabled()) {
                paint(g);
                return;
            }
            // faded as a whole, so that overlapping strokes do not show through each other
            AffineTransform t = g.getTransform();
            double sx = t.getScaleX();
            double sy = t.getScaleY();
            BufferedImage layer = new BufferedImage((int) Math.ceil(width * sx), (int) Math.ceil(height * sy),
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D lg = layer.createGraphics();
            lg.scale(sx, sy);
            paint(lg);
            lg.dispose();
            g.setComposite(AlphaComposite.SrcOver.derive(0.4f));
            g.scale(1 / sx, 1 / sy);
            g.drawImage(layer, 0, 0, null);
        }

        private void paint(Graphics2D g) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setStroke(stroke(1f));
            painter.accept(g, themed ? Palette.theme() : Palette.FIXED);
        }
    }

    private static BasicStroke stroke(float width) {
        return new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    private static Line2D line(double x1, double y1, double x2, double y2) {
        return new Line2D.Double(x1, y1, x2, y2);
    }

    /** Polyline through the points {@code x0, y0, x1, y1, …}. */
    private static Path2D path(double... xy) {
        Path2D p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        return p;
    }

    /** Polygon through the points {@code x0, y0, x1, y1, …}. */
    private static Path2D closed(double... xy) {
        Path2D p = path(xy);
        p.closePath();
        return p;
    }

    private static Color withAlpha(Color c, double alpha) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(alpha * 255));
    }
}
