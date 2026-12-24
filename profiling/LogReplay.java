import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds the busiest minutes in log archives and replays them: files grow again as their time stamps
 * say, so that a log viewer following them can be profiled. Java 21 or newer:
 *
 *   java LogReplay.java scan ARCHIVE_DIR
 *   java LogReplay.java replay DIR START [speed=1] [seconds=300] [target=replay-logs]
 *
 * scan reads all *.log files below ARCHIVE_DIR and only prints counts: the runs with their start and
 * length, and the minutes with most lines, long lines and data. replay takes the *.log files
 * in DIR itself, e.g. server-2026-0131-080000-01.log, and writes target/server.log and so on: first
 * the 8 MB before START (like 2026-01-31T09:05:00), then, after Enter, what follows, speed times as
 * fast as then. Several parts of a log (-01, -02) are replayed one after the other. Lines must
 * start with yyyy-MM-dd HH:mm:ss.SSS (or with T or a comma); others go with the line above.
 */
public class LogReplay {

    private static final int TICK_MS = 50;
    private static final long PREFIX = 8L << 20;
    private static final int LONG = 2048;
    private static final String MARKER = ".log-replay";

    public static void main(String[] a) throws Exception {
        if (a.length == 2 && a[0].equals("scan")) {
            scan(Path.of(a[1]));
        } else if (a.length >= 3 && a[0].equals("replay")) {
            replay(Path.of(a[1]), LocalDateTime.parse(a[2]).toInstant(ZoneOffset.UTC).toEpochMilli(),
                    a.length > 3 ? Double.parseDouble(a[3]) : 1, a.length > 4 ? Integer.parseInt(a[4]) : 300,
                    Path.of(a.length > 5 ? a[5] : "replay-logs"));
        } else {
            System.err.println("java LogReplay.java scan ARCHIVE_DIR\n"
                    + "java LogReplay.java replay DIR START [speed=1] [seconds=300] [target=replay-logs]");
            System.exit(2);
        }
    }

    // ------------------------------------------------------------------ time stamps

    /** Milliseconds of the time stamp at i, as if in UTC, or -1. */
    static long stamp(byte[] b, int i, int end) {
        if (end - i < 23 || b[i + 4] != '-' || b[i + 7] != '-' || b[i + 13] != ':' || b[i + 16] != ':') {
            return -1;
        }
        int y = num(b, i, 4);
        int m = num(b, i + 5, 2);
        int d = num(b, i + 8, 2);
        int h = num(b, i + 11, 2);
        int min = num(b, i + 14, 2);
        int s = num(b, i + 17, 2);
        int ms = num(b, i + 20, 3);
        if (y < 0 || m < 1 || m > 12 || d < 1 || d > 28 && d > LocalDate.of(y, m, 1).lengthOfMonth()
                || h < 0 || min < 0 || s < 0 || ms < 0) {
            return -1;
        }
        return ((day(y, m, d) * 24 + h) * 60 + min) * 60_000 + s * 1000L + ms;
    }

    private static int num(byte[] b, int i, int n) {
        int v = 0;
        for (int k = i; k < i + n; k++) {
            int c = b[k] - '0';
            if (c < 0 || c > 9) {
                return -1;
            }
            v = v * 10 + c;
        }
        return v;
    }

    private static final ThreadLocal<long[]> DAY = ThreadLocal.withInitial(() -> new long[] {-1, 0});

    private static long day(int y, int m, int d) {
        long key = y * 10_000L + m * 100 + d;
        long[] last = DAY.get();
        if (last[0] != key) {
            last[1] = LocalDate.of(y, m, d).toEpochDay();
            last[0] = key;
        }
        return last[1];
    }

    private static String minute(long t) {
        return Instant.ofEpochMilli(t).toString().substring(0, 19);
    }

    /** The log's name without date and part number: server-2026-0131-080000-01.log → server. */
    static String logName(Path p) {
        return p.getFileName().toString().replaceFirst("\\.log$", "")
                .replaceFirst("[-_.]20\\d\\d[-_.]?\\d\\d[-_.]?\\d\\d(?!\\d).*", "");
    }

    // ------------------------------------------------------------------ scan

    /** Per minute of the logs in one folder. */
    private static final class Minute {
        long lines;
        long longLines;
        long bytes;
        int files;
    }

    /** The logs of one run: those in a folder with the same date and time in their names. */
    private static final class Run {
        final Path dir;
        final TreeMap<Long, Long> linesPerMinute = new TreeMap<>();
        int files;
        long bytes;

        Run(Path dir) {
            this.dir = dir;
        }

        long start() {
            return linesPerMinute.firstKey() * 60_000;
        }
    }

    private static final Pattern RUN = Pattern.compile("20\\d\\d[-_.]?\\d\\d[-_.]?\\d\\d(?:[-_.T]?\\d{6})?(?!\\d)");

    private static String runKey(Path p) {
        Matcher m = RUN.matcher(p.getFileName().toString());
        return p.getParent() + "|" + (m.find() ? m.group() : "");
    }

    private record Slot(Path dir, long minute, Minute m) {
    }

    private static void scan(Path root) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) {
            files = s.filter(f -> f.toString().endsWith(".log") && Files.isRegularFile(f)).toList();
        }
        Map<Path, TreeMap<Long, Minute>> byDir = new HashMap<>();
        Map<String, Run> runs = new HashMap<>();
        files.parallelStream().forEach(f -> {
            try {
                Map<Long, Minute> one = scanFile(f);
                if (one.isEmpty()) {
                    return;
                }
                synchronized (byDir) {
                    Run run = runs.computeIfAbsent(runKey(f), k -> new Run(f.getParent()));
                    run.files++;
                    one.forEach((k, v) -> {
                        run.linesPerMinute.merge(k, v.lines, Long::sum);
                        run.bytes += v.bytes;
                    });
                    TreeMap<Long, Minute> all = byDir.computeIfAbsent(f.getParent(), d -> new TreeMap<>());
                    one.forEach((k, v) -> {
                        Minute m = all.computeIfAbsent(k, x -> new Minute());
                        m.lines += v.lines;
                        m.longLines += v.longLines;
                        m.bytes += v.bytes;
                        m.files++;
                    });
                }
            } catch (IOException e) {
                System.err.println(f + ": " + e);
            }
        });
        List<Slot> slots = new ArrayList<>();
        byDir.forEach((d, t) -> t.forEach((k, v) -> slots.add(new Slot(d, k * 60_000, v))));
        System.out.println(files.size() + " log files in " + byDir.size() + " folders, " + slots.size() + " minutes");
        System.out.println("\nRuns:\n  start                minutes  files       MB  lines/min   busiest minute         folder");
        runs.values().stream().sorted(Comparator.comparingLong(Run::start)).forEach(x -> {
            long minutes = x.linesPerMinute.lastKey() - x.linesPerMinute.firstKey() + 1;
            var top = x.linesPerMinute.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
            long sum = x.linesPerMinute.values().stream().mapToLong(Long::longValue).sum();
            System.out.printf(Locale.ROOT, "  %s %8d %6d %8.1f %10d   %s %8d  %s%n", minute(x.start()), minutes, x.files,
                    x.bytes / 1048576.0, sum / minutes, minute(top.getKey() * 60_000).substring(11), top.getValue(), x.dir);
        });
        print("Most lines", slots, Comparator.comparingLong(s -> s.m.lines));
        print("Most lines over " + LONG + " bytes", slots, Comparator.comparingLong(s -> s.m.longLines));
        print("Most data", slots, Comparator.comparingLong(s -> s.m.bytes));
        print("Most files growing", slots, Comparator.<Slot>comparingInt(s -> s.m.files).thenComparingLong(s -> s.m.lines));
    }

    private static void print(String title, List<Slot> slots, Comparator<Slot> by) {
        System.out.println("\n" + title + ":\n  start                   lines     long       MB  files  folder");
        slots.stream().sorted(by.reversed()).limit(8).forEach(s -> System.out.printf(Locale.ROOT,
                "  %s %8d %8d %8.1f %6d  %s%n", minute(s.minute), s.m.lines, s.m.longLines, s.m.bytes / 1048576.0,
                s.m.files, s.dir));
    }

    private static Map<Long, Minute> scanFile(Path p) throws IOException {
        Map<Long, Minute> all = new HashMap<>();
        Minute m = null;
        long key = -1;
        byte[] head = new byte[24];
        long len = 0;
        ByteBuffer buf = ByteBuffer.allocate(1 << 20);
        byte[] x = buf.array();
        try (FileChannel ch = FileChannel.open(p)) {
            while (ch.read(buf.clear()) > 0) {
                int n = buf.position();
                for (int i = 0; i < n; i++) {
                    byte c = x[i];
                    if (c != '\n') {
                        if (len < 24) {
                            head[(int) len] = c;
                        }
                        len++;
                        continue;
                    }
                    long t = stamp(head, 0, (int) Math.min(len, 24));
                    if (t >= 0 && (m == null || t / 60_000 != key)) {
                        key = t / 60_000;
                        m = all.computeIfAbsent(key, k -> new Minute());
                    }
                    if (m != null) {
                        m.lines++;
                        m.bytes += len + 1;
                        if (len > LONG) {
                            m.longLines++;
                        }
                    }
                    len = 0;
                }
            }
        }
        return all;
    }

    // ------------------------------------------------------------------ replay

    /** One log: its parts in the order of time, and the file they are written to. */
    private static final class Log {
        final String name;
        final List<Path> parts;
        final OutputStream out;
        int part;
        FileChannel in;
        long size;
        long pos;
        long nextTime = Long.MIN_VALUE;
        byte[] buf = new byte[1 << 20];
        int off;
        int lim;
        long lines;
        long bytes;

        /** Opens the part with the first line at or after {@code t}, and writes what comes before it. */
        Log(String name, List<Path> parts, long t, Path target) throws IOException {
            this.name = name;
            this.parts = parts;
            out = Files.newOutputStream(target.resolve(name + ".log"));
            for (part = 0; ; part++) {
                open(parts.get(part));
                pos = find(t);
                if (pos < size || part == parts.size() - 1) {
                    break;
                }
            }
            long from = lineStart(Math.max(0, pos - PREFIX));
            byte[] b = new byte[1 << 20];
            while (from < pos) {
                int n = in.read(ByteBuffer.wrap(b, 0, (int) Math.min(b.length, pos - from)), from);
                if (n <= 0) {
                    break;
                }
                out.write(b, 0, n);
                from += n;
            }
        }

        private void open(Path p) throws IOException {
            if (in != null) {
                in.close();
            }
            in = FileChannel.open(p);
            size = in.size();
            pos = 0;
        }

        /** Offset of the first line stamped at or after t; by bisection, as stamps are nearly sorted. */
        private long find(long t) throws IOException {
            long lo = 0;
            long hi = size;
            while (hi - lo > 1) {
                long mid = (lo + hi) >>> 1;
                long[] r = stampAfter(in, size, mid);
                if (r == null || r[1] >= t) {
                    hi = mid;
                } else {
                    lo = Math.max(mid, Math.min(r[0], hi - 1));
                }
            }
            if (lo == 0) {
                byte[] b = new byte[24];
                int n = in.read(ByteBuffer.wrap(b), 0);
                if (n > 0 && stamp(b, 0, n) >= t) {
                    return 0;
                }
            }
            long[] r = stampAfter(in, size, lo);
            return r == null || r[1] < t ? size : r[0];
        }

        private long lineStart(long p) throws IOException {
            byte[] b = new byte[1 << 16];
            while (p > 0 && p < size) {
                int n = in.read(ByteBuffer.wrap(b), p - 1);
                for (int i = 0; i < n; i++) {
                    if (b[i] == '\n') {
                        return p + i;
                    }
                }
                p += n;
            }
            return p;
        }

        private boolean fill() throws IOException {
            System.arraycopy(buf, off, buf, 0, lim - off);
            lim -= off;
            off = 0;
            if (lim == buf.length) {
                buf = Arrays.copyOf(buf, buf.length * 2);
            }
            int n = in.read(ByteBuffer.wrap(buf, lim, buf.length - lim), pos);
            if (n <= 0 && part + 1 < parts.size()) {
                open(parts.get(++part));
                n = in.read(ByteBuffer.wrap(buf, lim, buf.length - lim), pos);
            }
            if (n <= 0) {
                return false;
            }
            pos += n;
            lim += n;
            return true;
        }

        /** Writes the lines up to the first one stamped after {@code t}. */
        void emit(long t) throws IOException {
            if (nextTime > t) {
                return;
            }
            int i = off;
            int e = i;
            while (true) {
                while (e < lim && buf[e] != '\n') {
                    e++;
                }
                if (e == lim) {
                    int done = i - off;
                    int seen = e - off;
                    boolean more = fill();
                    i = off + done;
                    e = off + seen;
                    if (more) {
                        continue;
                    }
                    nextTime = Long.MAX_VALUE;
                    break;
                }
                long s = stamp(buf, i, e);
                if (s > t) {
                    nextTime = s;
                    break;
                }
                lines++;
                i = ++e;
            }
            if (i > off) {
                out.write(buf, off, i - off);
                bytes += i - off;
                off = i;
            }
        }
    }

    /** {offset, time} of the first stamped line starting after p, or null. */
    private static long[] stampAfter(FileChannel in, long size, long p) throws IOException {
        byte[] b = new byte[1 << 16];
        while (p < size) {
            int n = in.read(ByteBuffer.wrap(b), p);
            for (int i = 0; i + 24 < n; i++) {
                if (b[i] == '\n') {
                    long t = stamp(b, i + 1, n);
                    if (t >= 0) {
                        return new long[] {p + i + 1, t};
                    }
                }
            }
            if (n < b.length) {
                return null;
            }
            p += n - 24;
        }
        return null;
    }

    /** Time of the first stamped line, for the order of the parts. */
    private static long firstStamp(Path p) {
        try (FileChannel ch = FileChannel.open(p)) {
            byte[] b = new byte[24];
            int n = ch.read(ByteBuffer.wrap(b), 0);
            long t = n > 0 ? stamp(b, 0, n) : -1;
            long[] r = t >= 0 ? null : stampAfter(ch, ch.size(), 0);
            return t >= 0 ? t : r != null ? r[1] : Long.MAX_VALUE;
        } catch (IOException e) {
            return Long.MAX_VALUE;
        }
    }

    private static void replay(Path dir, long start, double speed, int seconds, Path target) throws Exception {
        if (Files.isDirectory(target) && !Files.exists(target.resolve(MARKER))) {
            try (Stream<Path> s = Files.list(target)) {
                if (s.findAny().isPresent()) {
                    System.err.println(target + " has files that are not from a replay; name an empty or new folder.");
                    System.exit(1);
                }
            }
        }
        Files.createDirectories(target);
        Files.write(target.resolve(MARKER), new byte[0]);
        Map<String, List<Path>> parts;
        try (Stream<Path> s = Files.list(dir)) {
            parts = s.filter(f -> f.toString().endsWith(".log") && Files.isRegularFile(f))
                    .collect(Collectors.groupingBy(LogReplay::logName, TreeMap::new, Collectors.toList()));
        }
        List<Log> logs = new ArrayList<>();
        for (var e : parts.entrySet()) {
            Map<Path, Long> first = new HashMap<>();
            e.getValue().forEach(p -> first.put(p, firstStamp(p)));
            e.getValue().sort(Comparator.<Path>comparingLong(first::get).thenComparing(Comparator.naturalOrder()));
            logs.add(new Log(e.getKey(), e.getValue(), start, target));
        }
        System.out.println(logs.size() + " files in " + target.toAbsolutePath() + " are ready to be opened."
                + "\nPress Enter to let them grow for " + seconds + " s.");
        new BufferedReader(new InputStreamReader(System.in)).readLine();
        long begin = System.nanoTime();
        while (true) {
            double el = Math.min(seconds, (System.nanoTime() - begin) / 1e9);
            for (Log l : logs) {
                l.emit(start + (long) (el * 1000 * speed));
            }
            if (el >= seconds) {
                break;
            }
            Thread.sleep(TICK_MS);
        }
        Set<String> idle = new LinkedHashSet<>();
        long lines = 0;
        long bytes = 0;
        for (Log l : logs) {
            lines += l.lines;
            bytes += l.bytes;
            l.out.close();
            if (l.lines == 0) {
                idle.add(l.name);
            }
        }
        System.out.printf(Locale.ROOT, "Up to %s: %d lines, %.1f MB; %.0f lines/s in %d files%n",
                minute(start + (long) (seconds * 1000 * speed)), lines, bytes / 1048576.0,
                (double) lines / seconds, logs.size() - idle.size());
        if (!idle.isEmpty()) {
            System.out.println("Did not grow: " + String.join(", ", idle));
        }
    }
}
