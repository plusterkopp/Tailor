package de.pkmd.tailor.io;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogMergeTest {

    private static final ZoneId UTC = ZoneId.of("UTC");

    @TempDir
    Path dir;

    private final List<LogFile> open = new ArrayList<>();

    @AfterEach
    void close() {
        open.forEach(LogFile::close);
    }

    private LogFile file(String name, String content) throws IOException {
        Path p = dir.resolve(name);
        Files.writeString(p, content, StandardCharsets.UTF_8);
        LogFile f = new LogFile(p);
        f.poll();
        open.add(f);
        return f;
    }

    private static void append(LogFile f, String s) throws IOException {
        Files.writeString(f.path(), s, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        f.poll();
    }

    private static LogMerge merge(LogFile... files) {
        List<LogMerge.Source> s = new ArrayList<>();
        for (LogFile f : files) {
            s.add(new LogMerge.Source(f, null, 0));
        }
        return new LogMerge(s, UTC);
    }

    private static MergedLines update(LogMerge m) throws IOException {
        return m.update(() -> false, null);
    }

    private static List<String> lines(Lines l) {
        List<String> out = new ArrayList<>();
        for (long i = 0; i < l.lineCount(); i++) {
            out.add(l.line(i));
        }
        return out;
    }

    private static List<String> streamed(Lines l) throws IOException {
        List<String> out = new ArrayList<>();
        l.forEachLine(0, l.lineCount(), (n, text) -> {
            assertEquals(out.size(), n);
            out.add(text);
            return true;
        }, () -> false);
        return out;
    }

    @Test
    void mergesByTimeKeepingContinuationLinesAndHeaders() throws IOException {
        LogFile a = file("a.log", """
                App A starting
                2026-12-08 10:00:01 a1
                2026-12-08 10:00:03 a2
                java.lang.IllegalStateException: boom
                    at x.Y.z(Y.java:1)
                2026-12-08 10:00:05 a3
                """);
        LogFile b = file("b.log", """
                2026-12-08 10:00:02 b1
                2026-12-08 10:00:03 b2
                2026-12-08 10:00:04 b3
                """);
        MergedLines m = update(merge(a, b));
        List<String> expected = List.of(
                "App A starting",
                "2026-12-08 10:00:01 a1",
                "2026-12-08 10:00:02 b1",
                "2026-12-08 10:00:03 a2", // same time: the file given first
                "java.lang.IllegalStateException: boom",
                "    at x.Y.z(Y.java:1)",
                "2026-12-08 10:00:03 b2",
                "2026-12-08 10:00:04 b3",
                "2026-12-08 10:00:05 a3");
        assertEquals(expected, lines(m));
        assertEquals(expected, streamed(m));
        assertEquals(1, m.origin(2));
        assertEquals(0, m.originLine(2));
        assertEquals(4, m.originLine(5));
        assertEquals(5, m.position(0, 4));
        assertEquals(6, m.position(1, 1));
        assertEquals(-1, m.position(1, 3));
        assertEquals(m.lineCount(), m.completeLines());
        assertEquals("ISO", m.format(0).name());
    }

    @Test
    void filesWithDifferentFormatsAndAShift() throws IOException {
        LogFile a = file("a.log", "2026-12-08T10:00:00.500Z a1\n2026-12-08T10:00:02Z a2\n");
        LogFile apache = file("access.log", "1.2.3.4 - - [08/Dec/2026:11:00:01 +0100] \"GET /\" 200\n");
        LogFile late = file("late.log", "08.12.2026 09:59:01 c1\n"); // clock one minute behind
        LogMerge merge = new LogMerge(List.of(new LogMerge.Source(a, null, 0), new LogMerge.Source(apache, null, 0),
                new LogMerge.Source(late, null, 60)), UTC);
        MergedLines m = update(merge);
        assertEquals(List.of("2026-12-08T10:00:00.500Z a1", "1.2.3.4 - - [08/Dec/2026:11:00:01 +0100] \"GET /\" 200",
                "08.12.2026 09:59:01 c1", "2026-12-08T10:00:02Z a2"), lines(m));
        assertEquals("Apache", m.format(1).name());
    }

    @Test
    void customFormatGivenForAFile() throws IOException {
        LogFile a = file("a.log", "2026-12-08 10:00:01 a1\n2026-12-08 10:00:03 a2\n");
        LogFile b = file("b.log", "I 081226 100002 b1\n");
        LogMerge merge = new LogMerge(List.of(new LogMerge.Source(a, null, 0),
                new LogMerge.Source(b, TimeFormat.ofPattern("ddMMyy HHmmss", UTC), 0)), UTC);
        assertEquals(List.of("2026-12-08 10:00:01 a1", "I 081226 100002 b1", "2026-12-08 10:00:03 a2"),
                lines(update(merge)));
    }

    @Test
    void lateLinesAreSortedIntoPlace() throws IOException {
        LogFile a = file("a.log", "2026-12-08 10:00:01 a1\n2026-12-08 10:00:04 a2\n");
        LogFile b = file("b.log", "2026-12-08 10:00:02 b1\n");
        LogMerge merge = merge(a, b);
        MergedLines first = update(merge);
        assertEquals(List.of("2026-12-08 10:00:01 a1", "2026-12-08 10:00:02 b1", "2026-12-08 10:00:04 a2"),
                lines(first));

        append(b, "2026-12-08 10:00:03 b2\n  continued\n2026-12-08 10:00:05 b3\n");
        MergedLines second = update(merge);
        List<String> expected = List.of("2026-12-08 10:00:01 a1", "2026-12-08 10:00:02 b1", "2026-12-08 10:00:03 b2",
                "  continued", "2026-12-08 10:00:04 a2", "2026-12-08 10:00:05 b3");
        assertEquals(expected, lines(second));
        assertEquals(2, second.sameAs(first));
        assertEquals(first.generation(), second.generation());
        // the earlier state is unchanged
        assertEquals(List.of("2026-12-08 10:00:01 a1", "2026-12-08 10:00:02 b1", "2026-12-08 10:00:04 a2"),
                lines(first));

        append(a, "2026-12-08 10:00:06 a3\n");
        MergedLines third = update(merge);
        assertEquals(6, third.sameAs(second));
        assertEquals("2026-12-08 10:00:06 a3", third.line(6));
        assertEquals(2, third.sameAs(first));
        // same result as merging from scratch
        assertEquals(lines(update(merge(a, b))), lines(third));
    }

    @Test
    void partialLastLineIsMergedAgainWhenComplete() throws IOException {
        LogFile a = file("a.log", "2026-12-08 10:00:01 a1\n2026-12-08 10:00:05 a2\n");
        LogFile b = file("b.log", "2026-12-08 10:00:02 b1\n2026-12-08 10:00:0");
        LogMerge merge = merge(a, b);
        MergedLines first = update(merge);
        assertEquals(4, first.lineCount());
        assertTrue(first.completeLines() < first.lineCount());
        append(b, "3 b2\n");
        MergedLines second = update(merge);
        assertEquals(List.of("2026-12-08 10:00:01 a1", "2026-12-08 10:00:02 b1", "2026-12-08 10:00:03 b2",
                "2026-12-08 10:00:05 a2"), lines(second));
        assertEquals(second.lineCount(), second.completeLines());
    }

    @Test
    void nothingNewKeepsTheState() throws IOException {
        LogFile a = file("a.log", "2026-12-08 10:00:01 a1\n");
        LogMerge merge = merge(a);
        MergedLines first = update(merge);
        a.poll();
        assertTrue(first == update(merge));
    }

    @Test
    void replacedFileStartsOver() throws IOException {
        LogFile a = file("a.log", "2026-12-08 10:00:01 a1\n2026-12-08 10:00:03 a2\n");
        LogFile b = file("b.log", "2026-12-08 10:00:02 b1\n");
        LogMerge merge = merge(a, b);
        MergedLines first = update(merge);
        Files.writeString(b.path(), "2026-12-08 10:00:04 n\n");
        b.poll();
        MergedLines second = update(merge);
        assertNotEquals(first.generation(), second.generation());
        assertEquals(0, second.sameAs(first));
        assertEquals(List.of("2026-12-08 10:00:01 a1", "2026-12-08 10:00:03 a2", "2026-12-08 10:00:04 n"),
                lines(second));
    }

    @Test
    void manyLinesAcrossChunksMapBothWays() throws IOException {
        StringBuilder sa = new StringBuilder();
        StringBuilder sb = new StringBuilder();
        int n = 80_000;
        for (int i = 0; i < n; i++) {
            String t = String.format("2026-12-08 %02d:%02d:%02d", i / 3600 % 24, i / 60 % 60, i % 60);
            if (i % 3 == 0) {
                sb.append(t).append(" b").append(i).append('\n');
            } else {
                sa.append(t).append(" a").append(i).append('\n');
                if (i % 7 == 0) {
                    sa.append("  more ").append(i).append('\n');
                }
            }
        }
        LogFile a = file("a.log", sa.toString());
        LogFile b = file("b.log", sb.toString());
        MergedLines m = update(merge(a, b));
        assertEquals(a.index().lineCount() + b.index().lineCount(), m.lineCount());
        long[] seen = new long[2];
        for (long p = 0; p < m.lineCount(); p++) {
            int f = m.origin(p);
            assertEquals(seen[f], m.originLine(p));
            if (p % 997 == 0) {
                assertEquals(p, m.position(f, seen[f]));
            }
            seen[f]++;
        }
        List<String> all = streamed(m);
        assertEquals(m.line(70_000), all.get(70_000));
        assertTrue(all.get(1).endsWith(" a1"));
    }

    @Test
    void liveUpdatesGiveTheSameAsAFreshMerge() throws IOException {
        java.util.Random rnd = new java.util.Random(42);
        LogFile[] files = {file("a.log", ""), file("b.log", ""), file("c.log", "")};
        long[] clock = new long[3];
        String[] cut = {"", "", ""};
        LogMerge merge = merge(files);
        MergedLines prev = update(merge);
        for (int step = 0; step < 400; step++) {
            int f = rnd.nextInt(3);
            StringBuilder sb = new StringBuilder(cut[f]);
            cut[f] = "";
            for (int i = rnd.nextInt(5); i >= 0; i--) {
                clock[f] += rnd.nextInt(3000);
                long t = clock[f];
                sb.append(String.format("2026-12-08 %02d:%02d:%02d.%03d %c%d%n", t / 3_600_000 % 24,
                        t / 60_000 % 60, t / 1000 % 60, t % 1000, (char) ('a' + f), step));
                if (rnd.nextInt(4) == 0) {
                    sb.append("  detail ").append(step).append('\n');
                }
            }
            if (rnd.nextInt(5) == 0) { // the writer is in the middle of a line
                int at = sb.length() - 1 - rnd.nextInt(Math.min(25, sb.length() - 1));
                cut[f] = sb.substring(at);
                sb.setLength(at);
            }
            append(files[f], sb.toString());
            MergedLines now = update(merge);
            long same = now.sameAs(prev);
            List<String> before = lines(prev);
            List<String> after = lines(now);
            for (int i = 0; i < same; i++) {
                assertEquals(before.get(i), after.get(i), "line " + i + " at step " + step);
            }
            assertEquals(lines(update(merge(files))), after, "step " + step);
            prev = now;
        }
    }

    @Test
    void syslogYearFromTheFileDateAndOverNewYear() throws IOException {
        LogFile a = file("syslog", "Dec 31 23:59:58 h a1\nJan  1 00:00:01 h a2\n");
        LogFile b = file("b.log", "2026-01-01 00:00:00 b1\n");
        Files.setLastModifiedTime(a.path(), java.nio.file.attribute.FileTime.from(
                java.time.Instant.parse("2026-01-01T00:00:05Z")));
        assertEquals(List.of("Dec 31 23:59:58 h a1", "2026-01-01 00:00:00 b1", "Jan  1 00:00:01 h a2"),
                lines(update(merge(a, b))));
    }
}
