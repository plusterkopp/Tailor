package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.Highlighter.Span;
import de.pkmd.tailor.highlight.LongLineHighlight;
import de.pkmd.tailor.highlight.TextStyle;

import java.awt.Color;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A long line, laid out lazily.
 * <p>
 * The constructor only measures the line with the advances of its characters (no text layout):
 * when wrapping, to find the row breaks (after whitespace if possible, else between characters);
 * otherwise to split the single row into pieces of {@value #PIECE} characters and know where each
 * piece starts. Each row (wrapping) or piece (not wrapping) becomes a {@link Segment} when it is
 * painted. Match rules and search hits are found per chunk of {@value #CHUNK} characters, also
 * only when needed, by a {@link LongLineHighlight}, which works out in the background where the
 * rules match in the whole line. Tabs are expanded relative to the start of their row.
 */
final class LongLineLayout extends LineLayout {

    /** Characters per segment of an unwrapped line. */
    static final int PIECE = 256;
    /** Characters per highlighting chunk. */
    static final int CHUNK = LongLineHighlight.CHUNK;
    private static final int SEGMENT_CACHE = 256;
    private static final int CHUNK_CACHE = 8;

    private final Params p;
    private final String src;
    private final String marker;
    private final boolean wrap;
    private final double space;
    private final int tabWidth;
    /** Wrapping: first index of each row; else of each piece. Followed by src.length(). */
    private final int[] starts;
    /** Number of rows (wrapping) or pieces, without a marker row. */
    private final int count;
    /** Not wrapping: x of each piece, followed by the end of the text. */
    private final double[] xs;
    /** Wrapping: the truncation marker did not fit into the last row and has a row of its own. */
    private final boolean markerRow;
    private final double markerAdvance;
    private final double width;
    private final Map<Integer, Segment> segments = lru(SEGMENT_CACHE);
    private final Map<Integer, List<Span>> chunks = lru(CHUNK_CACHE);
    /** Null without highlight rules and search. */
    private final LongLineHighlight highlight;
    /** {@link LongLineHighlight#version()} the cached segments were built with. */
    private int version;

    LongLineLayout(String text, String src, String marker, Params p) {
        super(text, null);
        Highlighter h = p.highlighter();
        this.highlight = h.isEmpty() && p.search() == null ? null
                : h.forLongLine(src, p.search(), searchStyle(p.cfg()));
        if (highlight != null) {
            version = highlight.version();
            setLineStyle(highlight.lineStyle());
        }
        this.p = p;
        this.src = src;
        this.marker = marker;
        this.wrap = p.wrapWidth() > 0;
        FontSet fonts = p.fonts();
        this.space = Math.max(1, fonts.spaceWidth);
        this.tabWidth = Math.max(1, p.cfg().tabWidth());
        this.markerAdvance = marker == null ? 0
                : new TextLayout(marker, fonts.font(FontSet.PRIMARY, java.awt.Font.ITALIC), fonts.frc).getAdvance();
        int n = src.length();
        Ints st = new Ints(wrap ? 1024 : n / PIECE + 2);
        st.add(0);
        if (wrap) {
            double max = Math.max(p.wrapWidth(), fonts.digitWidth * 4);
            int rowStart = 0;
            int lastBreak = -1;
            double x = 0;
            int i = 0;
            while (i < n) {
                int cp = src.codePointAt(i);
                double adv = advance(cp, x);
                if (x + adv > max && i > rowStart) {
                    if (cp == ' ' || cp == '\t') {
                        // whitespace hangs over the end of the row
                        i++;
                        rowStart = i;
                    } else if (lastBreak > rowStart) {
                        rowStart = lastBreak;
                    } else {
                        rowStart = i;
                    }
                    if (rowStart < n) {
                        st.add(rowStart);
                    }
                    lastBreak = -1;
                    x = 0;
                    for (int j = rowStart; j < i; ) {
                        int c = src.codePointAt(j);
                        x += advance(c, x);
                        j += Character.charCount(c);
                    }
                    continue;
                }
                x += adv;
                i += Character.charCount(cp);
                if (cp == ' ' || cp == '\t') {
                    lastBreak = i;
                }
            }
            this.markerRow = marker != null && x + markerAdvance > max;
            this.xs = null;
            this.width = max;
        } else {
            Doubles x = new Doubles(n / PIECE + 2);
            x.add(0);
            double pos = 0;
            int pieceStart = 0;
            int i = 0;
            while (i < n) {
                if (i - pieceStart >= PIECE) {
                    st.add(i);
                    x.add(pos);
                    pieceStart = i;
                }
                int cp = src.codePointAt(i);
                pos += advance(cp, pos);
                i += Character.charCount(cp);
            }
            x.add(pos);
            this.xs = x.toArray();
            this.markerRow = false;
            this.width = pos + markerAdvance;
        }
        st.add(n);
        this.starts = st.toArray();
        this.count = starts.length - 1;
    }

    /** Advance of {@code cp} at {@code x} as it is displayed. */
    private double advance(int cp, double x) {
        if (cp == '\t') {
            return tabSpaces(x) * space;
        }
        if (cp < 0x20 || cp == 0x7F) {
            return p.fonts().advance(visible((char) cp));
        }
        return p.fonts().advance(cp);
    }

    private int tabSpaces(double x) {
        long col = Math.round(x / space);
        return (int) (tabWidth - Math.floorMod(col, tabWidth));
    }

    @Override
    LongLineHighlight highlight() {
        return highlight;
    }

    @Override
    boolean refresh() {
        if (highlight == null || highlight.version() == version) {
            return false;
        }
        version = highlight.version();
        setLineStyle(highlight.lineStyle());
        segments.clear();
        chunks.clear();
        return true;
    }

    // ------------------------------------------------------------------ rows and segments

    @Override
    int rowCount() {
        return wrap ? count + (markerRow ? 1 : 0) : 1;
    }

    @Override
    int rowStart(int r) {
        return wrap && r < count ? starts[r] : wrap ? src.length() : 0;
    }

    @Override
    int rowEnd(int r) {
        return wrap && r + 1 < count ? starts[r + 1] : text.length();
    }

    @Override
    int rowOf(int index) {
        if (!wrap) {
            return 0;
        }
        return Math.min(count - 1, pieceOf(index));
    }

    @Override
    List<Segment> segments(int r, double x0, double x1) {
        if (wrap) {
            return List.of(segment(r));
        }
        int k = pieceAtX(x0);
        List<Segment> out = new ArrayList<>(4);
        do {
            out.add(segment(k));
            k++;
        } while (k < count && xs[k] < x1);
        return out;
    }

    @Override
    Segment segmentAt(int r, int index) {
        return segment(wrap ? r : Math.min(count - 1, pieceOf(index)));
    }

    @Override
    Segment segmentAtX(int r, double x) {
        return segment(wrap ? r : pieceAtX(x));
    }

    @Override
    double rowWidth(int r) {
        if (wrap) {
            return segment(r).advance();
        }
        return width;
    }

    @Override
    double width() {
        return width;
    }

    /** Row (wrapping) or piece containing the index. */
    private int pieceOf(int index) {
        int k = Arrays.binarySearch(starts, 0, count, index);
        return k >= 0 ? k : Math.max(0, -k - 2);
    }

    /** Piece containing x, clamped to the first and last piece. */
    private int pieceAtX(double x) {
        int k = Arrays.binarySearch(xs, 0, count, x);
        k = k >= 0 ? k : -k - 2;
        return Math.max(0, Math.min(count - 1, k));
    }

    /** Row (wrapping) or piece {@code k} as a segment; {@code k == count} is the marker row. */
    private Segment segment(int k) {
        Segment s = segments.get(k);
        if (s == null) {
            boolean last = k >= count - 1;
            if (k >= count) {
                s = build(src.length(), src.length(), 0, true);
            } else {
                s = build(starts[k], starts[k + 1], wrap ? 0 : xs[k], last && marker != null && !markerRow);
            }
            segments.put(k, s);
        }
        return s;
    }

    private Segment build(int a, int b, double x0, boolean withMarker) {
        ViewConfig cfg = p.cfg();
        boolean hasTab = false;
        for (int i = a; i < b && !hasTab; i++) {
            hasTab = src.charAt(i) == '\t';
        }
        int[] o2d = hasTab ? new int[b - a + 1] : null;
        int[] d2o = hasTab ? new int[(b - a) * tabWidth + 1] : null;
        StringBuilder sb = new StringBuilder(b - a + (withMarker ? marker.length() : 0));
        double x = x0;
        for (int i = a; i < b; ) {
            int cp = src.codePointAt(i);
            int len = Character.charCount(cp);
            if (o2d != null) {
                for (int k = 0; k < len; k++) {
                    o2d[i - a + k] = sb.length() + k;
                }
            }
            if (cp == '\t') {
                int nt = tabSpaces(x);
                for (int k = 0; k < nt; k++) {
                    d2o[sb.length()] = i - a;
                    sb.append(' ');
                }
                x += nt * space;
            } else {
                if (d2o != null) {
                    for (int k = 0; k < len; k++) {
                        d2o[sb.length() + k] = i - a + k;
                    }
                }
                if (cp < 0x20 || cp == 0x7F) {
                    sb.append(visible((char) cp));
                } else {
                    sb.appendCodePoint(cp);
                }
                x += advance(cp, x);
            }
            i += len;
        }
        if (o2d != null) {
            o2d[b - a] = sb.length();
        }
        int content = sb.length();
        if (withMarker) {
            sb.append(marker);
        }
        String display = sb.toString();
        int end = b >= src.length() ? text.length() : b;
        List<Background> backgrounds = new ArrayList<>();
        if (display.isEmpty()) {
            return new Segment(null, x0, a, end, backgrounds, null, null, a, 0, 0, 0);
        }

        int n = display.length();
        TextStyle[] styles = new TextStyle[n];
        Arrays.fill(styles, 0, content, lineStyle != null ? lineStyle : TextStyle.EMPTY);
        for (Span s : spans(a, b)) {
            int from = local(o2d, Math.max(s.start(), a) - a, content);
            int to = local(o2d, Math.min(s.end(), b) - a, content);
            paint(styles, s.style(), from, to);
        }
        Arrays.fill(styles, content, n, markerStyle(cfg));
        Color lineBg = lineStyle == null ? null : lineStyle.background();
        AttributedString as = attributed(display, styles, lineBg, p.fonts(), cfg, backgrounds);
        TextLayout tl = new TextLayout(as.getIterator(), p.fonts().frc);
        return new Segment(tl, x0, a, end, backgrounds, o2d, d2o, a, 0, content, n);
    }

    private static int local(int[] o2d, int i, int content) {
        return Math.min(o2d == null ? i : o2d[i], content);
    }

    // ------------------------------------------------------------------ highlighting

    /** Match rule and search spans overlapping {@code [a, b)}, ordered bottom to top. */
    private List<Span> spans(int a, int b) {
        if (a >= b || highlight == null) {
            return List.of();
        }
        int k0 = a / CHUNK;
        int k1 = (b - 1) / CHUNK;
        List<Span> out = new ArrayList<>();
        for (int k = k0; k <= k1; k++) {
            for (Span s : chunks.computeIfAbsent(k, highlight::spans)) {
                // a span reaching into chunk k from before is among those of chunk k - 1 already
                if (s.end() > a && s.start() < b && (k == k0 || s.start() >= k * CHUNK)) {
                    out.add(s);
                }
            }
        }
        if (k1 > k0) {
            out.sort(Comparator.comparingInt(Span::layer));
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private static <V> Map<Integer, V> lru(int max) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, V> e) {
                return size() > max;
            }
        };
    }

    private static final class Ints {
        private int[] a;
        private int n;

        Ints(int capacity) {
            a = new int[Math.max(4, capacity)];
        }

        void add(int v) {
            if (n == a.length) {
                a = Arrays.copyOf(a, n * 2);
            }
            a[n++] = v;
        }

        int[] toArray() {
            return Arrays.copyOf(a, n);
        }
    }

    private static final class Doubles {
        private double[] a;
        private int n;

        Doubles(int capacity) {
            a = new double[Math.max(4, capacity)];
        }

        void add(double v) {
            if (n == a.length) {
                a = Arrays.copyOf(a, n * 2);
            }
            a[n++] = v;
        }

        double[] toArray() {
            return Arrays.copyOf(a, n);
        }
    }
}
