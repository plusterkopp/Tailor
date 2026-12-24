import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds the busiest minutes in log archives and replays them: files grow again as their time stamps
 * say, so that a log viewer following them can be profiled. Java 21 or newer:
 *
 *   java LogReplay.java list ARCHIVE_DIR
 *   java LogReplay.java scan DIR
 *   java LogReplay.java replay DIR START [speed=1] [seconds=300] [target=replay-logs]
 *
 * They read *.log files and *.log.zip files, which need not be unpacked; a log that is there as both
 * counts once. list shows the runs below ARCHIVE_DIR at once, from names and sizes. scan reads all
 * logs below DIR and shows their busiest minutes; it only prints counts. replay takes the logs in
 * DIR itself, e.g. server-2026-0131-080000-01.log.zip, and writes target/server.log and so on: first
 * the 8 MB before START (like 2026-01-31T09:05:00), then, after Enter, what follows, speed times as
 * fast as then. Several parts of a log (-01, -02) are replayed one after the other. Lines must
 * start with yyyy-MM-dd HH:mm:ss.SSS (or with T, a comma, or in brackets); others go with the line
 * above.
 */
public class LogReplay {

    private static final int TICK_MS = 50;
    private static final long PREFIX = 8L << 20;
    private static final int CHUNK = 1 << 20;
    private static final int LONG = 2048;
    /** Bytes of a line needed to read its time stamp. */
    private static final int HEAD = 24;
    private static final String MARKER = ".log-replay";

    public static void main(String[] a) throws Exception {
        if (a.length == 2 && a[0].equals("list")) {
            list(Path.of(a[1]));
        } else if (a.length == 2 && a[0].equals("scan")) {
            scan(Path.of(a[1]));
        } else if (a.length >= 3 && a[0].equals("replay")) {
            replay(Path.of(a[1]), LocalDateTime.parse(a[2]).toInstant(ZoneOffset.UTC).toEpochMilli(),
                    a.length > 3 ? Double.parseDouble(a[3]) : 1, a.length > 4 ? Integer.parseInt(a[4]) : 300,
                    Path.of(a.length > 5 ? a[5] : "replay-logs"));
        } else {
            System.err.println("java LogReplay.java list ARCHIVE_DIR\n"
                    + "java LogReplay.java scan DIR\n"
                    + "java LogReplay.java replay DIR START [speed=1] [seconds=300] [target=replay-logs]");
            System.exit(2);
        }
    }

    // ------------------------------------------------------------------ time stamps

    /** Milliseconds of the time stamp at i, as if in UTC, or -1. */
    static long stamp(byte[] b, int i, int end) {
        if (i < end && b[i] == '[') {
            i++;
        }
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

    private static String time(long t) {
        return Instant.ofEpochMilli(t).toString().substring(0, 19);
    }

    /** {offset, time} of the first stamped line starting after p, or null. */
    private static long[] stampAfter(FileChannel in, long size, long p) throws IOException {
        byte[] b = new byte[1 << 16];
        while (p < size) {
            int n = in.read(ByteBuffer.wrap(b), p);
            for (int i = 0; i + HEAD < n; i++) {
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
            p += n - HEAD;
        }
        return null;
    }

    // ------------------------------------------------------------------ files

    @FunctionalInterface
    private interface LineVisitor {
        /**
         * @param offset where the line starts
         * @param time   its time stamp, or -1
         * @param length its bytes with the line feed
         * @return false to stop
         */
        boolean line(long offset, long time, long length);
    }

    /**
     * A log file, or a part of one, plain or the only entry of a zip file.
     *
     * @param size  bytes, unpacked
     * @param saved when it was last written, or packed; as if in UTC, like the time stamps
     */
    private record Part(Path path, boolean zip, long size, long saved) {

        static Part of(Path p) throws IOException {
            if (!p.toString().endsWith(".zip")) {
                long t = Files.getLastModifiedTime(p).toMillis();
                return new Part(p, false, Files.size(p),
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault())
                                .toInstant(ZoneOffset.UTC).toEpochMilli());
            }
            try (ZipFile z = new ZipFile(p.toFile())) {
                ZipEntry e = entry(z);
                return new Part(p, true, e.getSize(), e.getTimeLocal().toInstant(ZoneOffset.UTC).toEpochMilli());
            }
        }

        private static ZipEntry entry(ZipFile z) throws IOException {
            return z.stream().filter(e -> !e.isDirectory()).findFirst()
                    .orElseThrow(() -> new IOException("empty zip file " + z.getName()));
        }

        /** File name without .zip and .log. */
        String name() {
            return path.getFileName().toString().replaceFirst("\\.log(\\.zip)?$", "");
        }

        /** The log's name without date and part number: server-2026-0131-080000-01.log → server. */
        String logName() {
            return name().replaceFirst("[-_.]20\\d\\d[-_.]?\\d\\d[-_.]?\\d\\d(?!\\d).*", "");
        }

        InputStream open(long offset) throws IOException {
            if (!zip) {
                FileChannel ch = FileChannel.open(path);
                return Channels.newInputStream(ch.position(offset));
            }
            ZipFile z = new ZipFile(path.toFile());
            try {
                InputStream in = z.getInputStream(entry(z));
                in.skipNBytes(offset);
                return new FilterInputStream(in) {
                    @Override
                    public int read(byte[] b, int off, int len) throws IOException {
                        return in.read(b, off, len);
                    }

                    @Override
                    public void close() throws IOException {
                        z.close();
                    }
                };
            } catch (IOException | RuntimeException e) {
                z.close();
                throw e;
            }
        }

        void forEachLine(LineVisitor v, AtomicLong read) throws IOException {
            byte[] head = new byte[HEAD];
            byte[] b = new byte[CHUNK];
            long len = 0;
            long start = 0;
            try (InputStream in = open(0)) {
                int n;
                while ((n = in.read(b, 0, b.length)) > 0) {
                    for (int i = 0; i < n; i++) {
                        if (len < HEAD) {
                            head[(int) len] = b[i];
                        }
                        len++;
                        if (b[i] == '\n') {
                            if (!v.line(start, stamp(head, 0, (int) Math.min(len, HEAD)), len)) {
                                return;
                            }
                            start += len;
                            len = 0;
                        }
                    }
                    read.addAndGet(n);
                }
            }
        }

        /** Time of the first stamped line near the start, or the largest number. */
        long firstStamp() throws IOException {
            byte[] b;
            try (InputStream in = open(0)) {
                b = in.readNBytes(CHUNK);
            }
            for (int i = 0; i < b.length; i++) {
                if (i == 0 || b[i - 1] == '\n') {
                    long t = stamp(b, i, b.length);
                    if (t >= 0) {
                        return t;
                    }
                }
            }
            return Long.MAX_VALUE;
        }

        /** Offset of the first line stamped at or after t, or the size. */
        long find(long t) throws IOException {
            if (zip) {
                long[] at = {size};
                forEachLine((offset, time, length) -> {
                    if (time >= t) {
                        at[0] = offset;
                        return false;
                    }
                    return true;
                }, new AtomicLong());
                return at[0];
            }
            // by bisection, as time stamps are nearly sorted
            try (FileChannel in = FileChannel.open(path)) {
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
                    byte[] b = new byte[HEAD];
                    int n = in.read(ByteBuffer.wrap(b), 0);
                    if (n > 0 && stamp(b, 0, n) >= t) {
                        return 0;
                    }
                }
                long[] r = stampAfter(in, size, lo);
                return r == null || r[1] < t ? size : r[0];
            }
        }
    }

    /** The logs among {@code files}; of one that is there plain and zipped, the one with more in it. */
    private static List<Part> parts(Stream<Path> files) {
        List<Path> paths = files.filter(f -> f.toString().matches(".*\\.log(\\.zip)?") && Files.isRegularFile(f))
                .toList();
        Map<String, Part> all = new ConcurrentHashMap<>();
        paths.parallelStream().forEach(f -> {
            try {
                Part p = Part.of(f);
                all.merge(f.getParent() + "|" + p.name(), p, (x, y) -> x.size != y.size ? (x.size > y.size ? x : y)
                        : x.zip ? y : x);
            } catch (IOException e) {
                System.err.println("Left out " + f + ": " + e.getMessage());
            }
        });
        return new ArrayList<>(all.values());
    }

    private static List<Part> partsBelow(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return parts(s);
        }
    }

    // ------------------------------------------------------------------ runs

    private static final Pattern RUN = Pattern.compile("20\\d\\d[-_.]?\\d\\d[-_.]?\\d\\d(?:[-_.T]?\\d{6})?(?!\\d)");

    /** The logs of one run: those in a folder with the same date and time in their names. */
    private static Collection<List<Part>> runs(List<Part> parts) {
        return parts.stream().collect(Collectors.groupingBy(p -> {
            Matcher m = RUN.matcher(p.name());
            return p.path.getParent() + "|" + (m.find() ? m.group() : "");
        })).values();
    }

    /**
     * Start of a run as in the names of its logs, like 2026-0131-080000, or -1. Better than the first
     * time stamp: single logs may write theirs in UTC, or start with lines of an earlier run.
     */
    private static long namedStart(List<Part> run) {
        Matcher m = RUN.matcher(run.getFirst().name());
        String digits = m.find() ? m.group().replaceAll("\\D", "") : "";
        if (digits.length() != 14) {
            return -1;
        }
        try {
            return LocalDateTime.parse(digits, DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                    .toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException e) {
            return -1;
        }
    }

    private static double mb(long bytes) {
        return bytes / 1048576.0;
    }

    /** The largest log of a run with its size, e.g. "server 812 MB". */
    private static String largest(List<Part> run) {
        return run.stream().collect(Collectors.groupingBy(Part::logName, Collectors.summingLong(Part::size)))
                .entrySet().stream().max(Map.Entry.comparingByValue())
                .map(e -> String.format(Locale.ROOT, "%s %.0f MB", e.getKey(), mb(e.getValue()))).orElse("");
    }

    private static void list(Path root) throws IOException {
        record Row(long start, long saved, int files, long bytes, String largest, Path dir) {
        }
        List<Row> rows = runs(partsBelow(root)).parallelStream().map(run -> {
            long named = namedStart(run);
            long start = named >= 0 ? named : Long.MAX_VALUE;
            for (Part p : named >= 0 ? List.<Part>of() : run) {
                try {
                    start = Math.min(start, p.firstStamp());
                } catch (IOException e) {
                    System.err.println(p.path + ": " + e.getMessage());
                }
            }
            return new Row(start, run.stream().mapToLong(Part::saved).max().orElse(0),
                    (int) run.stream().map(Part::logName).distinct().count(),
                    run.stream().mapToLong(Part::size).sum(), largest(run), run.getFirst().path.getParent());
        }).filter(r -> r.start != Long.MAX_VALUE).sorted(Comparator.comparingLong(Row::start)).toList();
        System.out.println(rows.size() + " runs. The minutes are up to when the logs were packed or last written,"
                + " which may be later than the end.\n"
                + "  start                minutes   logs       MB  MB/min  largest log                 folder");
        for (Row r : rows) {
            double minutes = Math.max(1, (r.saved - r.start) / 60_000.0);
            System.out.printf(Locale.ROOT, "  %s %8.0f %6d %8.0f %7.1f  %-26s  %s%n", time(r.start), minutes, r.files,
                    mb(r.bytes), mb(r.bytes) / minutes, r.largest, r.dir);
        }
    }

    // ------------------------------------------------------------------ scan

    private static final class Minute {
        long lines;
        long longLines;
        long bytes;
        int files;
        String top;
        long topBytes;
    }

    private record Slot(Path dir, long minute, Minute m) {
    }

    private static void scan(Path root) throws Exception {
        List<Part> parts = partsBelow(root);
        parts.sort(Comparator.comparingLong(Part::size).reversed()); // the longest work first
        long total = parts.stream().mapToLong(Part::size).sum();
        System.err.printf(Locale.ROOT, "Reading %d files with %.0f MB%n", parts.size(), mb(total));
        AtomicLong read = new AtomicLong();
        Map<Part, Map<Long, Minute>> byPart = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());
        for (Part p : parts) {
            pool.execute(() -> {
                try {
                    byPart.put(p, minutes(p, read));
                } catch (IOException | RuntimeException e) {
                    System.err.println("Left out " + p.path + ": " + e.getMessage());
                }
            });
        }
        pool.shutdown();
        while (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
            System.err.printf(Locale.ROOT, "  %.0f of %.0f MB%n", mb(read.get()), mb(total));
        }
        List<Slot> slots = new ArrayList<>();
        System.out.println("Runs:\n  start                minutes   logs       MB  lines/min  busiest minute      "
                + "  largest log                 folder");
        runs(new ArrayList<>(byPart.keySet())).stream().map(run -> {
            TreeMap<Long, Minute> all = new TreeMap<>();
            for (Part p : run) {
                byPart.get(p).forEach((k, v) -> {
                    Minute m = all.computeIfAbsent(k, x -> new Minute());
                    m.lines += v.lines;
                    m.longLines += v.longLines;
                    m.bytes += v.bytes;
                    m.files++;
                    if (v.bytes > m.topBytes) {
                        m.topBytes = v.bytes;
                        m.top = p.logName();
                    }
                });
            }
            return Map.entry(run, all);
        }).filter(e -> !e.getValue().isEmpty()).sorted(Comparator.comparingLong(e -> e.getValue().firstKey()))
                .forEach(e -> {
                    List<Part> run = e.getKey();
                    TreeMap<Long, Minute> all = e.getValue();
                    Path dir = run.getFirst().path.getParent();
                    long named = namedStart(run) / 60_000;
                    long first = named > 0 && named <= all.lastKey() ? named : all.firstKey();
                    long minutes = all.lastKey() - first + 1;
                    long lines = all.values().stream().mapToLong(m -> m.lines).sum();
                    var top = all.entrySet().stream().max(Comparator.comparingLong(x -> x.getValue().lines))
                            .orElseThrow();
                    System.out.printf(Locale.ROOT, "  %s %8d %6d %8.0f %10d  %s %9d  %-26s  %s%n",
                            time(first * 60_000), minutes, run.stream().map(Part::logName).distinct().count(),
                            mb(run.stream().mapToLong(Part::size).sum()), lines / minutes,
                            time(top.getKey() * 60_000).substring(11), top.getValue().lines, largest(run), dir);
                    all.forEach((k, m) -> slots.add(new Slot(dir, k * 60_000, m)));
                });
        print("Most lines", slots, Comparator.comparingLong(s -> s.m.lines));
        print("Most lines over " + LONG + " bytes", slots, Comparator.comparingLong(s -> s.m.longLines));
        print("Most data", slots, Comparator.comparingLong(s -> s.m.bytes));
        print("Most logs growing", slots, Comparator.<Slot>comparingInt(s -> s.m.files).thenComparingLong(s -> s.m.lines));
    }

    private static void print(String title, List<Slot> slots, Comparator<Slot> by) {
        System.out.println("\n" + title
                + ":\n  start                   lines     long       MB   logs  most of it from      folder");
        slots.stream().sorted(by.reversed()).limit(8).forEach(s -> System.out.printf(Locale.ROOT,
                "  %s %8d %8d %8.1f %6d  %-20s  %s%n", time(s.minute), s.m.lines, s.m.longLines, mb(s.m.bytes),
                s.m.files, s.m.top, s.dir));
    }

    private static Map<Long, Minute> minutes(Part p, AtomicLong read) throws IOException {
        Map<Long, Minute> all = new HashMap<>();
        Minute[] m = {null};
        long[] key = {-1};
        p.forEachLine((offset, time, length) -> {
            if (time >= 0 && time / 60_000 != key[0]) {
                key[0] = time / 60_000;
                m[0] = all.computeIfAbsent(key[0], k -> new Minute());
            }
            if (m[0] != null) {
                m[0].lines++;
                m[0].bytes += length;
                if (length > LONG) {
                    m[0].longLines++;
                }
            }
            return true;
        }, read);
        return all;
    }

    // ------------------------------------------------------------------ replay

    /** One log: its parts in the order of time, and the file they are written to. */
    private static final class Log {
        final String name;
        final List<Part> parts;
        final OutputStream out;
        int part;
        InputStream in;
        long nextTime = Long.MIN_VALUE;
        byte[] buf = new byte[CHUNK];
        int off;
        int lim;
        long lines;
        long bytes;

        /** Opens the part that goes on at {@code t}, and writes what comes before it. */
        Log(String name, List<Part> parts, long t, Path target) throws IOException {
            this.name = name;
            Map<Part, Long> first = new HashMap<>();
            for (Part p : parts) {
                first.put(p, p.firstStamp());
            }
            this.parts = parts.stream().sorted(Comparator.<Part>comparingLong(first::get)
                    .thenComparing(Part::name)).toList();
            out = Files.newOutputStream(target.resolve(name + ".log"));
            while (part + 1 < parts.size() && first.get(this.parts.get(part + 1)) <= t) {
                part++;
            }
            Part p = this.parts.get(part);
            long pos = p.find(t);
            if (pos == p.size && part + 1 < parts.size()) {
                p = this.parts.get(++part);
                pos = p.find(t);
            }
            // one byte earlier: if that ends a line, the prefix starts with the next one
            long from = Math.max(0, pos - PREFIX - 1);
            in = p.open(from);
            boolean copy = from == 0;
            byte[] b = new byte[CHUNK];
            while (from < pos) {
                int n = in.read(b, 0, (int) Math.min(b.length, pos - from));
                if (n <= 0) {
                    break;
                }
                int i = 0;
                while (!copy && i < n) {
                    copy = b[i++] == '\n';
                }
                out.write(b, i, n - i);
                from += n;
            }
        }

        private boolean fill() throws IOException {
            System.arraycopy(buf, off, buf, 0, lim - off);
            lim -= off;
            off = 0;
            if (lim == buf.length) {
                buf = Arrays.copyOf(buf, buf.length * 2);
            }
            int n = in.read(buf, lim, buf.length - lim);
            while (n <= 0 && part + 1 < parts.size()) {
                in.close();
                in = parts.get(++part).open(0);
                n = in.read(buf, lim, buf.length - lim);
            }
            if (n <= 0) {
                return false;
            }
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

        void close() throws IOException {
            in.close();
            out.close();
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
        Map<String, List<Part>> parts;
        try (Stream<Path> s = Files.list(dir)) {
            parts = parts(s).stream().collect(Collectors.groupingBy(Part::logName, TreeMap::new, Collectors.toList()));
        }
        if (parts.isEmpty()) {
            System.err.println("No *.log or *.log.zip files in " + dir);
            System.exit(1);
        }
        System.out.println("Looking for " + time(start) + " in " + parts.size() + " logs ...");
        Files.createDirectories(target);
        Files.write(target.resolve(MARKER), new byte[0]);
        Files.writeString(target.resolve(".gitignore"), "*\n"); // logs do not belong in a repository
        List<Log> logs = parts.entrySet().parallelStream().map(e -> {
            try {
                return new Log(e.getKey(), e.getValue(), start, target);
            } catch (IOException x) {
                throw new UncheckedIOException(e.getKey() + ": " + x.getMessage(), x);
            }
        }).toList();
        System.out.println(logs.size() + " files in " + target.toAbsolutePath() + " are ready to be opened."
                + "\nPress Enter to let them grow for " + seconds + " s.");
        new BufferedReader(new InputStreamReader(System.in)).readLine();
        long begin = System.nanoTime();
        long latest = 0;
        while (true) {
            double el = Math.min(seconds, (System.nanoTime() - begin) / 1e9);
            long tick = System.nanoTime();
            for (Log l : logs) {
                l.emit(start + (long) (el * 1000 * speed));
            }
            latest = Math.max(latest, System.nanoTime() - tick);
            if (el >= seconds) {
                break;
            }
            Thread.sleep(TICK_MS);
        }
        List<String> idle = new ArrayList<>();
        long lines = 0;
        long bytes = 0;
        for (Log l : logs) {
            lines += l.lines;
            bytes += l.bytes;
            l.close();
            if (l.lines == 0) {
                idle.add(l.name);
            }
        }
        System.out.printf(Locale.ROOT, "Up to %s: %d lines, %.1f MB; %.0f lines/s in %d files%n",
                time(start + (long) (seconds * 1000 * speed)), lines, mb(bytes),
                (double) lines / seconds, logs.size() - idle.size());
        if (latest > 500_000_000L) {
            System.out.printf(Locale.ROOT, "Writing fell behind by up to %.1f s: the speed is too high for this disk"
                    + " or computer.%n", latest / 1e9);
        }
        if (!idle.isEmpty()) {
            System.out.println("Did not grow: " + String.join(", ", idle));
        }
    }
}
