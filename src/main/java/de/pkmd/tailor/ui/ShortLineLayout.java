package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.Highlighter.Span;
import de.pkmd.tailor.highlight.TextStyle;

import java.awt.Color;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;

/**
 * A line laid out as a whole: one display text for the line, wrapped into rows by a
 * {@link LineBreakMeasurer}. Each row is a single segment.
 */
final class ShortLineLayout extends LineLayout {

    private final String display;
    /** Display index → original index, null if identical. */
    private final int[] d2o;
    /** Original index → display index (length text.length()+1), null if identical. */
    private final int[] o2d;
    /** Display length belonging to the line itself (excluding a truncation marker). */
    private final int contentLength;
    /** In display coordinates of the whole line. */
    private final List<Background> backgrounds;
    private final TextLayout[] rows;
    /** Display index of each row's first character. */
    private final int[] rowStart;
    private final double width;
    private final Segment[] segments;

    private ShortLineLayout(String text, String display, int[] d2o, int[] o2d, int contentLength,
                            TextStyle lineStyle, List<Background> backgrounds, TextLayout[] rows, int[] rowStart) {
        super(text, lineStyle);
        this.display = display;
        this.d2o = d2o;
        this.o2d = o2d;
        this.contentLength = contentLength;
        this.backgrounds = backgrounds;
        this.rows = rows;
        this.rowStart = rowStart;
        this.segments = new Segment[rows.length];
        double w = 0;
        for (TextLayout r : rows) {
            if (r != null) {
                w = Math.max(w, r.getAdvance());
            }
        }
        this.width = w;
    }

    static ShortLineLayout build(String text, String src, String marker, Params p) {
        ViewConfig cfg = p.cfg();
        // 1. display text
        int[] d2o = null;
        int[] o2d = null;
        boolean hasTab = false;
        boolean hasCtl = false;
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '\t') {
                hasTab = true;
            } else if (c < 0x20 || c == 0x7F) {
                hasCtl = true;
            }
        }
        String display = src;
        if (hasTab || hasCtl) {
            StringBuilder sb = new StringBuilder(src.length() + 16);
            if (hasTab) {
                d2o = new int[src.length() * Math.max(1, cfg.tabWidth()) + 1];
                o2d = new int[text.length() + 1];
            }
            int col = 0;
            for (int i = 0; i < src.length(); i++) {
                char c = src.charAt(i);
                if (o2d != null) {
                    o2d[i] = sb.length();
                }
                if (c == '\t') {
                    int n = cfg.tabWidth() - col % cfg.tabWidth();
                    for (int k = 0; k < n; k++) {
                        d2o[sb.length()] = i;
                        sb.append(' ');
                    }
                    col += n;
                    continue;
                }
                if (d2o != null) {
                    d2o[sb.length()] = i;
                }
                sb.append(visible(c));
                col++;
            }
            if (o2d != null) {
                for (int i = src.length(); i <= text.length(); i++) {
                    o2d[i] = sb.length();
                }
            }
            display = sb.toString();
        }
        int contentLength = display.length();
        if (marker != null) {
            display = display + marker;
        }

        // 2. styles per character, bottom layer first
        Highlighter.LineHighlight hl = p.highlighter().apply(src);
        TextStyle lineStyle = hl.lineStyle();
        int n = display.length();
        TextStyle[] styles = new TextStyle[n];
        TextStyle base = lineStyle != null ? lineStyle : TextStyle.EMPTY;
        Arrays.fill(styles, 0, contentLength, base);
        for (Span s : hl.spans()) {
            paint(styles, s.style(), map(o2d, s.start(), contentLength), map(o2d, s.end(), contentLength));
        }
        if (p.search() != null) {
            TextStyle searchStyle = searchStyle(cfg);
            Matcher m = p.search().matcher(src);
            int count = 0;
            while (count < 5000 && m.find()) {
                if (m.end() > m.start()) {
                    paint(styles, searchStyle, map(o2d, m.start(), contentLength), map(o2d, m.end(), contentLength));
                    count++;
                }
            }
        }
        Arrays.fill(styles, contentLength, n, markerStyle(cfg));

        // 3. attributed text and background runs
        List<Background> backgrounds = new ArrayList<>();
        Color lineBg = lineStyle == null ? null : lineStyle.background();
        if (n == 0) {
            return new ShortLineLayout(text, display, d2o, o2d, contentLength, lineStyle, backgrounds,
                    new TextLayout[]{null}, new int[]{0});
        }
        FontSet fonts = p.fonts();
        AttributedString as = attributed(display, styles, lineBg, fonts, cfg, backgrounds);

        // 4. rows
        TextLayout[] rows;
        int[] rowStart;
        if (p.wrapWidth() > 0) {
            List<TextLayout> rl = new ArrayList<>();
            List<Integer> rs = new ArrayList<>();
            LineBreakMeasurer lbm = new LineBreakMeasurer(as.getIterator(), fonts.frc);
            float w = Math.max(p.wrapWidth(), fonts.digitWidth * 4);
            while (lbm.getPosition() < n) {
                rs.add(lbm.getPosition());
                rl.add(lbm.nextLayout(w));
            }
            rows = rl.toArray(new TextLayout[0]);
            rowStart = rs.stream().mapToInt(Integer::intValue).toArray();
        } else {
            rows = new TextLayout[]{new TextLayout(as.getIterator(), fonts.frc)};
            rowStart = new int[]{0};
        }
        return new ShortLineLayout(text, display, d2o, o2d, contentLength, lineStyle, backgrounds, rows, rowStart);
    }

    @Override
    int rowCount() {
        return rows.length;
    }

    @Override
    int rowStart(int r) {
        return r == 0 ? 0 : toOriginal(rowStart[r]);
    }

    @Override
    int rowEnd(int r) {
        return r + 1 < rows.length ? toOriginal(rowStart[r + 1]) : text.length();
    }

    @Override
    int rowOf(int index) {
        int d = toDisplay(index);
        int r = Arrays.binarySearch(rowStart, d);
        return r >= 0 ? r : Math.max(0, -r - 2);
    }

    @Override
    List<Segment> segments(int r, double x0, double x1) {
        return List.of(segment(r));
    }

    @Override
    Segment segmentAt(int r, int index) {
        return segment(r);
    }

    @Override
    Segment segmentAtX(int r, double x) {
        return segment(r);
    }

    @Override
    double rowWidth(int r) {
        return rows[r] == null ? 0 : rows[r].getAdvance();
    }

    @Override
    double width() {
        return width;
    }

    private Segment segment(int r) {
        Segment s = segments[r];
        if (s == null) {
            int ds = rowStart[r];
            int de = r + 1 < rowStart.length ? rowStart[r + 1] : display.length();
            List<Background> bs = new ArrayList<>();
            for (Background b : backgrounds) {
                int a = Math.max(b.start(), ds);
                int z = Math.min(b.end(), de);
                if (a < z) {
                    bs.add(new Background(a - ds, z - ds, b.color()));
                }
            }
            s = new Segment(rows[r], 0, rowStart(r), rowEnd(r), bs, o2d, d2o, 0, ds, contentLength, de - ds);
            segments[r] = s;
        }
        return s;
    }

    private int toDisplay(int orig) {
        orig = Math.max(0, Math.min(orig, text.length()));
        int d = o2d == null ? orig : o2d[orig];
        return Math.min(d, contentLength);
    }

    private int toOriginal(int disp) {
        if (disp >= contentLength) {
            return text.length();
        }
        disp = Math.max(0, disp);
        return d2o == null ? Math.min(disp, text.length()) : d2o[disp];
    }

    private static int map(int[] o2d, int orig, int contentLength) {
        if (o2d != null) {
            orig = o2d[Math.min(orig, o2d.length - 1)];
        }
        return Math.min(orig, contentLength);
    }
}
