package de.pkmd.tailor.io;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/** One index snapshot of a log file. */
public record FileLines(LogFile file, LineIndex index, long generation) implements Lines {

    @Override
    public long lineCount() {
        return index.lineCount();
    }

    @Override
    public long completeLines() {
        return index.completeLines();
    }

    @Override
    public String line(long n) {
        return file.line(index, n);
    }

    @Override
    public long truncatedLength(long n) {
        LogFile.Block b = file.block(index, LineIndex.blockOf(n));
        return b == null ? -1 : b.truncatedLength((int) (n - b.firstLine()));
    }

    @Override
    public long forEachLine(long from, long to, LogFile.LineVisitor visitor, BooleanSupplier cancelled)
            throws IOException {
        return file.forEachLine(index, from, to, visitor, cancelled);
    }

    @Override
    public long sameAs(Lines older) {
        if (older instanceof FileLines o && o.file == file && o.generation == generation) {
            return Math.min(o.completeLines(), lineCount());
        }
        return 0;
    }
}
