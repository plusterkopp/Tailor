import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Profiles a running Tailor and says where its CPU time goes. Works on Windows, Linux and macOS;
 * needs a JDK (21 or newer), started by the same user as Tailor:
 *
 *   java ProfileTailor.java [seconds=60] [pid]
 *
 * Writes tailor-profile-(time)/summary.txt and profile.jfr. The summary has thread, class and
 * method names and numbers, no log lines and no file names. The recording leaves out
 * environment variables, system properties and the list of processes, but it does have Tailor's
 * command line and may have paths of files Tailor read.
 */
public class ProfileTailor {

    private static final Pattern THREAD =
            Pattern.compile("^\"(.*)\" .*?\\bcpu=([0-9.]+)ms.*?\\b(?:tid)=(0x[0-9a-f]+)", Pattern.MULTILINE);

    /** The first of these, from the innermost frame out, names what a sample was doing. */
    private static final String[][] KINDS = {
            {"highlighting (rules)", "de.pkmd.tailor.highlight."},
            {"painting Swing components (tabs, toolbar, status)", "com.formdev.flatlaf.", "javax.swing.plaf."},
            {"text layout (Java)", "java.awt.font.", "sun.font.", "java.text."},
            {"drawing (Java 2D)", "sun.java2d.", "sun.awt.windows.", "sun.awt.X11"},
            {"merging", "de.pkmd.tailor.io.LogMerge", "de.pkmd.tailor.io.MergedLines", "de.pkmd.tailor.io.TimeFormat"},
            {"polling and indexing files", "de.pkmd.tailor.io.LogFile.poll", "de.pkmd.tailor.io.LogFile.doPoll",
                    "de.pkmd.tailor.io.LogFile.scan", "de.pkmd.tailor.io.LineIndexer"},
            {"reading lines", "de.pkmd.tailor.io."},
            {"other Tailor UI code", "de.pkmd.tailor.ui."},
    };

    private static Path jcmd;
    private static Path dir;

    public static void main(String[] args) throws Exception {
        int seconds = args.length > 0 ? Integer.parseInt(args[0]) : 60;
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        jcmd = Path.of(System.getProperty("java.home"), "bin", windows ? "jcmd.exe" : "jcmd");
        if (!Files.exists(jcmd)) {
            fail("No jcmd in " + jcmd.getParent() + ": please run this with a JDK, not a JRE.");
        }
        dir = Path.of("tailor-profile-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")))
                .toAbsolutePath();
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(".gitignore"), "*.jfr\n"); // may have file paths
        String pid = args.length > 1 ? args[1] : findTailor();
        Path jfr = dir.resolve("profile.jfr");

        String version = command(pid, "VM.version");
        int feature = 0;
        Matcher v = Pattern.compile("(?m)^JDK (\\d+)").matcher(version);
        if (v.find()) {
            feature = Integer.parseInt(v.group(1));
        }
        boolean cpuTime = System.getProperty("os.name").equals("Linux") && feature >= 25;
        String start = command(pid, "JFR.start name=tailor settings=profile"
                + " jdk.InitialEnvironmentVariable#enabled=false jdk.InitialSystemProperty#enabled=false"
                + " jdk.SystemProcess#enabled=false"
                + (cpuTime ? " jdk.CPUTimeSample#enabled=true jdk.CPUTimeSample#throttle=5ms" : ""));
        if (!start.contains("Started recording")) {
            fail("The recording did not start:\n" + start);
        }
        String heap = command(pid, "GC.heap_info");
        Map<String, Object[]> before = threads(command(pid, "Thread.print"));
        long t0 = System.nanoTime();
        System.out.println("Recording Tailor (process " + pid + ") for " + seconds
                + " s. Leave it as it is when it uses much CPU.");
        Thread.sleep(seconds * 1000L);
        Map<String, Object[]> after = threads(command(pid, "Thread.print"));
        double wallMs = (System.nanoTime() - t0) / 1e6;
        String heapEnd = command(pid, "GC.heap_info");
        String stop = command(pid, "JFR.stop name=tailor filename=\"" + jfr + "\"");
        if (!Files.exists(jfr)) {
            fail("No recording was written:\n" + stop);
        }
        // without a full GC; pauses Tailor for a moment, so after the recording
        String histogram = command(pid, "GC.class_histogram -all");

        Path summary = dir.resolve("summary.txt");
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(summary))) {
            w.println("Tailor profile, " + seconds + " s, " + System.getProperty("os.name") + ", "
                    + Runtime.getRuntime().availableProcessors() + " CPUs");
            w.println(version.lines().skip(1).reduce("", (a, b) -> a + "  " + b + "\n"));
            cpu(w, before, after, wallMs);
            w.println("\nHeap at start:\n" + heap.lines().skip(1).limit(2).reduce("", (a, b) -> a + "  " + b + "\n")
                    + "Heap at end:\n" + heapEnd.lines().skip(1).limit(2).reduce("", (a, b) -> a + "  " + b + "\n"));
            events(w, jfr);
            w.println("\nObjects on the heap (number, bytes, class; with garbage):");
            histogram.lines().filter(l -> l.matches("\\s*\\d+:.*"))
                    .filter(l -> l.matches("\\s*([1-9]|1\\d|2[0-5]):.*") || l.contains("LineLayout")
                            || l.endsWith("TextLayout") || l.contains("tailor.ui.LogTab ")
                            || l.endsWith("tailor.ui.LogTab"))
                    .forEach(w::println);
            Matcher flag = Pattern.compile("-XX:(MaxHeapSize=\\d+|\\+Use\\w+GC|ConcGCThreads=\\d+)")
                    .matcher(command(pid, "VM.flags"));
            w.println("\nMemory settings: "
                    + flag.results().map(MatchResult::group).reduce("", (a, b) -> a + " " + b).trim());
        }
        System.out.println(Files.readString(summary));
        System.out.println("Written to " + dir);
    }

    private static String findTailor() throws Exception {
        long self = ProcessHandle.current().pid();
        List<String> found = run(List.of(jcmd.toString(), "-l")).lines()
                .filter(l -> l.toLowerCase(Locale.ROOT).contains("tailor") && !l.contains("ProfileTailor")
                        && !l.startsWith(self + " "))
                .map(l -> l.split(" ")[0]).toList();
        if (found.size() != 1) {
            fail((found.isEmpty() ? "No running Tailor found." : "More than one Tailor found: " + found + ".")
                    + " Give its process id: java ProfileTailor.java 60 PID");
        }
        return found.getFirst();
    }

    /** Runs a diagnostic command; from a file, which spares quoting paths with spaces on Windows. */
    private static String command(String pid, String cmd) throws Exception {
        Path f = Files.createTempFile("profile-tailor", ".txt");
        try {
            Files.writeString(f, cmd + "\n");
            return run(List.of(jcmd.toString(), pid, "-f", f.toString()));
        } finally {
            Files.delete(f);
        }
    }

    private static String run(List<String> cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) {
            fail(String.join(" ", cmd) + " failed:\n" + out);
        }
        return out;
    }

    /** Thread id → name, CPU milliseconds; includes the threads of the garbage collector and compilers. */
    private static Map<String, Object[]> threads(String dump) {
        Map<String, Object[]> m = new HashMap<>();
        Matcher t = THREAD.matcher(dump);
        while (t.find()) {
            m.put(t.group(3), new Object[] {t.group(1), Double.parseDouble(t.group(2))});
        }
        return m;
    }

    private static void cpu(PrintWriter w, Map<String, Object[]> before, Map<String, Object[]> after, double wallMs) {
        Map<String, Double> groups = new HashMap<>();
        double[] total = {0};
        after.forEach((id, t) -> {
            Object[] b = before.get(id);
            double ms = (Double) t[1] - (b != null && b[0].equals(t[0]) ? (Double) b[1] : 0);
            groups.merge(((String) t[0]).replaceAll("[-#0-9]+$", ""), ms, Double::sum);
            total[0] += ms;
        });
        w.printf(Locale.ROOT, "CPU by thread, %% of one CPU (100 = one CPU busy all the time); total %.1f%n",
                100 * total[0] / wallMs);
        groups.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(12)
                .filter(e -> e.getValue() / wallMs > 0.0005)
                .forEach(e -> w.printf(Locale.ROOT, "  %6.1f  %s%n", 100 * e.getValue() / wallMs, e.getKey()));
    }

    private static void events(PrintWriter w, Path jfr) throws IOException {
        List<RecordedEvent> cpuTime = new ArrayList<>();
        List<RecordedEvent> execution = new ArrayList<>();
        int young = 0;
        int old = 0;
        int full = 0;
        double pauses = 0;
        List<Long> heapAfter = new ArrayList<>();
        try (RecordingFile f = new RecordingFile(jfr)) {
            while (f.hasMoreEvents()) {
                RecordedEvent e = f.readEvent();
                switch (e.getEventType().getName()) {
                    case "jdk.CPUTimeSample" -> cpuTime.add(e);
                    case "jdk.ExecutionSample" -> execution.add(e);
                    case "jdk.GarbageCollection" -> {
                        String n = e.getString("name");
                        if (n.contains("Full") || n.contains("SerialOld") || n.contains("ParallelOld")) {
                            full++;
                        } else if (n.contains("Old")) {
                            old++;
                        } else {
                            young++;
                        }
                        pauses += e.getDuration("sumOfPauses").toNanos() / 1e6;
                    }
                    case "jdk.GCHeapSummary" -> {
                        if (e.getString("when").startsWith("After")) {
                            heapAfter.add(e.getLong("heapUsed") >> 20);
                        }
                    }
                    default -> { }
                }
            }
        }
        w.printf(Locale.ROOT, "Garbage collections: %d young, %d old/concurrent cycles, %d full; pauses %.0f ms in all%n",
                young, old, full, pauses);
        if (!heapAfter.isEmpty()) {
            w.println("Heap in use after a collection, MB: first " + heapAfter.getFirst() + ", last "
                    + heapAfter.getLast());
        }
        boolean exact = !cpuTime.isEmpty();
        List<RecordedEvent> samples = exact ? cpuTime : execution;
        w.println("\nJava code, by " + samples.size() + (exact ? " CPU time" : " execution") + " samples:");
        if (samples.isEmpty()) {
            return;
        }
        Map<String, Integer> where = new HashMap<>();
        Map<String, Integer> kinds = new HashMap<>();
        Map<String, Integer> methods = new HashMap<>();
        for (RecordedEvent e : samples) {
            RecordedStackTrace st = e.getStackTrace();
            String kind = null;
            String place = "other threads and events";
            Set<String> seen = new HashSet<>();
            boolean hidden = false;
            for (RecordedFrame fr : st == null ? List.<RecordedFrame>of() : st.getFrames()) {
                String m = fr.getMethod().getType().getName() + "." + fr.getMethod().getName();
                if (kind == null) {
                    kind = kind(m);
                }
                if (m.startsWith("de.pkmd.tailor.") && !m.contains("ambda") && seen.add(m)) {
                    methods.merge(m.substring("de.pkmd.tailor.".length()), 1, Integer::sum);
                }
                if (m.endsWith("LogView.setSource")) {
                    hidden = true;
                }
                if (m.endsWith("LogTab.applyUpdate") || m.endsWith("LogTab.applyMerge")) {
                    place = hidden ? "tab update: laying out the end of the log (setSource)" : "tab update: rest";
                } else if (m.startsWith("javax.swing.RepaintManager")) {
                    place = "painting the window";
                } else if (m.endsWith("LogFile.poll")) {
                    place = "polling files";
                } else if (m.endsWith("MatchScan.run")) {
                    place = "background highlighting of long lines";
                } else if (m.endsWith("LogMerge.update")) {
                    place = "merging";
                } else if (m.endsWith("FilterResults.scan")) {
                    place = "filtering";
                }
            }
            where.merge(place, 1, Integer::sum);
            kinds.merge(kind == null ? "other" : kind, 1, Integer::sum);
        }
        print(w, "When:", where, samples.size(), 9);
        print(w, "What:", kinds, samples.size(), 9);
        print(w, "Tailor methods, with what they call:", methods, samples.size(), 30);
    }

    private static String kind(String method) {
        for (String[] k : KINDS) {
            for (int i = 1; i < k.length; i++) {
                if (method.startsWith(k[i])) {
                    return k[0];
                }
            }
        }
        return null;
    }

    private static void print(PrintWriter w, String title, Map<String, Integer> m, int n, int max) {
        w.println(" " + title);
        m.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(max)
                .forEach(e -> w.printf(Locale.ROOT, "  %5.1f%%  %s%n", 100.0 * e.getValue() / n, e.getKey()));
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
