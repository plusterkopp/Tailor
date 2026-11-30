package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.HighlightProfile;
import de.pkmd.tailor.highlight.HighlightRule;
import de.pkmd.tailor.highlight.HighlightRule.Scope;
import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.LongLineHighlight;
import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LineLayoutTest {

    private static LineLayout.Params params(float wrapWidth, Highlighter h) {
        ViewConfig cfg = ViewConfig.from(new Settings());
        FontRenderContext frc = new FontRenderContext(new AffineTransform(), true, false);
        return new LineLayout.Params(cfg, new FontSet(cfg.font(), frc), h, null, wrapWidth);
    }

    private static String words(int length) {
        StringBuilder sb = new StringBuilder(length + 40);
        int i = 0;
        while (sb.length() < length) {
            sb.append("order ").append(i++).append(" processed\tfor customer, ");
        }
        return sb.substring(0, length);
    }

    @Test
    void laysOutLongLinesPieceByPiece() {
        LineLayout.Params p = params(0, Highlighter.NONE);
        assertInstanceOf(ShortLineLayout.class, LineLayout.build("a".repeat(LineLayout.LONG_LINE), -1, p));
        assertInstanceOf(LongLineLayout.class, LineLayout.build("a".repeat(LineLayout.LONG_LINE + 1), -1, p));
    }

    @Test
    void wrapsLongLinesAfterWhitespaceIntoRowsThatFit() {
        float width = 600;
        LineLayout.Params p = params(width, Highlighter.NONE);
        String text = words(60_000);
        LineLayout l = LineLayout.build(text, -1, p);
        assertTrue(l.rowCount() > 50);
        assertEquals(0, l.rowStart(0));
        assertEquals(text.length(), l.rowEnd(l.rowCount() - 1));
        double hang = 4 * p.fonts().spaceWidth + 1; // whitespace may hang over the edge
        for (int r = 0; r < l.rowCount(); r++) {
            if (r > 0) {
                assertEquals(l.rowEnd(r - 1), l.rowStart(r));
                assertTrue(Character.isWhitespace(text.charAt(l.rowStart(r) - 1)), "row " + r);
            }
            assertEquals(r, l.rowOf(l.rowStart(r)));
            assertTrue(l.rowWidth(r) <= width + hang, "row " + r + " is " + l.rowWidth(r) + " wide");
        }
    }

    @Test
    void mapsPositionsOfUnwrappedLongLines() {
        String text = words(20_000);
        LineLayout l = LineLayout.build(text, -1, params(0, Highlighter.NONE));
        assertEquals(1, l.rowCount());
        for (int i : new int[]{0, 1, 255, 256, 257, 5000, 12345, text.length() - 1, text.length()}) {
            assertEquals(i, l.hitTest(0, l.caretX(0, i) + 0.5), "index " + i);
        }
        // the measured width agrees with the laid out text
        assertEquals(l.width(), l.caretX(0, text.length()), 1.0);
        double x0 = l.caretX(0, 5000);
        List<LineLayout.Segment> segs = l.segments(0, x0, x0 + 900);
        assertTrue(segs.getFirst().x <= x0);
        assertTrue(segs.getLast().x + segs.getLast().advance() >= x0 + 900);
        for (int k = 1; k < segs.size(); k++) {
            assertEquals(segs.get(k - 1).end, segs.get(k).start);
            assertEquals(segs.get(k - 1).x + segs.get(k - 1).advance(), segs.get(k).x, 1.0);
        }
    }

    @Test
    void mapsTabsAndControlCharacters() {
        String text = "a\tbb\tccc\u0001d ".repeat(400);
        for (float wrap : new float[]{0, 500}) {
            LineLayout l = LineLayout.build(text, -1, params(wrap, Highlighter.NONE));
            for (int i = 0; i < 300; i++) {
                int r = l.rowOf(i);
                assertEquals(i, l.hitTest(r, l.caretX(r, i) + 0.5), "index " + i + " wrap " + wrap);
            }
        }
    }

    @Test
    void highlightsMatchesAcrossPiecesAndChunks() {
        HighlightRule rule = new HighlightRule("e", "ERROR", Scope.MATCH, null, "#FFCC00");
        Highlighter h = Highlighter.compile(new HighlightProfile("p", List.of(rule)));
        int boundary = LongLineLayout.CHUNK; // also a piece boundary
        String text = "x".repeat(boundary - 2) + "ERROR" + "y".repeat(500);
        LineLayout l = LineLayout.build(text, -1, params(0, h));
        Color c = new Color(0xFFCC00);
        for (int pass = 0; pass < 2; pass++) {
            // first as found around the chunk, then as found by the scan of the whole line
            assertEquals(List.of(new LineLayout.Background(LongLineLayout.PIECE - 2, LongLineLayout.PIECE, c)),
                    l.segmentAt(0, boundary - 1).backgrounds);
            assertEquals(List.of(new LineLayout.Background(0, 3, c)), l.segmentAt(0, boundary).backgrounds);
            complete(l);
        }
    }

    @Test
    void colorsLongLinesByLineRulesMatchingAnywhere() throws InterruptedException {
        HighlightRule rule = new HighlightRule("e", "ERROR", Scope.LINE, null, "#FFCCCC");
        Highlighter h = Highlighter.compile(new HighlightProfile("p", List.of(rule)));
        LineLayout l = LineLayout.build(words(500_000) + " ERROR", -1, params(600, h));
        assertNull(l.lineBackground);
        complete(l);
        assertEquals(new Color(0xFFCCCC), l.lineBackground);
        assertFalse(l.refresh());
    }

    /** Lets the background highlighting finish and takes it up. */
    private static void complete(LineLayout l) {
        LongLineHighlight h = l.highlight();
        h.watch(() -> { });
        long until = System.nanoTime() + 20_000_000_000L;
        while (!h.isComplete()) {
            assertTrue(System.nanoTime() < until, "highlighting did not finish");
            Thread.onSpinWait();
        }
        l.refresh();
    }

    @Test
    void endsTruncatedLongLinesWithAMarker() {
        String text = "z".repeat(5000);
        LineLayout unwrapped = LineLayout.build(text, 30_000_000, params(0, Highlighter.NONE));
        assertTrue(unwrapped.width() > unwrapped.caretX(0, text.length()) + 50);
        assertEquals(text.length(), unwrapped.hitTest(0, unwrapped.width() + 100));
        LineLayout wrapped = LineLayout.build(text, 30_000_000, params(400, Highlighter.NONE));
        int last = wrapped.rowCount() - 1;
        assertEquals(text.length(), wrapped.hitTest(last, 10_000));
        assertTrue(wrapped.rowWidth(last) > 0);
    }
}
