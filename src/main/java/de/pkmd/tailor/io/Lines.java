package de.pkmd.tailor.io;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * A consistent state of the lines of a log, which only grows at its end, or of a merged log,
 * where lines arriving late are sorted in: line numbers refer to the state, which never changes.
 * Methods may be called on any thread.
 */
public interface Lines {

    long lineCount();

    /** Lines before this one are complete; later ones may still change. */
    long completeLines();

    /** Line text, or "" if it cannot be read. */
    String line(long n);

    /** Byte length in the file if line {@code n} was truncated for display, else -1. */
    long truncatedLength(long n);

    /**
     * Streams lines {@code [from, to)} without caching them.
     *
     * @return number of lines visited
     */
    long forEachLine(long from, long to, LogFile.LineVisitor visitor, BooleanSupplier cancelled) throws IOException;

    /**
     * How many lines at the start are the same here as in {@code older}, an earlier state of the
     * same log: 0 after the log was replaced, else at most {@code older}'s complete lines.
     */
    long sameAs(Lines older);
}
