package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.io.Lines;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import static de.pkmd.tailor.Messages.tr;
import static de.pkmd.tailor.Messages.trn;

/**
 * The lines of one tab's log matching the window's filter query (or, inverted, the others), and
 * the view listing them. Keeps up with the log as it grows: only new lines are scanned, and in a
 * merged log the lines from where late lines were sorted in. Moving the current line in the list
 * moves the tab's main view to the same line.
 */
final class FilterResults {

    private static final long PUBLISH_MS = 200;

    /**
     * Matching lines of one scan state: {@code lines} are complete and only appended to, so
     * snapshots stay valid; {@code tentative} are lines that may still change.
     */
    private record Snapshot(Lines source, long[] lines, int count, long[] tentative) {
    }

    private final LogTab tab;
    private final LogView view;
    private final LogViewPane pane;
    private Runnable statusListener = () -> { };
    private String status = " ";

    // requested query; the scan catches up with it
    private Query query;
    private boolean invert;

    // scan state: touched by at most one background task at a time; the EDT starts tasks
    private long[] lines = new long[1024];
    private int count;
    private long scanned;
    private Lines scannedLines;
    private Query scannedQuery;
    private boolean scannedInvert;
    private boolean scanning;
    private boolean again;
    private final AtomicBoolean cancel = new AtomicBoolean();
    private int scanId;
    private long lastCaret = -1;

    FilterResults(LogTab tab, ViewConfig cfg, Highlighter highlighter) {
        this.tab = tab;
        view = new LogView(cfg);
        view.setHighlighter(highlighter);
        view.setBookmarksEnabled(false);
        view.setFollow(true);
        view.setPlaceholder(tr("filter.hint"));
        view.addChangeListener(this::viewChanged);
        pane = new LogViewPane(view);
    }

    LogViewPane pane() {
        return pane;
    }

    LogView view() {
        return view;
    }

    /** "1,234 matching lines" etc. */
    String status() {
        return status;
    }

    void onStatus(Runnable r) {
        statusListener = r;
    }

    void setConfig(ViewConfig cfg) {
        view.setConfig(cfg);
    }

    void setHighlighter(Highlighter h) {
        view.setHighlighter(h);
    }

    void dispose() {
        cancel.set(true);
        scanId++;
    }

    /** Applies the window's query; rescans only if it differs from what was scanned. */
    void setQuery(Query q, boolean inv) {
        query = q;
        invert = inv;
        if (q == null) {
            cancel.set(true);
            scanId++;
            scannedQuery = null;
            view.setSearchPattern(null);
            view.setSource(LineSource.EMPTY, true);
            view.setPlaceholder(tr("filter.hint"));
            setStatus(" ");
            return;
        }
        if (q != scannedQuery || inv != scannedInvert) {
            cancel.set(true); // a running scan for the old query stops and restarts via update()
        }
        update();
    }

    /**
     * Scans what is new: the whole log after a query change or reset, else the lines added or, in a
     * merged log, changed.
     */
    void update() {
        if (query == null) {
            return;
        }
        if (scanning) {
            again = true;
            return;
        }
        boolean fresh = query != scannedQuery || invert != scannedInvert;
        Lines now = tab.lines();
        if (!fresh && now == scannedLines && now.completeLines() == now.lineCount()) {
            return; // nothing new
        }
        long keep = fresh || scannedLines == null ? 0 : now.sameAs(scannedLines);
        scanning = true;
        again = false;
        cancel.set(false);
        Query q = query;
        boolean inv = invert;
        int id = ++scanId;
        if (fresh || keep == 0 && scanned > 0) {
            view.setSearchPattern(!inv ? q.highlightPattern() : null);
            view.setSource(LineSource.EMPTY, true);
            view.setPlaceholder(tr("filter.scanning"));
        }
        tab.owner().background().submit(() -> scan(id, q, inv, now, keep));
    }

    private void scan(int id, Query q, boolean inv, Lines now, long keep) {
        if (keep == 0) {
            lines = new long[1024];
            count = 0;
            scanned = 0;
        } else if (keep < scanned) {
            int i = Arrays.binarySearch(lines, 0, count, keep);
            lines = Arrays.copyOf(lines, lines.length); // shown snapshots keep the old matches
            count = i >= 0 ? i : -i - 1;
            scanned = keep;
        }
        scannedLines = now;
        long complete = now.completeLines();
        long total = now.lineCount();
        long[][] tentative = {new long[16]};
        int[] tentativeCount = {0};
        long[] lastPublish = {System.currentTimeMillis()};
        String error = null;
        try {
            now.forEachLine(scanned, total, (line, text) -> {
                boolean m = q.matches(text) != inv;
                if (line < complete) {
                    if (m) {
                        add(line);
                    }
                    scanned = line + 1;
                } else if (m) {
                    if (tentativeCount[0] == tentative[0].length) {
                        tentative[0] = Arrays.copyOf(tentative[0], tentativeCount[0] * 2);
                    }
                    tentative[0][tentativeCount[0]++] = line;
                }
                long t = System.currentTimeMillis();
                if (t - lastPublish[0] > PUBLISH_MS) {
                    lastPublish[0] = t;
                    publish(id, new Snapshot(now, lines, count, new long[0]), line, total);
                }
                return !cancel.get();
            }, cancel::get);
        } catch (IOException | RuntimeException e) {
            error = e.getMessage();
        }
        boolean cancelled = cancel.get();
        Snapshot snap = new Snapshot(now, lines, count, Arrays.copyOf(tentative[0], tentativeCount[0]));
        String err = error;
        SwingUtilities.invokeLater(() -> {
            scanning = false;
            if (!cancelled && id == scanId) {
                scannedQuery = q;
                scannedInvert = inv;
                show(snap, total, total, err);
                view.setPlaceholder(tr("filter.noMatches"));
            } else {
                scannedQuery = null; // incomplete: start over
            }
            if (again || cancelled) {
                update();
            }
        });
    }

    private void add(long line) {
        if (count == lines.length) {
            if (count == Integer.MAX_VALUE - 8) {
                return;
            }
            lines = Arrays.copyOf(lines, (int) Math.min(Integer.MAX_VALUE - 8L, lines.length * 2L));
        }
        lines[count++] = line;
    }

    private void publish(int id, Snapshot snap, long at, long total) {
        SwingUtilities.invokeLater(() -> {
            if (id == scanId && !cancel.get()) {
                show(snap, at, total, null);
            }
        });
    }

    private void show(Snapshot snap, long at, long total, String error) {
        LineSource base = LineSource.of(snap.source());
        view.setSource(new LineSource() {
            @Override
            public long lineCount() {
                return snap.count() + snap.tentative().length;
            }

            @Override
            public String line(long n) {
                return base.line(lineNumber(n));
            }

            @Override
            public long lineNumber(long n) {
                return n < snap.count() ? snap.lines()[(int) n] : snap.tentative()[(int) (n - snap.count())];
            }

            @Override
            public long truncatedLength(long n) {
                return base.truncatedLength(lineNumber(n));
            }

            @Override
            public int origin(long n) {
                return base.origin(lineNumber(n));
            }

            @Override
            public long originLine(long n) {
                return base.originLine(lineNumber(n));
            }

            @Override
            public int[] timeStamp(long n, String text) {
                return base.timeStamp(lineNumber(n), text);
            }
        }, false);
        shownSource = snap.source();
        long n = view.lineCount();
        String text = trn(invert ? "filter.countInverted" : "filter.count", n, Format.count(n));
        if (at < total && total > 0) {
            text += "   " + tr("filter.progress", (int) (at * 100 / total));
        }
        if (error != null) {
            text += "   " + tr("filter.error", error);
        }
        setStatus(text);
    }

    /** The state of the log the shown matches refer to. */
    private Lines shownSource;

    private void setStatus(String s) {
        status = s;
        statusListener.run();
    }

    private void viewChanged() {
        long caret = view.caretLine();
        if (caret != lastCaret) {
            lastCaret = caret;
            if (caret >= 0 && caret < view.lineCount() && shownSource != null) {
                tab.view().goToLine(tab.toShown(shownSource, view.source().lineNumber(caret)), true);
            }
        }
    }
}
