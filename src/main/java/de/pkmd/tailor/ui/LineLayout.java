package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.LongLineHighlight;
import de.pkmd.tailor.highlight.TextStyle;

import java.awt.Color;
import java.awt.Font;
import java.awt.font.TextAttribute;
import java.awt.font.TextHitInfo;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.List;
import java.util.regex.Pattern;

import static de.pkmd.tailor.Messages.tr;

/**
 * A log line prepared for painting: tabs expanded, control characters made visible, styles from
 * all highlight layers resolved per character, and broken into rows if wrapping.
 * <p>
 * Each row consists of one or more {@link Segment}s, a {@link TextLayout} each, placed at an x
 * offset within the row. Character positions passed to and returned by the methods here are
 * indices into the original line text; segments map them to their display text.
 * <p>
 * Lines up to {@value #LONG_LINE} characters are laid out as a whole ({@link ShortLineLayout}).
 * Longer lines ({@link LongLineLayout}) are only measured up front; segments, and the highlighting
 * they need, are built when they are painted, so the cost depends on what is visible, not on the
 * length of the line. Where rules match in the whole line is found out in the background
 * ({@link LongLineHighlight}); {@link #refresh()} takes up the results.
 */
abstract sealed class LineLayout permits ShortLineLayout, LongLineLayout {

    /** Lines longer than this many characters are laid out piece by piece. */
    static final int LONG_LINE = 2048;

    /** Background run in the local display coordinates of a segment. */
    record Background(int start, int end, Color color) {
    }

    /** Everything needed to lay out lines; one instance per view state. */
    record Params(ViewConfig cfg, FontSet fonts, Highlighter highlighter, Pattern search, float wrapWidth) {
    }

    /** A laid-out part of a row: its text, where it is placed, and which characters it shows. */
    static final class Segment {
        /** Null if there is nothing to draw. */
        final TextLayout layout;
        /** Offset from the start of the row. */
        final double x;
        /** Original character range shown, {@code [start, end)}. */
        final int start;
        final int end;
        final List<Background> backgrounds;
        /** (index - origBase) → display index, null if identical. */
        private final int[] o2d;
        /** Display index → index - origBase, null if identical. */
        private final int[] d2o;
        private final int origBase;
        /** Display index of the segment's first character. */
        private final int dispBase;
        /** Display index at which the line content ends (a truncation marker may follow). */
        private final int dispContentEnd;
        /** Number of characters in {@link #layout}. */
        private final int length;

        Segment(TextLayout layout, double x, int start, int end, List<Background> backgrounds, int[] o2d, int[] d2o,
                int origBase, int dispBase, int dispContentEnd, int length) {
            this.layout = layout;
            this.x = x;
            this.start = start;
            this.end = end;
            this.backgrounds = backgrounds;
            this.o2d = o2d;
            this.d2o = d2o;
            this.origBase = origBase;
            this.dispBase = dispBase;
            this.dispContentEnd = dispContentEnd;
            this.length = length;
        }

        /** Character index in {@link #layout} for an original index, clamped to this segment's content. */
        int toLocal(int index) {
            int o = Math.max(start, Math.min(index, end)) - origBase;
            int d = o2d == null ? o : o2d[Math.min(o, o2d.length - 1)];
            d = Math.min(d, dispContentEnd);
            return Math.max(0, Math.min(d - dispBase, length));
        }

        /** Original index for a character index in {@link #layout}. */
        int toOriginal(int local) {
            int d = local + dispBase;
            if (d >= dispContentEnd) {
                return end;
            }
            int o = d2o == null ? d : d2o[Math.max(0, Math.min(d, d2o.length - 1))];
            return Math.max(start, Math.min(o + origBase, end));
        }

        double advance() {
            return layout == null ? 0 : layout.getAdvance();
        }
    }

    final String text;
    /** Combined style of the line rules, or null. */
    TextStyle lineStyle;
    Color lineBackground;

    LineLayout(String text, TextStyle lineStyle) {
        this.text = text;
        setLineStyle(lineStyle);
    }

    final void setLineStyle(TextStyle style) {
        lineStyle = style;
        lineBackground = style == null ? null : style.background();
    }

    /** Highlighting still being worked out in the background, or null. */
    LongLineHighlight highlight() {
        return null;
    }

    /** Takes up what background highlighting found since; true if anything may look different. */
    boolean refresh() {
        return false;
    }

    static LineLayout build(String text, long truncatedLength, Params p) {
        int max = p.cfg().maxDisplayChars();
        String src = text.length() > max ? cut(text, max) : text;
        String marker = null;
        if (truncatedLength > 0 || src.length() < text.length()) {
            long full = truncatedLength > 0 ? truncatedLength : text.length();
            marker = "  … [" + tr("line.truncated", Format.bytes(full)) + "]";
        }
        return src.length() > LONG_LINE
                ? new LongLineLayout(text, src, marker, p)
                : ShortLineLayout.build(text, src, marker, p);
    }

    abstract int rowCount();

    /** First original index shown in row {@code r}. */
    abstract int rowStart(int r);

    /** End (exclusive) of the original range shown in row {@code r}. */
    abstract int rowEnd(int r);

    /** Row showing the original index (the start of a row belongs to that row). */
    abstract int rowOf(int index);

    /** Segments of row {@code r} intersecting {@code [x0, x1)} (relative to the row start), in order. */
    abstract List<Segment> segments(int r, double x0, double x1);

    /** Segment of row {@code r} that shows the original index, or the nearest one. */
    abstract Segment segmentAt(int r, int index);

    /** Segment of row {@code r} at {@code x}, or the nearest one. */
    abstract Segment segmentAtX(int r, double x);

    /** Width of row {@code r}, including a truncation marker. */
    abstract double rowWidth(int r);

    /** Width of the widest row. */
    abstract double width();

    /** Original index of the insertion point nearest to {@code x} in row {@code r}. */
    final int hitTest(int r, double x) {
        Segment s = segmentAtX(r, x);
        if (s.layout == null) {
            return s.start;
        }
        TextHitInfo hit = s.layout.hitTestChar((float) (x - s.x), 0);
        return s.toOriginal(hit.getInsertionIndex());
    }

    /** X position (relative to the row start) of the original index in row {@code r}. */
    final double caretX(int r, int index) {
        Segment s = segmentAt(r, index);
        if (s.layout == null) {
            return s.x;
        }
        int local = Math.min(s.toLocal(index), s.layout.getCharacterCount());
        return s.x + s.layout.getCaretInfo(TextHitInfo.leading(local))[0];
    }

    // ------------------------------------------------------------------ shared construction helpers

    static TextStyle markerStyle(ViewConfig cfg) {
        return new TextStyle(cfg.dimmed(), null, null, true, null, null);
    }

    static TextStyle searchStyle(ViewConfig cfg) {
        return TextStyle.colors(Color.BLACK, cfg.searchHighlight());
    }

    /** Display character for {@code c}: control characters become their Unicode control pictures. */
    static char visible(char c) {
        return c < 0x20 ? (char) (0x2400 + c) : c == 0x7F ? '␡' : c;
    }

    /**
     * Text with fonts and colors for each run of equal style, and the background runs that differ
     * from the line background (added to {@code backgrounds}).
     */
    static AttributedString attributed(String display, TextStyle[] styles, Color lineBg, FontSet fonts,
                                       ViewConfig cfg, List<Background> backgrounds) {
        AttributedString as = new AttributedString(display);
        int n = display.length();
        int runStart = 0;
        TextStyle runStyle = styles[0];
        int runFont = fonts.fontFor(display.codePointAt(0));
        for (int i = 0; i <= n; ) {
            int cp = i < n ? display.codePointAt(i) : 0;
            int f = i < n ? fonts.fontFor(cp) : -1;
            TextStyle st = i < n ? styles[i] : null;
            if (i == n || st != runStyle || f != runFont) {
                applyRun(as, runStart, i, runStyle, runFont, fonts, cfg);
                Color bg = runStyle.background();
                if (bg != null && !bg.equals(lineBg)) {
                    backgrounds.add(new Background(runStart, i, bg));
                }
                if (i == n) {
                    break;
                }
                runStart = i;
                runStyle = st;
                runFont = f;
            }
            i += Character.charCount(cp);
        }
        return as;
    }

    private static void applyRun(AttributedString as, int start, int end, TextStyle st, int fontIdx, FontSet fonts,
                                 ViewConfig cfg) {
        int style = Font.PLAIN;
        if (st.isBold()) {
            style |= Font.BOLD;
        }
        if (st.isItalic()) {
            style |= Font.ITALIC;
        }
        as.addAttribute(TextAttribute.FONT, fonts.font(fontIdx, style), start, end);
        as.addAttribute(TextAttribute.FOREGROUND, st.foreground() != null ? st.foreground() : cfg.foreground(),
                start, end);
        if (st.isUnderline()) {
            as.addAttribute(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON, start, end);
        }
        if (st.isStrikethrough()) {
            as.addAttribute(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON, start, end);
        }
    }

    /** Puts {@code layer} on top of {@code styles[from, to)}, sharing results for equal inputs. */
    static void paint(TextStyle[] styles, TextStyle layer, int from, int to) {
        TextStyle lastBelow = null;
        TextStyle lastResult = null;
        for (int i = from; i < to; i++) {
            TextStyle below = styles[i];
            if (below != lastBelow) {
                lastBelow = below;
                lastResult = layer.over(below);
            }
            styles[i] = lastResult;
        }
    }

    private static String cut(String s, int max) {
        if (max > 0 && Character.isHighSurrogate(s.charAt(max - 1))) {
            max--;
        }
        return s.substring(0, max);
    }
}
