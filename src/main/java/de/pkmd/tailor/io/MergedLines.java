package de.pkmd.tailor.io;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * One state of a {@link LogMerge}: which file each merged line comes from. Stores one byte per
 * line and, every {@value LogMerge#STEP} lines, how many lines of each file come before; the line
 * texts are read from the files.
 */
public final class MergedLines implements Lines {

    /** Lines read from the files at a time when streaming. */
    private static final int BATCH = 2048;

    private final LogMerge merge;
    private final long generation;
    private final long version;
    private final long count;
    private final long complete;
    private final byte[][] chunks;
    private final long[][] marks;
    private final FileLines[] files;
    private final TimeFormat[] formats;

    MergedLines(LogMerge merge, long generation, long version, long count, long complete, byte[][] chunks,
                long[][] marks, FileLines[] files, TimeFormat[] formats) {
        this.merge = merge;
        this.generation = generation;
        this.version = version;
        this.count = count;
        this.complete = complete;
        this.chunks = chunks;
        this.marks = marks;
        this.files = files;
        this.formats = formats;
    }

    public LogMerge merge() {
        return merge;
    }

    /** Changes when the merge started over, e.g. after a file was rotated. */
    public long generation() {
        return generation;
    }

    public long version() {
        return version;
    }

    /** Number of merged files. */
    public int fileCount() {
        return files.length;
    }

    /** The state of file {@code f} this merge state shows. */
    public FileLines file(int f) {
        return files[f];
    }

    /** The time stamp format of file {@code f}, or null if none was found. */
    public TimeFormat format(int f) {
        return formats[f];
    }

    @Override
    public long lineCount() {
        return count;
    }

    @Override
    public long completeLines() {
        return complete;
    }

    /** Index of the file line {@code n} comes from. */
    public int origin(long n) {
        return chunks[(int) (n >>> LogMerge.CHUNK_SHIFT)][(int) (n & LogMerge.CHUNK_MASK)];
    }

    /** Line number in its file of line {@code n}. */
    public long originLine(long n) {
        return LogMerge.originLine(chunks, marks, files.length, n);
    }

    /** Merged line number of line {@code line} of file {@code f}, or -1 if it is not merged. */
    public long position(int f, long line) {
        return LogMerge.position(chunks, marks, files.length, count, f, line);
    }

    /** Start and end of the time stamp in {@code text}, line {@code n}, or null. */
    public int[] timeStamp(long n, String text) {
        TimeFormat tf = formats[origin(n)];
        return tf == null ? null : tf.find(text);
    }

    @Override
    public String line(long n) {
        if (n < 0 || n >= count) {
            return "";
        }
        return files[origin(n)].line(originLine(n));
    }

    @Override
    public long truncatedLength(long n) {
        if (n < 0 || n >= count) {
            return -1;
        }
        return files[origin(n)].truncatedLength(originLine(n));
    }

    @Override
    public long forEachLine(long from, long to, LogFile.LineVisitor visitor, BooleanSupplier cancelled)
            throws IOException {
        to = Math.min(to, count);
        int k = files.length;
        long visited = 0;
        long pos = Math.max(0, from);
        while (pos < to && !cancelled.getAsBoolean()) {
            long end = Math.min(to, pos + BATCH);
            long[] a = LogMerge.positionsAt(chunks, marks, k, pos);
            long[] b = LogMerge.positionsAt(chunks, marks, k, end);
            String[][] texts = new String[k][];
            for (int f = 0; f < k; f++) {
                if (b[f] > a[f]) {
                    String[] t = new String[(int) (b[f] - a[f])];
                    long base = a[f];
                    texts[f] = t;
                    files[f].forEachLine(a[f], b[f], (line, text) -> {
                        t[(int) (line - base)] = text;
                        return true;
                    }, cancelled);
                }
            }
            int[] next = new int[k];
            for (long n = pos; n < end; n++) {
                int f = origin(n);
                String text = texts[f][next[f]++];
                visited++;
                if (!visitor.visit(n, text == null ? "" : text)) {
                    return visited;
                }
            }
            pos = end;
        }
        return visited;
    }

    @Override
    public long sameAs(Lines older) {
        if (older instanceof MergedLines o && o.merge == merge && o.generation == generation) {
            return Math.min(Math.min(o.complete, count), merge.unchangedSince(o.version));
        }
        return 0;
    }
}
