package de.pkmd.tailor.io;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Several log files merged into one by their time stamps, kept up to date as the files grow.
 * <p>
 * Each file keeps its own order; of the lines at the head of each file, the earliest comes next,
 * and of lines with the same time, the one of the file given first. A line without a time stamp,
 * such as a line of a stack trace, has the time of the line above it, so it stays below it; lines
 * before a file's first time stamp come first. Time stamps without an offset are local time; each
 * file's times can be shifted, e.g. for a server whose clock is off.
 * <p>
 * Lines that arrive late, after lines of other files with a later time were merged, are sorted
 * into place: the merge goes back to where they belong and merges again from there. A file that
 * is replaced or truncated makes the merge start over, with a new {@link MergedLines#generation()}.
 * <p>
 * {@link #update} does the work and must not run on more than one thread at a time.
 */
public final class LogMerge {

    static final int CHUNK_SHIFT = 16;
    static final int CHUNK = 1 << CHUNK_SHIFT;
    static final long CHUNK_MASK = CHUNK - 1;
    static final int STEP_SHIFT = 6;
    /** Lines between two records of how many lines of each file come before. */
    static final int STEP = 1 << STEP_SHIFT;
    static final int STEP_MASK = STEP - 1;
    private static final int STEPS_PER_CHUNK = CHUNK >> STEP_SHIFT;
    /** Most files a merge can have. */
    public static final int MAX_FILES = 127;

    private static final int KEY_BATCH = 2048;
    private static final long PUBLISH_MS = 200;
    private static final long DAY = 86_400L * 1_000_000;
    /** Lines searched upwards for the time stamp a line without one takes over. */
    private static final int LOOK_BACK = 4096;
    private static final int LOG_SIZE = 256;

    /**
     * One file to merge.
     *
     * @param format       its time stamp format; null to detect it
     * @param shiftSeconds added to its times
     */
    public record Source(LogFile file, TimeFormat format, long shiftSeconds) {
    }

    private final LogFile[] files;
    private final TimeFormat[] formats;
    private final boolean[] detect;
    private final long[] shift;
    private final int k;
    private final ZoneId zone;
    private final List<TimeFormat> builtIn;
    private final long[] reference;

    // merge state, changed by update() only
    private long generation;
    private final long[] fileGen;
    private final FileLines[] merged;
    private final long[] next;
    private final long[] firm;
    private final long[] carry;
    private final long[] sampled;
    private byte[][] chunks = new byte[0][];
    private long[][] marks = new long[0][];
    private long count;
    private long version;
    private boolean started;
    private volatile MergedLines current;

    /** Merged lines that changed, by the version of the state that has the change first. */
    private record Truncation(long version, long from) {
    }

    private final Deque<Truncation> truncations = new ArrayDeque<>();

    public LogMerge(List<Source> sources) {
        this(sources, ZoneId.systemDefault());
    }

    public LogMerge(List<Source> sources, ZoneId zone) {
        if (sources.isEmpty() || sources.size() > MAX_FILES) {
            throw new IllegalArgumentException("1 to " + MAX_FILES + " files");
        }
        k = sources.size();
        this.zone = zone;
        builtIn = TimeFormat.builtIn(zone);
        files = new LogFile[k];
        formats = new TimeFormat[k];
        detect = new boolean[k];
        shift = new long[k];
        reference = new long[k];
        fileGen = new long[k];
        merged = new FileLines[k];
        next = new long[k];
        firm = new long[k];
        carry = new long[k];
        sampled = new long[k];
        for (int f = 0; f < k; f++) {
            Source s = sources.get(f);
            files[f] = s.file();
            formats[f] = s.format();
            detect[f] = s.format() == null;
            shift[f] = s.shiftSeconds() * 1_000_000;
            fileGen[f] = -1;
        }
        current = snapshot(new FileLines[k], 0);
    }

    public int fileCount() {
        return k;
    }

    public LogFile file(int f) {
        return files[f];
    }

    /** The latest merged state. */
    public MergedLines lines() {
        return current;
    }

    /** True once every file has been read far enough to merge it, i.e. none is still being indexed. */
    public boolean ready() {
        for (LogFile f : files) {
            if (f.state() == LogFile.State.OPENING || f.state() == LogFile.State.INDEXING) {
                return false;
            }
        }
        return true;
    }

    /** Lines before this one are the same in all states since {@code version}. */
    long unchangedSince(long version) {
        synchronized (truncations) {
            long from = Long.MAX_VALUE;
            Truncation oldest = truncations.peekFirst();
            if (oldest != null && truncations.size() == LOG_SIZE && version < oldest.version() - 1) {
                return 0; // older than the log reaches back
            }
            for (Truncation t : truncations) {
                if (t.version() > version) {
                    from = Math.min(from, t.from());
                }
            }
            return from;
        }
    }

    // ------------------------------------------------------------------ updating

    /**
     * Brings the merge up to date with the files.
     *
     * @param progress receives intermediate states now and then during a long merge; may be null
     * @return the new state
     */
    public synchronized MergedLines update(BooleanSupplier cancelled, Consumer<MergedLines> progress)
            throws IOException {
        FileLines[] now = new FileLines[k];
        boolean restart = !started;
        for (int f = 0; f < k; f++) {
            now[f] = files[f].lines();
            if (now[f].generation() != fileGen[f]) {
                restart = true;
                sampled[f] = 0;
            }
        }
        for (int f = 0; f < k; f++) {
            long n = now[f].lineCount();
            if (detect[f] && formats[f] == null && n > sampled[f] && sampled[f] < TimeFormat.DETECT_LINES) {
                sampled[f] = Math.min(n, TimeFormat.DETECT_LINES);
                formats[f] = detect(now[f], cancelled);
                if (formats[f] != null) {
                    restart = true;
                }
            }
        }
        if (restart) {
            started = true;
            generation++;
            count = 0;
            chunks = new byte[0][];
            marks = new long[0][];
            for (int f = 0; f < k; f++) {
                fileGen[f] = now[f].generation();
                next[f] = 0;
                firm[f] = 0;
                carry[f] = TimeFormat.NONE;
                reference[f] = fileDate(files[f]);
            }
            synchronized (truncations) {
                truncations.clear();
            }
        } else {
            long from = Long.MAX_VALUE;
            for (int f = 0; f < k; f++) {
                boolean changed = now[f].lineCount() > next[f] || next[f] > firm[f] && now[f] != merged[f];
                if (changed) {
                    from = Math.min(from, insertionPoint(f, now[f]));
                }
            }
            if (from == Long.MAX_VALUE) {
                return current;
            }
            truncate(from);
        }
        System.arraycopy(now, 0, merged, 0, k);
        merge(now, cancelled, progress);
        for (int f = 0; f < k; f++) {
            firm[f] = Math.min(next[f], now[f].completeLines());
        }
        MergedLines s = snapshot(now, version + 1);
        version = s.version();
        current = s;
        return s;
    }

    private TimeFormat detect(FileLines lines, BooleanSupplier cancelled) throws IOException {
        List<String> sample = new ArrayList<>();
        lines.forEachLine(0, TimeFormat.DETECT_LINES, (n, text) -> sample.add(text), cancelled);
        return TimeFormat.detect(sample, builtIn);
    }

    private static long fileDate(LogFile f) {
        try {
            return Files.getLastModifiedTime(f.path()).toMillis() * 1000;
        } catch (IOException | RuntimeException e) {
            return System.currentTimeMillis() * 1000;
        }
    }

    /**
     * Where the merge has to start again for the lines of file {@code f} from its first line not yet
     * firmly merged: after the lines that come before it. Searches from the end, as late lines
     * usually belong shortly before it.
     */
    private long insertionPoint(int f, FileLines now) {
        long r = firm[f];
        long q = r == 0 ? 0 : position(chunks, marks, k, count, f, r - 1) + 1;
        if (r >= now.lineCount()) {
            return q; // nothing more but a merged line that is gone
        }
        long before = r == next[f] ? carry[f] : keyBefore(f, r, now);
        long key = key(f, now.line(r), before, yearOf(f, before));
        // a line merged while it was still being written is merged again
        long hi = r < next[f] ? position(chunks, marks, k, count, f, r) : count;
        // positions >= hi: lines that come after the first new line
        long step = 1;
        while (hi > q) {
            long probe = Math.max(q, hi - step);
            if (!comesAfter(probe, f, r, key)) {
                long lo = probe;
                while (hi - lo > 1) {
                    long mid = (lo + hi) >>> 1;
                    if (comesAfter(mid, f, r, key)) {
                        hi = mid;
                    } else {
                        lo = mid;
                    }
                }
                return hi;
            }
            hi = probe;
            step *= 2;
        }
        return hi;
    }

    /**
     * True if merged line {@code p}, of another file than {@code f}, comes after line {@code r} of
     * {@code f} with time {@code key}.
     */
    private boolean comesAfter(long p, int f, long r, long key) {
        int g = chunks[(int) (p >>> CHUNK_SHIFT)][(int) (p & CHUNK_MASK)];
        if (g == f) {
            return false; // not in the range searched, which no line of f lies in
        }
        long line = originLine(chunks, marks, k, p);
        long kg = keyAt(g, line, merged[g]);
        return kg > key || kg == key && g > f;
    }

    /** The time of line {@code line} of file {@code g}, looking upwards if it has no time stamp. */
    private long keyAt(int g, long line, FileLines lines) {
        TimeFormat tf = formats[g];
        if (tf == null) {
            return TimeFormat.NONE;
        }
        int year = yearOf(g, carry[g]);
        for (long l = line; l >= Math.max(0, line - LOOK_BACK); l--) {
            long t = tf.parse(lines.line(l), year);
            if (t != TimeFormat.NONE) {
                return t + shift[g];
            }
        }
        return TimeFormat.NONE;
    }

    /** The time a line {@code line} of {@code f} without a time stamp would take over. */
    private long keyBefore(int f, long line, FileLines lines) {
        return line == 0 ? TimeFormat.NONE : keyAt(f, line - 1, lines);
    }

    /** Year of a time, for time stamps without one; the year of the file's date before the first. */
    private int yearOf(int f, long key) {
        long micros = key == TimeFormat.NONE ? reference[f] : key - shift[f];
        return Instant.ofEpochSecond(Math.floorDiv(micros, 1_000_000)).atZone(zone).getYear();
    }

    /**
     * Time of a line of {@code f}, given the time {@code before} of the line above: its own time
     * stamp, or else {@code before}. A time stamp without a year is not taken to be after the
     * file's date, nor half a year before the line above.
     */
    private long key(int f, String text, long before, int year) {
        TimeFormat tf = formats[f];
        if (tf == null) {
            return before;
        }
        long t = tf.parse(text, year);
        if (t == TimeFormat.NONE) {
            return before;
        }
        if (!tf.hasYear()) {
            if (before == TimeFormat.NONE && t > reference[f] + 2 * DAY) {
                t = tf.parse(text, year - 1);
            } else if (before != TimeFormat.NONE && t + shift[f] < before - 182 * DAY) {
                t = tf.parse(text, year + 1);
            }
        }
        return t + shift[f];
    }

    /** Drops merged lines from {@code from} on, keeping the states that were handed out intact. */
    private void truncate(long from) {
        if (from >= count) {
            return;
        }
        long[] pos = positionsAt(chunks, marks, k, from);
        FileLines[] lines = merged.clone();
        for (int f = 0; f < k; f++) {
            next[f] = pos[f];
            firm[f] = Math.min(firm[f], pos[f]);
            carry[f] = keyBefore(f, pos[f], lines[f]);
        }
        count = from;
        int c = (int) (from >>> CHUNK_SHIFT);
        chunks = chunks.clone();
        marks = marks.clone();
        for (int i = c; i < chunks.length; i++) {
            if (i == c && (from & CHUNK_MASK) != 0) {
                chunks[i] = chunks[i].clone();
                marks[i] = marks[i].clone();
            } else {
                chunks[i] = null;
                marks[i] = null;
            }
        }
        synchronized (truncations) {
            if (truncations.size() == LOG_SIZE) {
                truncations.removeFirst();
            }
            truncations.addLast(new Truncation(version + 1, from));
        }
    }

    /** Reads the times of the next lines of one file, a batch at a time. */
    private final class Cursor {
        final int f;
        final FileLines lines;
        final long end;
        final long[] keys = new long[KEY_BATCH];
        long base;
        int size;
        int i;
        long before;
        int year;

        Cursor(int f, FileLines lines, long end) {
            this.f = f;
            this.lines = lines;
            this.end = end;
            base = next[f];
            before = carry[f];
            year = yearOf(f, before);
        }

        boolean fill(BooleanSupplier cancelled) throws IOException {
            base += size;
            i = 0;
            size = (int) Math.min(KEY_BATCH, end - base);
            if (size <= 0) {
                return false;
            }
            int[] got = {0};
            lines.forEachLine(base, base + size, (n, text) -> {
                long key = key(f, text, before, year);
                if (key != before && key != TimeFormat.NONE && !formats[f].hasYear()) {
                    year = yearOf(f, key);
                }
                before = key;
                keys[(int) (n - base)] = key;
                got[0] = (int) (n - base) + 1;
                return true;
            }, cancelled);
            for (int j = got[0]; j < size; j++) {
                keys[j] = before; // the file shrank meanwhile; it is merged again
            }
            return true;
        }

        long head() {
            return keys[i];
        }

        /** Moves to the next line; false at the end. */
        boolean advance(BooleanSupplier cancelled) throws IOException {
            i++;
            return i < size || fill(cancelled);
        }
    }

    /** K-way merge of each file's lines from {@code next} to the end of {@code now}. */
    private void merge(FileLines[] now, BooleanSupplier cancelled, Consumer<MergedLines> progress)
            throws IOException {
        Cursor[] heap = new Cursor[k];
        int n = 0;
        for (int f = 0; f < k; f++) {
            if (next[f] < now[f].lineCount()) {
                Cursor c = new Cursor(f, now[f], now[f].lineCount());
                if (c.fill(cancelled)) {
                    heap[n++] = c;
                }
            }
        }
        for (int i = n / 2 - 1; i >= 0; i--) {
            siftDown(heap, n, i);
        }
        long lastPublish = System.currentTimeMillis();
        int sinceCheck = 0;
        while (n > 0) {
            Cursor c = heap[0];
            append(c.f);
            carry[c.f] = c.head();
            if (c.advance(cancelled)) {
                siftDown(heap, n, 0);
            } else {
                heap[0] = heap[--n];
                heap[n] = null;
                siftDown(heap, n, 0);
            }
            if (++sinceCheck == 4096) {
                sinceCheck = 0;
                if (cancelled.getAsBoolean()) {
                    return;
                }
                long t = System.currentTimeMillis();
                if (progress != null && t - lastPublish > PUBLISH_MS) {
                    lastPublish = t;
                    MergedLines s = snapshot(now, version + 1);
                    version = s.version();
                    current = s;
                    progress.accept(s);
                }
            }
        }
    }

    private static boolean before(Cursor a, Cursor b) {
        long ka = a.head();
        long kb = b.head();
        return ka < kb || ka == kb && a.f < b.f;
    }

    private static void siftDown(Cursor[] heap, int n, int i) {
        while (true) {
            int l = 2 * i + 1;
            if (l >= n) {
                return;
            }
            int m = l + 1 < n && before(heap[l + 1], heap[l]) ? l + 1 : l;
            if (!before(heap[m], heap[i])) {
                return;
            }
            Cursor t = heap[m];
            heap[m] = heap[i];
            heap[i] = t;
            i = m;
        }
    }

    private void append(int f) {
        long n = count;
        int c = (int) (n >>> CHUNK_SHIFT);
        int w = (int) (n & CHUNK_MASK);
        if ((w & STEP_MASK) == 0) {
            if (c >= chunks.length) {
                int len = Math.max(c + 1, chunks.length * 2);
                chunks = Arrays.copyOf(chunks, len);
                marks = Arrays.copyOf(marks, len);
            }
            if (chunks[c] == null) {
                chunks[c] = new byte[CHUNK];
                marks[c] = new long[STEPS_PER_CHUNK * k];
            }
            int base = (w >>> STEP_SHIFT) * k;
            System.arraycopy(next, 0, marks[c], base, k);
        }
        chunks[c][w] = (byte) f;
        next[f]++;
        count++;
    }

    private MergedLines snapshot(FileLines[] now, long v) {
        long complete = count;
        for (int f = 0; f < k; f++) {
            if (now[f] != null && next[f] > now[f].completeLines()) {
                complete = Math.min(complete, position(chunks, marks, k, count, f, now[f].completeLines()));
            }
        }
        return new MergedLines(this, generation, v, count, complete, chunks, marks, now.clone(), formats.clone());
    }

    // ------------------------------------------------------------------ reading the stored merge

    /** How many lines of each file come before merged line {@code n}. */
    static long[] positionsAt(byte[][] chunks, long[][] marks, int k, long n) {
        long[] pos = new long[k];
        if (n == 0) {
            return pos;
        }
        long last = n - 1; // the step of the last line before n has a record
        int c = (int) (last >>> CHUNK_SHIFT);
        int w = (int) (last & CHUNK_MASK);
        int s = w >>> STEP_SHIFT;
        System.arraycopy(marks[c], s * k, pos, 0, k);
        byte[] ch = chunks[c];
        for (int i = s << STEP_SHIFT; i <= w; i++) {
            pos[ch[i]]++;
        }
        return pos;
    }

    static long originLine(byte[][] chunks, long[][] marks, int k, long n) {
        int c = (int) (n >>> CHUNK_SHIFT);
        int w = (int) (n & CHUNK_MASK);
        int s = w >>> STEP_SHIFT;
        byte[] ch = chunks[c];
        int f = ch[w];
        long l = marks[c][s * k + f];
        for (int i = s << STEP_SHIFT; i < w; i++) {
            if (ch[i] == f) {
                l++;
            }
        }
        return l;
    }

    /** Merged position of line {@code line} of file {@code f}, or -1 if it is not among the first {@code count}. */
    static long position(byte[][] chunks, long[][] marks, int k, long count, int f, long line) {
        if (line < 0 || count == 0) {
            return -1;
        }
        long steps = (count + STEP - 1) >>> STEP_SHIFT;
        // last step whose record has at most `line` lines of f before it
        long lo = 0;
        long hi = steps - 1;
        while (lo < hi) {
            long mid = (lo + hi + 1) >>> 1;
            if (mark(marks, k, mid, f) <= line) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        long seen = mark(marks, k, lo, f);
        if (seen > line) {
            return -1;
        }
        long start = lo << STEP_SHIFT;
        long end = Math.min(count, start + STEP);
        for (long p = start; p < end; p++) {
            if (chunks[(int) (p >>> CHUNK_SHIFT)][(int) (p & CHUNK_MASK)] == f) {
                if (seen == line) {
                    return p;
                }
                seen++;
            }
        }
        return -1;
    }

    private static long mark(long[][] marks, int k, long step, int f) {
        int c = (int) (step / STEPS_PER_CHUNK);
        int s = (int) (step % STEPS_PER_CHUNK);
        return marks[c][s * k + f];
    }
}
