package de.pkmd.tailor.highlight;

import de.pkmd.tailor.highlight.HighlightRule.Scope;
import de.pkmd.tailor.highlight.Highlighter.Span;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LongLineHighlightTest {

    private static final int C = LongLineHighlight.CHUNK;

    private static HighlightRule match(String regex) {
        return new HighlightRule("m", regex, Scope.MATCH, "#112233", null).caseSensitive();
    }

    private static LongLineHighlight highlight(String text, HighlightRule... rules) {
        return Highlighter.compile(new HighlightProfile("p", List.of(rules))).forLongLine(text, null, null);
    }

    /** Watches until all scans are done. */
    private static void complete(LongLineHighlight h) throws InterruptedException {
        h.watch(() -> { });
        long until = System.nanoTime() + 20_000_000_000L;
        while (!h.isComplete()) {
            assertTrue(System.nanoTime() < until, "scans did not finish");
            Thread.sleep(5);
        }
    }

    private static List<String> ranges(List<Span> spans) {
        List<String> out = new ArrayList<>();
        for (Span s : spans) {
            out.add(s.start() + "-" + s.end());
        }
        return out;
    }

    /** What a search from the start of the text finds overlapping chunk {@code j}. */
    private static List<String> expected(Pattern p, String text, int j) {
        List<String> out = new ArrayList<>();
        Matcher m = p.matcher(text);
        while (m.find() && m.start() < (j + 1) * C) {
            if (m.end() > m.start() && m.end() > j * C) {
                out.add(m.start() + "-" + m.end());
            }
        }
        return out;
    }

    @Test
    void shortLongLinesAreDecidedRightAway() {
        HighlightRule line = new HighlightRule("l", "ERROR", Scope.LINE, null, "#FFCCCC");
        LongLineHighlight h = highlight("x".repeat(10_000) + " ERROR abc", line, match("abc"));
        assertTrue(h.isComplete());
        assertEquals(new Color(0xFFCCCC), h.lineStyle().background());
        assertEquals(List.of("10007-10010"), ranges(h.spans(0)));
    }

    @Test
    void lineRulesMatchingFarIntoTheLineApplyOnceScanned() throws InterruptedException {
        HighlightRule line = new HighlightRule("l", "ERROR", Scope.LINE, null, "#FFCCCC");
        String text = "x".repeat(3_000_000) + " ERROR";
        LongLineHighlight h = highlight(text, line);
        assertFalse(h.isComplete());
        assertNull(h.lineStyle()); // not in the first characters
        int v = h.version();
        complete(h);
        assertNotEquals(v, h.version());
        assertEquals(new Color(0xFFCCCC), h.lineStyle().background());
    }

    @Test
    void matchesAreFoundInStepWithASearchFromTheStart() throws InterruptedException {
        // "aa" matches at odd positions; searched from around chunk 1, at even ones
        String text = "b" + "a".repeat(2 * C + 100) + "c".repeat(C);
        HighlightRule r = match("aa");
        LongLineHighlight h = highlight(text, r);
        List<String> provisional = ranges(h.spans(1));
        complete(h);
        List<String> exact = ranges(h.spans(1));
        assertEquals(expected(r.compile(), text, 1), exact);
        assertEquals((C - 1) + "-" + (C + 1), exact.getFirst());
        assertNotEquals(provisional, exact);
    }

    @Test
    void longMatchesCoverTheChunksTheySpan() throws InterruptedException {
        String text = "x".repeat(100) + "{" + "y".repeat(3 * C) + "} {z}" + "w".repeat(1000);
        HighlightRule r = match("\\{[^}]*\\}");
        LongLineHighlight h = highlight(text, r);
        complete(h);
        String whole = "100-" + (100 + 3 * C + 2);
        assertEquals(List.of(whole), ranges(h.spans(0)));
        assertEquals(List.of(whole), ranges(h.spans(1)));
        assertEquals(List.of(whole), ranges(h.spans(2)));
        assertEquals(expected(r.compile(), text, 3), ranges(h.spans(3)));
        assertEquals(2, h.spans(3).size());
    }

    @Test
    void searchesLimitedToAChunkAreCheckedAgainstTheScan() throws InterruptedException {
        // an atomic group: limited to chunk 0, the search finds an extra match ending at its end
        int r0 = C - 503;
        String text = "x".repeat(r0) + "a".repeat(C + 2 - r0) + "x".repeat(C);
        HighlightRule r = match("(?>a{1,5})(?=a)");
        LongLineHighlight h = highlight(text, r);
        complete(h);
        List<String> spans = ranges(h.spans(0));
        assertEquals(100, spans.size());
        assertEquals((C - 8) + "-" + (C - 3), spans.getLast());
        assertEquals(expected(r.compile(), text, 0), spans);
    }

    @Test
    void findsCaseInsensitiveLiteralsAsTheRegexEngineDoes() throws InterruptedException {
        // long s, Kelvin sign and dotted I are equal to s, k and i ignoring case
        String unit = "Session TIMEOUT for \u017Fession \u212Aelvin \u0130stanbul sEsSiOn; Timeout ";
        String text = unit.repeat(3 * C / unit.length() + 10);
        for (String word : new String[]{"session", "kelvin", "istanbul", "time out", "timeout"}) {
            HighlightRule regex = new HighlightRule("r", word, Scope.MATCH, "#112233", null);
            HighlightRule literal = new HighlightRule("l", word, Scope.MATCH, "#112233", null);
            literal.setRegex(false);
            for (HighlightRule r : List.of(regex, literal)) {
                Pattern p = r.compile();
                LongLineHighlight h = highlight(text, r);
                complete(h);
                MatchScan scan = MatchScan.of(text, p, MatchScan.Kind.ALL);
                assertTrue(scan.folded(), word);
                int[] count = new int[scan.chunks];
                long[] hash = new long[scan.chunks];
                Matcher m = p.matcher(text);
                while (m.find()) {
                    int k = m.start() / C;
                    count[k]++;
                    hash[k] = MatchScan.mix(hash[k], m.start(), m.end());
                }
                assertTrue(Arrays.equals(count, scan.count), word);
                assertTrue(Arrays.equals(hash, scan.hash), word);
            }
        }
    }

    @Test
    void scansStopOutOfSightAndGoOnWhenBackInSight() throws InterruptedException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; sb.length() < 8_000_000; i++) {
            sb.append("{\"id\":").append(i).append(",\"ts\":\"2024-05-").append(10 + i % 18).append("T12:00\"},");
        }
        String text = sb.toString();
        HighlightRule r = match("\\d{4}-\\d{2}-\\d{2}");
        LongLineHighlight h = highlight(text, r);
        MatchScan scan = MatchScan.of(text, r.compile(), MatchScan.Kind.ALL);
        h.watch(() -> { });
        Thread.sleep(20);
        h.unwatch();
        long until = System.nanoTime() + 2_000_000_000L;
        while (scan.running()) {
            assertTrue(System.nanoTime() < until, "scan did not stop");
            Thread.sleep(1);
        }
        complete(h);
        Pattern p = r.compile();
        int last = (text.length() - 1) / C;
        for (int j : new int[]{0, 1, last / 3, last / 2, last - 1, last}) {
            assertEquals(expected(p, text, j), ranges(h.spans(j)), "chunk " + j);
        }
    }

    @Test
    void slowScansStopPromptly() throws InterruptedException {
        // ~400 steps per position and no match: takes seconds
        String text = "a".repeat(1_000_000);
        HighlightRule r = match("[a-y]{1,200}z");
        LongLineHighlight h = highlight(text, r);
        MatchScan scan = MatchScan.of(text, r.compile(), MatchScan.Kind.ALL);
        h.watch(() -> { });
        Thread.sleep(50);
        assertTrue(scan.running());
        long t0 = System.nanoTime();
        h.unwatch();
        while (scan.running()) {
            assertTrue(System.nanoTime() - t0 < 1_000_000_000L, "scan did not stop");
            Thread.sleep(1);
        }
        assertFalse(scan.done());
    }
}
