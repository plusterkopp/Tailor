package de.pkmd.tailor.ui;

import de.pkmd.tailor.io.FileLines;
import de.pkmd.tailor.io.LineIndex;
import de.pkmd.tailor.io.Lines;
import de.pkmd.tailor.io.LogFile;
import de.pkmd.tailor.io.MergedLines;

import java.util.List;

/** Lines shown by a {@link LogView}. Implementations are snapshots and must not change. */
public interface LineSource {

    LineSource EMPTY = of(List.of());

    long lineCount();

    String line(long n);

    /** Byte length in the file if line {@code n} was truncated for display, else -1. */
    default long truncatedLength(long n) {
        return -1;
    }

    /** Line number shown in the gutter (0-based); differs from {@code n} in filtered views. */
    default long lineNumber(long n) {
        return n;
    }

    /** In a merged log, the index of the file line {@code n} comes from; else -1. */
    default int origin(long n) {
        return -1;
    }

    /** In a merged log, the number of line {@code n} in the file it comes from. */
    default long originLine(long n) {
        return lineNumber(n);
    }

    /** In a merged log, start and end of the time stamp in {@code text}, line {@code n}; else null. */
    default int[] timeStamp(long n, String text) {
        return null;
    }

    static LineSource of(List<String> lines) {
        return new LineSource() {
            @Override
            public long lineCount() {
                return lines.size();
            }

            @Override
            public String line(long n) {
                return lines.get((int) n);
            }
        };
    }

    /** A view of one index snapshot of a log file. */
    static LineSource of(LogFile file, LineIndex idx) {
        return of(new FileLines(file, idx, file.generation()));
    }

    /** A view of one state of a log file or of a merged log. */
    static LineSource of(Lines lines) {
        if (lines instanceof MergedLines m) {
            return new LineSource() {
                @Override
                public long lineCount() {
                    return m.lineCount();
                }

                @Override
                public String line(long n) {
                    return m.line(n);
                }

                @Override
                public long truncatedLength(long n) {
                    return m.truncatedLength(n);
                }

                @Override
                public int origin(long n) {
                    return n >= 0 && n < m.lineCount() ? m.origin(n) : -1;
                }

                @Override
                public long originLine(long n) {
                    return m.originLine(n);
                }

                @Override
                public int[] timeStamp(long n, String text) {
                    return m.timeStamp(n, text);
                }
            };
        }
        return new LineSource() {
            @Override
            public long lineCount() {
                return lines.lineCount();
            }

            @Override
            public String line(long n) {
                return lines.line(n);
            }

            @Override
            public long truncatedLength(long n) {
                return lines.truncatedLength(n);
            }
        };
    }
}
