# Profiling Tailor with replayed logs

Two programs, each a single file for Java 21 or newer. `ProfileTailor` needs a JDK (it uses `jcmd`).
They work on Windows, Linux and macOS; the commands below are for PowerShell, in this folder. In Cygwin
they are the same, except that Java needs Windows paths, `"$(cygpath -w ~/logs/archive)"`, and that the
settings are copied with `cp "$APPDATA/Tailor/settings.json" profile-settings.json`.

What is known so far, measured on Linux with 28 growing logs: with **word wrap** on, 0.4.0 lays out
the end of every log each time it grows, also in hidden tabs, and keeps up to 4,000 laid out lines
per tab. That took most of the CPU time, and up to 3 GB of heap. When the heap is limited to less than
that, garbage collection takes over: at 1.5 GB, half a CPU instead of a tenth. Java's limit is a
quarter of the computer's memory. 0.4.1 no longer lays out hidden logs.

On Windows (8 cores, 31 replayed logs, Java 25, no limit on the heap), 0.4.0 took 33 % of one CPU and
0.4.1 11 %, without the 7 % of the recorder. With GraalVM, its compiler took another 11 to 16 %, also
minutes after the start; that of Java 25 took 2 %.

## 0. In real use, if the load is high right now

```powershell
java ProfileTailor.java 60
```

It finds the running Tailor and records it for 60 s. That is better than any replay.

## 1. Find a run

```powershell
java LogReplay.java list D:\path\to\archives
```

Lists every run below that folder in seconds, with its start, about how long it was, its size and its
largest log. It reads `*.log` and `*.log.zip` files; nothing has to be unpacked. Then, for a run that
looks busy:

```powershell
java LogReplay.java scan D:\path\to\archives\one-run
```

Reads all of its logs and shows the minutes with the most lines, long lines and data.

## 2. Replay it

```powershell
java LogReplay.java replay D:\path\to\archives\one-run 2026-01-31T09:05:00 1 900
```

The time is where to start, `1` the speed (1: as fast as it was), `900` the seconds. It prepares the
files in `replay-logs`, which need as much disk space as what is replayed, and waits. Start Tailor
with a copy of your settings, so that your own session stays as it is. Without the copy, Tailor starts
with its defaults, and those have word wrap off, which is what the load depends on. The `./` matters:
0.4.0 cannot save settings to a file given without a folder. (With a slash, as Cygwin drops a backslash.)

```powershell
Copy-Item "$env:APPDATA\Tailor\settings.json" profile-settings.json
```

```powershell
java -jar tailor-0.4.0.jar --config ./profile-settings.json
```

Close the tabs it restores, open the files in `replay-logs` (Ctrl+O, or drag them in) and set it up
as in real use: word wrap, the tab in front, following or not, filter, merged or not. Then press
Enter in the window of the replay.

## 3. Record

```powershell
java ProfileTailor.java 60
```

Once in the first minutes and once after about 15, when the hidden tabs have filled their caches.

## 4. Compare

The same again with 0.4.1 (`mvn package` in the folder above builds
`target\tailor-0.4.1-all.jar`), and with 0.4.0 and word wrap off (Alt+Z).

## Results

Each recording is a folder `tailor-profile-…`. Its `summary.txt` has the CPU time per thread (100: one
CPU busy all the time), garbage collection, and what the Java code was doing; it has no log lines and
no file names and can be committed. `profile.jfr` leaves out environment variables, system properties
and the process list, but has Tailor's command line and may have file paths, so Git ignores it here.

| In the summary | Means |
|---|---|
| `tab update: laying out the end of the log` is most of it | the cause known so far |
| `GC Thread`, `G1 Conc` high, heap near its limit | the layouts kept for hidden tabs |
| `highlighting (rules)` or thread `highlight` high | rules on long lines |
| `painting the window`, `drawing (Java 2D)` high | drawing on Windows |
| `poll-worker` high | opening and reading the files, perhaps slowed by a virus scanner |
| `C2 CompilerThread` high | Java is still warming up: record again a few minutes later |

Where there are only execution samples (all but Java 25 on Linux), the part about Java code shows
where threads were running, not exactly how much CPU time they took. The CPU time per thread is exact.
