package de.pkmd.tailor.highlight;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where one pattern matches in one long text, found by scanning the whole text in the background.
 * <p>
 * {@link Kind#FIRST} finds out whether the pattern matches anywhere (line rules). The first
 * {@value #PREFIX} characters are looked at right away, the rest only if no match is found there.
 * <p>
 * {@link Kind#ALL} goes through the matches as {@link Matcher#find()} finds them from the start of
 * the text, and records for each chunk of {@value LongLineHighlight#CHUNK} characters what it takes
 * to find the matches in it exactly without searching from the start: the match covering the
 * chunk's start, and the number of matches starting in the chunk with a hash of their positions.
 * <p>
 * Scans run while watched, on a pool of threads, and stop soon after the last watcher leaves (the
 * text the matcher reads throws); watched again, they go on from the last match found. Scans are
 * shared through a cache of the most recently used lines (the same string, not just equal text),
 * so views showing the same line, and layouts rebuilt for another width or search, use the same
 * scans.
 * <p>
 * Case-insensitive literals, as most highlight rules are, are searched for case-folded in the
 * case-folded text: Java then uses Boyer-Moore, which is 4 to 6 times faster than ignoring case.
 */
final class MatchScan implements Runnable {

    enum Kind { FIRST, ALL }

    /** Characters a FIRST scan looks at right away. */
    static final int PREFIX = 64 * 1024;
    private static final int CHUNK = LongLineHighlight.CHUNK;
    /** Whether to stop is checked when the matcher reads a position that is a multiple of this. */
    private static final int CHECK_EVERY = 1 << 16;
    private static final int IGNORE_CASE = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    /** Characters of text the cache may keep alive (it keeps the most recently used one in any case). */
    private static final long CACHED_CHARS = 64L << 20;
    /** Regex matching recurses per repetition of a group, so long matches need a deep stack. */
    private static final long STACK_SIZE = 64L << 20;

    private static final ExecutorService POOL;

    static {
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        AtomicInteger seq = new AtomicInteger();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, 10, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(null, r, "highlight-" + seq.incrementAndGet(), STACK_SIZE);
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        pool.allowCoreThreadTimeOut(true);
        POOL = pool;
    }

    /** Scans by the identity of their text, least recently used first. */
    private static final Map<TextId, List<MatchScan>> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static long cachedChars;

    private record TextId(String text) {
        @Override
        public boolean equals(Object o) {
            return o instanceof TextId t && t.text == text;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(text);
        }
    }

    final String text;
    final Pattern pattern;
    final Kind kind;
    /** What the background scan searches for: {@link #pattern}, or its case-folded literal. */
    private Pattern scanPattern;
    private boolean folded;

    /** ALL: number of chunks; the arrays below have one entry per chunk. */
    final int chunks;
    /** Start of the match covering the start of the chunk ({@code start < k * CHUNK < end}), or -1. */
    final int[] coverStart;
    final int[] coverEnd;
    /** Number of non-empty matches starting in the chunk. */
    final int[] count;
    /** Hash of the positions of those matches, see {@link #mix}. */
    final long[] hash;
    /** ALL: chunks {@code [0, known)} are complete. */
    private volatile int known;
    /** ALL: where the search goes on after the last match recorded. */
    private int resumeAt;

    /** FIRST: a match was found. */
    private volatile boolean matched;
    /** Nothing more will be found: the scan is complete, or gave up. */
    private volatile boolean done;
    private volatile boolean stop;

    // guarded by this
    private final Set<LongLineHighlight> watchers = new HashSet<>();
    private boolean running;

    private MatchScan(String text, Pattern pattern, Kind kind) {
        this.text = text;
        this.pattern = pattern;
        this.kind = kind;
        if (kind == Kind.ALL) {
            chunks = Math.max(1, (int) ((text.length() + (long) CHUNK - 1) / CHUNK));
            coverStart = new int[chunks];
            Arrays.fill(coverStart, -1);
            coverEnd = new int[chunks];
            count = new int[chunks];
            hash = new long[chunks];
        } else {
            chunks = 0;
            coverStart = coverEnd = count = null;
            hash = null;
            checkPrefix();
        }
    }

    /** The scan of {@code pattern} over {@code text}, shared if there is one already. */
    static MatchScan of(String text, Pattern pattern, Kind kind) {
        if (kind == Kind.FIRST && text.length() <= PREFIX) {
            return new MatchScan(text, pattern, kind); // decided right away, nothing to share
        }
        synchronized (CACHE) {
            List<MatchScan> scans = CACHE.get(new TextId(text));
            if (scans == null) {
                scans = new ArrayList<>();
                CACHE.put(new TextId(text), scans);
                cachedChars += text.length();
                for (Iterator<Map.Entry<TextId, List<MatchScan>>> it = CACHE.entrySet().iterator();
                     cachedChars > CACHED_CHARS && CACHE.size() > 1; ) {
                    cachedChars -= it.next().getKey().text().length();
                    it.remove();
                }
            }
            for (MatchScan s : scans) {
                if (s.kind == kind && s.pattern.flags() == pattern.flags() && s.pattern.pattern().equals(pattern.pattern())) {
                    return s;
                }
            }
            MatchScan s = new MatchScan(text, pattern, kind);
            scans.add(s);
            return s;
        }
    }

    /**
     * For a case-insensitive literal of at least 4 characters (Boyer-Moore needs that many), the
     * case-folded literal to search case-sensitively in the case-folded text, else null. Folding
     * as {@link #fold} does is what Java's matching ignoring case does with each character.
     */
    private static Pattern foldedLiteral(Pattern p) {
        int flags = p.flags();
        String s = p.pattern();
        if ((flags & ~Pattern.LITERAL) != IGNORE_CASE || s.length() < 4) {
            return null;
        }
        boolean literal = (flags & Pattern.LITERAL) != 0;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isSurrogate(c) || !literal && "\\^$.|?*+()[]{}".indexOf(c) >= 0) {
                return null;
            }
            sb.append(fold(c));
        }
        return Pattern.compile(sb.toString(), Pattern.LITERAL);
    }

    static char fold(char c) {
        return Character.toLowerCase(Character.toUpperCase(c));
    }

    private void checkPrefix() {
        boolean whole = text.length() <= PREFIX;
        Matcher m = pattern.matcher(text);
        if (!whole) {
            LongLineHighlight.region(m, 0, PREFIX);
        }
        try {
            if (m.find()) {
                matched = true;
                done = true;
            } else if (whole) {
                done = true;
            }
        } catch (StackOverflowError e) {
            done = whole; // longer texts are left to the background scan, which has a deeper stack
        }
    }

    boolean done() {
        return done;
    }

    /** Searches for the case-folded literal of the pattern. */
    boolean folded() {
        return foldedLiteral(pattern) != null;
    }

    /** FIRST: a match was found (so far). */
    boolean matched() {
        return matched;
    }

    /** ALL: number of leading chunks whose matches are known. */
    int known() {
        return known;
    }

    static long mix(long hash, int start, int end) {
        return (hash * 31 + start) * 31 + end;
    }

    // ------------------------------------------------------------------ scheduling

    /** Lets the scan run while {@code h} watches it; false if it is done already. */
    synchronized boolean watch(LongLineHighlight h) {
        if (done) {
            return false;
        }
        watchers.add(h);
        stop = false;
        if (!running) {
            running = true;
            POOL.execute(this);
        }
        return true;
    }

    /** Stops the scan if nobody else watches it. */
    synchronized void unwatch(LongLineHighlight h) {
        if (watchers.remove(h) && watchers.isEmpty() && running) {
            stop = true;
        }
    }

    synchronized boolean running() {
        return running;
    }

    @Override
    public void run() {
        try {
            if (!stop) {
                if (scanPattern == null) {
                    Pattern literal = foldedLiteral(pattern);
                    folded = literal != null;
                    scanPattern = folded ? literal : pattern;
                }
                if (kind == Kind.FIRST) {
                    matched = scanPattern.matcher(new Input()).find();
                } else {
                    scanAll();
                }
                done = true;
            }
        } catch (CancellationException e) {
            // stopped; goes on when watched again
        } catch (StackOverflowError | RuntimeException e) {
            done = true; // a pathological pattern: what is known stays, the rest provisional
        } finally {
            finish();
        }
    }

    private void finish() {
        List<LongLineHighlight> notify = null;
        synchronized (this) {
            running = false;
            if (done) {
                notify = new ArrayList<>(watchers);
                watchers.clear();
            } else if (!watchers.isEmpty()) {
                // watched again after being told to stop
                stop = false;
                running = true;
                POOL.execute(this);
            }
        }
        if (notify != null) {
            for (LongLineHighlight h : notify) {
                h.scanDone();
            }
        }
    }

    private void scanAll() {
        Matcher m = scanPattern.matcher(new Input());
        if (resumeAt <= text.length() && m.find(resumeAt)) {
            do {
                record(m.start(), m.end());
            } while (m.find());
        }
        known = chunks;
    }

    private void record(int s, int e) {
        int k = s / CHUNK;
        for (int b = k + 1; b < chunks && (long) b * CHUNK < e; b++) {
            coverStart[b] = s;
            coverEnd[b] = e;
        }
        if (e > s) {
            count[k]++;
            hash[k] = mix(hash[k], s, e);
        }
        resumeAt = e > s ? e : e + 1; // as Matcher.find() goes on after an empty match
        if (k > known) {
            known = Math.min(k, chunks); // all matches starting before chunk k are recorded
        }
    }

    /**
     * The text as the background matcher reads it, case-folded if searching for a folded literal.
     * Throws once the scan is to stop: matchers read every position of what they search, except
     * Boyer-Moore, which skips most, but is quick to finish anyway.
     */
    private final class Input implements CharSequence {

        @Override
        public char charAt(int index) {
            if ((index & (CHECK_EVERY - 1)) == 0 && stop) {
                throw new CancellationException();
            }
            char c = text.charAt(index);
            return folded ? fold(c) : c;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return text.subSequence(start, end);
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
