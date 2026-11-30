package de.pkmd.tailor.highlight;

import de.pkmd.tailor.highlight.Highlighter.Compiled;
import de.pkmd.tailor.highlight.Highlighter.Span;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Highlighting of a long line, chunk by chunk, exact over the whole line.
 * <p>
 * Highlighting a long line as a whole while painting would be too slow, so it is painted chunk by
 * chunk ({@value #CHUNK} characters), and where the rules match in the whole line is found out in
 * the background, one {@link MatchScan} per rule. Until a rule's scan is done, the rule is applied
 * provisionally: a line rule if it matches in the first {@value MatchScan#PREFIX} characters, a
 * match rule by searching a little around the chunk. That is usually right already. It is wrong
 * for line rules matching only further on, and for matches that start far before the chunk or that
 * the search around the chunk finds out of step with the search from the start of the line.
 * <p>
 * Scans run only while the line is watched, i.e. shown somewhere: see {@link #watch}. When they
 * are done, {@link #version()} changes and the watchers are told, so they paint again.
 */
public final class LongLineHighlight {

    /** Characters per chunk. */
    public static final int CHUNK = 16 * 1024;
    /** How far around a chunk matches are looked for while its scan is not done. */
    static final int AROUND = 4096;

    private final String text;
    private final Highlighter highlighter;
    private final MatchScan[] lineScans;
    /** Match rules bottom layer first, then the search. */
    private final List<Compiled> rules;
    /** Per entry of {@link #rules}; null for lines of a single chunk, which need no scans. */
    private final MatchScan[] matchScans;
    private final List<MatchScan> scans = new ArrayList<>();
    private volatile Runnable listener;

    LongLineHighlight(String text, Highlighter h, Pattern search, TextStyle searchStyle) {
        this.text = text;
        this.highlighter = h;
        lineScans = new MatchScan[h.lineRules.size()];
        for (int i = 0; i < lineScans.length; i++) {
            lineScans[i] = MatchScan.of(text, h.lineRules.get(i).pattern(), MatchScan.Kind.FIRST);
            scans.add(lineScans[i]);
        }
        rules = new ArrayList<>(h.matchRules);
        if (search != null) {
            rules.add(new Compiled(search, searchStyle));
        }
        if (text.length() > CHUNK) {
            matchScans = new MatchScan[rules.size()];
            for (int k = 0; k < matchScans.length; k++) {
                matchScans[k] = MatchScan.of(text, rules.get(k).pattern(), MatchScan.Kind.ALL);
                scans.add(matchScans[k]);
            }
        } else {
            matchScans = null;
        }
    }

    /** Combined style of the line rules found to match so far, or null. */
    public TextStyle lineStyle() {
        TextStyle style = null;
        for (int i = 0; i < lineScans.length; i++) {
            if (lineScans[i].matched()) {
                style = Highlighter.over(style, highlighter.lineRules.get(i).style());
            }
        }
        return style;
    }

    /**
     * Spans of the match rules and search hits overlapping chunk {@code j}, including matches that
     * start in earlier or end in later chunks; ordered bottom to top.
     */
    public List<Span> spans(int j) {
        List<Span> out = new ArrayList<>();
        for (int k = 0; k < rules.size(); k++) {
            Compiled c = rules.get(k);
            int layer = k < highlighter.matchRules.size() ? k : Integer.MAX_VALUE;
            int mark = out.size();
            try {
                MatchScan s = matchScans == null ? null : matchScans[k];
                if (s != null && j < s.known()) {
                    exact(s, j, c, layer, out);
                } else {
                    around(c, j, layer, out);
                }
            } catch (StackOverflowError e) {
                out.subList(mark, out.size()).clear(); // the pattern recurses too deeply for these matches
            }
        }
        return out;
    }

    /** Changes whenever a scan is done, i.e. when the highlighting may have changed. */
    public int version() {
        int v = 0;
        for (MatchScan s : scans) {
            if (s.done()) {
                v++;
            }
        }
        return v;
    }

    public boolean isComplete() {
        return version() == scans.size();
    }

    /**
     * Runs the scans this line still needs while it is shown. {@code listener} is called, on any
     * thread, when one is done.
     */
    public void watch(Runnable listener) {
        this.listener = listener;
        boolean doneMeanwhile = false;
        for (MatchScan s : scans) {
            if (!s.done() && !s.watch(this)) {
                doneMeanwhile = true;
            }
        }
        if (doneMeanwhile) {
            listener.run();
        }
    }

    /** Stops the scans nobody else watches; watched again, they go on where they were. */
    public void unwatch() {
        for (MatchScan s : scans) {
            s.unwatch(this);
        }
    }

    void scanDone() {
        Runnable l = listener;
        if (l != null) {
            l.run();
        }
    }

    // ------------------------------------------------------------------ finding matches

    /**
     * Matches of a rule in chunk {@code j}, from what its scan recorded: the match covering the
     * start of the chunk, then a search from its end, or from the chunk start, up to the start of
     * the match covering the next chunk's start, or to the chunk end. Matches in that range end in
     * it, so the search can be limited to it, which keeps very long matches from being matched
     * again. Should the limit change the result anyway (possessive quantifiers or atomic groups
     * reaching beyond it), the count or hash differ, and the search is repeated without limit.
     */
    private void exact(MatchScan s, int j, Compiled c, int layer, List<Span> out) {
        int a = j * CHUNK;
        int b = Math.min(text.length(), a + CHUNK);
        int start = a;
        if (s.coverStart[j] >= 0) {
            out.add(new Span(s.coverStart[j], s.coverEnd[j], c.style(), layer));
            start = s.coverEnd[j];
        }
        if (start >= b) {
            return;
        }
        int next = j + 1 < s.chunks ? s.coverStart[j + 1] : -1;
        int mark = out.size();
        int n = 0;
        long hash = 0;
        Matcher m = region(c.pattern().matcher(text), start, next >= 0 ? next : b);
        while (m.find()) {
            if (m.end() > m.start()) {
                out.add(new Span(m.start(), m.end(), c.style(), layer));
                n++;
                hash = MatchScan.mix(hash, m.start(), m.end());
            }
        }
        if (next >= 0) {
            out.add(new Span(next, s.coverEnd[j + 1], c.style(), layer));
            n++;
            hash = MatchScan.mix(hash, next, s.coverEnd[j + 1]);
        }
        if (n != s.count[j] || hash != s.hash[j]) {
            out.subList(mark, out.size()).clear();
            Matcher u = c.pattern().matcher(text);
            if (u.find(start)) {
                do {
                    if (u.start() >= b) {
                        break;
                    }
                    if (u.end() > u.start()) {
                        out.add(new Span(u.start(), u.end(), c.style(), layer));
                    }
                } while (u.find());
            }
        }
    }

    /** Matches of a rule found by searching from a little before chunk {@code j} to a little after it. */
    private void around(Compiled c, int j, int layer, List<Span> out) {
        int a = j * CHUNK;
        int b = Math.min(text.length(), a + CHUNK);
        Matcher m = region(c.pattern().matcher(text), Math.max(0, a - AROUND), Math.min(text.length(), b + AROUND));
        while (m.find() && m.start() < b) {
            if (m.end() > m.start() && m.end() > a) {
                out.add(new Span(m.start(), m.end(), c.style(), layer));
            }
        }
    }

    /**
     * Limits {@code m} to {@code [from, to)}, while lookaround and word boundaries see the text
     * around it and {@code ^} and {@code $} only match at the start and end of the text.
     */
    static Matcher region(Matcher m, int from, int to) {
        return m.useTransparentBounds(true).useAnchoringBounds(false).region(from, to);
    }
}
