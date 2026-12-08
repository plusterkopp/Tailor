package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.io.LineSearch;
import de.pkmd.tailor.io.Lines;
import de.pkmd.tailor.io.LogFile;
import de.pkmd.tailor.io.LogMerge;
import de.pkmd.tailor.io.MergedLines;
import de.pkmd.tailor.settings.FileEntry;
import de.pkmd.tailor.settings.TabState;

import javax.swing.Icon;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.pkmd.tailor.Messages.tr;
import static de.pkmd.tailor.Messages.trn;

/**
 * One open log file, or several merged by time: the main view, the lines matching the window's
 * filter, searches with the window's find query, and the glue to the polled files. The files are
 * shared with other tabs showing them.
 */
public final class LogTab extends JPanel {

    private final MainFrame owner;
    /** The file of a file tab; null in a merged tab. */
    private final LogFile file;
    /** The files shown. */
    private final List<LogFile> files;
    private final List<LogFile.Listener> fileListeners = new ArrayList<>();
    /** A merged tab's name and files with their time formats and shifts; null in a file tab. */
    private final FileEntry mergeSpec;
    private final LogMerge merge;
    private final LogView view;
    private final FilterResults results;
    private String profileName;

    private final AtomicBoolean updateQueued = new AtomicBoolean();
    private volatile boolean resetPending = true;
    private boolean firstContent = true;
    private TabState pendingRestore;
    private boolean unseen;
    private String message;

    private Future<?> task;
    private AtomicBoolean currentCancel;
    private boolean closed;
    /** A line to show once the view has it, or -1. */
    private long pendingShow = -1;

    // merged tabs
    private MergedLines shownMerge;
    private boolean merging;
    private boolean mergeAgain;
    private boolean mergeDone;
    private String mergeError;
    private final AtomicBoolean mergeCancel = new AtomicBoolean();

    /** A tab showing {@code file}. */
    LogTab(MainFrame owner, LogFile file, ViewConfig cfg, Highlighter highlighter, String profileName,
           TabState state) {
        this(owner, file, List.of(file), null, null, cfg, highlighter, profileName, state);
    }

    /** A tab showing {@code files} merged as {@code spec} says, by {@code merge}. */
    LogTab(MainFrame owner, FileEntry spec, List<LogFile> files, LogMerge merge, ViewConfig cfg,
           Highlighter highlighter, String profileName, TabState state) {
        this(owner, null, files, spec, merge, cfg, highlighter, profileName, state);
    }

    private LogTab(MainFrame owner, LogFile file, List<LogFile> files, FileEntry spec, LogMerge merge, ViewConfig cfg,
                   Highlighter highlighter, String profileName, TabState state) {
        super(new BorderLayout());
        this.owner = owner;
        this.file = file;
        this.files = List.copyOf(files);
        this.mergeSpec = spec;
        this.merge = merge;
        this.profileName = profileName;
        view = new LogView(cfg);
        view.setHighlighter(highlighter);
        view.setFollow(state != null && state.follow != null ? state.follow : owner.settings().followTail);
        view.setPlaceholder(file != null ? tr("tab.opening", file.path()) : tr("merge.reading"));
        view.setZoomHandler(owner::zoom);
        view.addChangeListener(() -> owner.tabStatusChanged(this));
        view.setContextMenu(owner::contextMenu);

        results = new FilterResults(this, cfg, highlighter);
        results.view().setContextMenu(owner::contextMenu);
        add(new LogViewPane(view), BorderLayout.CENTER);

        if (state != null) {
            pendingRestore = state;
            if (state.bookmarks != null) {
                view.bookmarks().addAll(state.bookmarks);
            }
        }

        for (LogFile f : this.files) {
            LogFile.Listener l = (lf, change) -> {
                if (change == LogFile.Change.RESET) {
                    resetPending = true;
                }
                if (updateQueued.compareAndSet(false, true)) {
                    SwingUtilities.invokeLater(this::applyUpdate);
                }
            };
            fileListeners.add(l);
            f.addListener(l);
        }
        // a shared file may have been read already and report no change for a while
        updateQueued.set(true);
        SwingUtilities.invokeLater(this::applyUpdate);
    }

    MainFrame owner() {
        return owner;
    }

    /** The file of a file tab; null in a merged tab. */
    public LogFile file() {
        return file;
    }

    /** The files this tab shows: its file, or the merged files in their order. */
    public List<LogFile> files() {
        return files;
    }

    public boolean isMerged() {
        return merge != null;
    }

    /** A merged tab's name, files, time formats and shifts; null in a file tab. */
    FileEntry mergeSpec() {
        return mergeSpec;
    }

    /** The lines shown, or about to be: the file's latest state, or the merged state in the view. */
    Lines lines() {
        if (file != null) {
            return file.lines();
        }
        return shownMerge != null ? shownMerge : merge.lines();
    }

    /**
     * The number in the lines shown now of line {@code line} of {@code from}, an earlier state: in
     * a merged log lines move when late ones are sorted in.
     */
    long toShown(Lines from, long line) {
        Lines now = lines();
        if (from != now && from instanceof MergedLines a && now instanceof MergedLines b
                && a.merge() == b.merge() && line >= 0 && line < a.lineCount()) {
            long p = b.position(a.origin(line), a.originLine(line));
            return p >= 0 ? p : line;
        }
        return line;
    }

    /** Title of the tab: the file name, or the merged tab's name. */
    String title() {
        return file != null ? file.path().getFileName().toString() : mergeSpec.getName();
    }

    /** Text for the window title: the file's path, or the merged tab's name. */
    String longTitle() {
        return file != null ? file.path().toString() : mergeSpec.getName();
    }

    /** Tooltip of the tab: the file's path, or for a merged tab its files with their colors. */
    String tooltip() {
        if (file != null) {
            return file.path().toString();
        }
        Color bg = view.config().background();
        StringBuilder sb = new StringBuilder("<html><b>").append(escape(mergeSpec.getName()))
                .append("</b><table cellspacing=2 cellpadding=0>");
        for (int i = 0; i < files.size(); i++) {
            sb.append("<tr><td bgcolor=").append(OriginColors.hex(OriginColors.stripe(i, bg)))
                    .append(">&nbsp;&nbsp;&nbsp;</td><td>&nbsp;").append(escape(files.get(i).path().toString()))
                    .append("</td></tr>");
        }
        return sb.append("</table></html>").toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** The color of the file at {@code index} of a merged tab, as its stripe in the gutter. */
    Color originColor(int index) {
        return OriginColors.stripe(index, view.config().background());
    }

    /** Selects line {@code line} and shows it, also if the file is still being read. */
    void showLine(long line) {
        view.setFollow(false);
        if (line < view.lineCount()) {
            view.goToLine(line, true);
            pendingShow = -1;
        } else {
            pendingShow = line;
        }
    }

    public LogView view() {
        return view;
    }

    /** Lines of this file matching the window's filter. */
    FilterResults results() {
        return results;
    }

    public String profileName() {
        return profileName;
    }

    void setProfile(String name, Highlighter h) {
        profileName = name;
        view.setHighlighter(h);
        results.setHighlighter(h);
    }

    void setConfig(ViewConfig cfg) {
        view.setConfig(cfg);
        results.setConfig(cfg);
    }

    /** True if the file changed while the tab was not selected. */
    boolean isUnseen() {
        return unseen;
    }

    void markSeen() {
        unseen = false;
    }

    /** Transient status (search progress, "not found", ...), or null. */
    String message() {
        return message;
    }

    private void setMessage(String m) {
        message = m;
        owner.tabStatusChanged(this);
    }

    void setCharset(Charset cs) {
        if (file != null) {
            file.setCharset(cs);
            owner.poller().pollNow(file);
        }
    }

    void reload() {
        for (LogFile f : files) {
            f.requestReset();
            owner.poller().pollNow(f);
        }
    }

    void dispose() {
        closed = true;
        cancelTask();
        results.dispose();
        mergeCancel.set(true);
        for (int i = 0; i < files.size(); i++) {
            files.get(i).removeListener(fileListeners.get(i));
            owner.release(files.get(i));
        }
    }

    // ------------------------------------------------------------------ state

    /** Current view state, for the session. */
    TabState captureState() {
        TabState s = new TabState();
        s.follow = view.isFollow();
        s.topLine = view.topLine();
        s.caretLine = view.caretLine();
        s.bookmarks = new ArrayList<>(view.bookmarks());
        return s;
    }

    /** Restores the position once the file has been indexed far enough. */
    private void restorePosition() {
        TabState s = pendingRestore;
        if (s == null || Boolean.TRUE.equals(s.follow)) {
            pendingRestore = null;
            return;
        }
        long n = view.lineCount();
        long target = Math.max(s.topLine, s.caretLine);
        if (target >= n && (file != null ? file.state() == LogFile.State.INDEXING : !mergeDone)) {
            return; // not there yet
        }
        pendingRestore = null;
        if (s.topLine >= 0 && s.topLine < n) {
            view.scrollToLine(s.topLine);
        }
        if (s.caretLine >= 0 && s.caretLine < n) {
            view.goToLine(s.caretLine, false);
        }
    }

    // ------------------------------------------------------------------ file updates

    private void applyUpdate() {
        updateQueued.set(false);
        if (closed) {
            return;
        }
        if (merge != null) {
            requestMerge();
            return;
        }
        boolean reset = resetPending;
        resetPending = false;
        long before = view.lineCount();
        Lines idx = file.lines();
        boolean keepBookmarks = firstContent && pendingRestore != null;
        var marks = keepBookmarks ? new ArrayList<>(view.bookmarks()) : null;
        view.setSource(LineSource.of(idx), reset);
        if (marks != null) {
            view.bookmarks().addAll(marks.stream().filter(l -> l < idx.lineCount() || idx.lineCount() == 0)
                    .toList());
        }
        if (idx.lineCount() > 0) {
            firstContent = false;
        }
        view.setPlaceholder(switch (file.state()) {
            case OPENING -> tr("tab.openingShort");
            case MISSING -> tr("tab.notFound", file.path());
            case ERROR -> tr("tab.cannotRead", file.error());
            default -> tr("tab.empty");
        });
        if (pendingRestore != null && idx.lineCount() > 0) {
            restorePosition();
        }
        showPending();
        boolean grew = reset || idx.lineCount() != before;
        if (grew && !owner.isSelected(this)) {
            unseen = true;
        }
        owner.tabUpdated(this, grew);
    }

    private void showPending() {
        if (pendingShow >= 0 && pendingShow < view.lineCount()) {
            view.goToLine(pendingShow, true);
            pendingShow = -1;
        }
    }

    // ------------------------------------------------------------------ merging

    /** Brings the merge up to date in the background, once the files have been read. */
    private void requestMerge() {
        if (closed) {
            return;
        }
        if (merging) {
            mergeAgain = true;
            return;
        }
        if (!merge.ready()) {
            owner.tabStatusChanged(this);
            return; // a file is still being read; it reports when it is done
        }
        merging = true;
        mergeAgain = false;
        owner.background().submit(() -> {
            MergedLines result = null;
            String error = null;
            try {
                result = merge.update(mergeCancel::get, s -> SwingUtilities.invokeLater(() -> applyMerge(s)));
            } catch (IOException | RuntimeException e) {
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            MergedLines r = result;
            String err = error;
            SwingUtilities.invokeLater(() -> {
                merging = false;
                mergeError = err;
                if (r != null) {
                    mergeDone = true;
                    applyMerge(r);
                }
                if (mergeAgain) {
                    requestMerge();
                } else {
                    owner.tabStatusChanged(this);
                }
            });
        });
    }

    /** Shows a merged state, keeping the position where late lines were sorted in. */
    private void applyMerge(MergedLines s) {
        if (closed) {
            return;
        }
        MergedLines old = shownMerge;
        boolean reset = old == null || old.generation() != s.generation();
        if (!reset && s.version() <= old.version()) {
            if (pendingRestore != null && mergeDone) {
                restorePosition();
            }
            return;
        }
        long before = view.lineCount();
        if (reset) {
            List<Long> marks = pendingRestore != null && pendingRestore.bookmarks != null
                    ? pendingRestore.bookmarks : List.of();
            view.setSource(LineSource.of(s), true);
            view.bookmarks().addAll(marks);
        } else {
            view.setSource(LineSource.of(s), s.sameAs(old), n -> s.position(old.origin(n), old.originLine(n)));
        }
        shownMerge = s;
        view.setPlaceholder(tr(mergeDone ? "merge.empty" : "merge.merging"));
        if (pendingRestore != null && (s.lineCount() > 0 || mergeDone)) {
            restorePosition();
        }
        showPending();
        boolean grew = reset || s.lineCount() != before || s.sameAs(old) < before;
        if (grew && !owner.isSelected(this)) {
            unseen = true;
        }
        owner.tabUpdated(this, grew);
    }

    // ------------------------------------------------------------------ find

    /** Stops a running search and clears its message. */
    void clearSearch() {
        cancelTask();
        setMessage(null);
    }

    /**
     * Finds the next or previous match of the window's find query, starting at the current line.
     *
     * @param label  the query text, for messages
     * @param result receives whether a match was found
     */
    void find(Query q, String label, boolean forward, Consumer<Boolean> result) {
        Pattern hp = q.highlightPattern();
        // further matches in the current line first
        long caret = view.caretLine();
        LogView.Pos selStart = view.selectionStart();
        LogView.Pos selEnd = view.selectionEnd();
        if (hp != null && caret >= 0 && selStart != null && selStart.line() == caret && selEnd.line() == caret) {
            String text = view.source().line(caret);
            if (q.matches(text)) {
                int[] r = forward ? nextRange(hp, text, selEnd.col()) : prevRange(hp, text, selStart.col());
                if (r != null) {
                    view.select(caret, r[0], r[1]);
                    setMessage(null);
                    result.accept(true);
                    return;
                }
            }
        }
        long from = caret >= 0 ? caret + (forward ? 1 : -1) : forward ? view.topLine() : view.topLine() - 1;
        if (!forward && from < 0) {
            from = view.lineCount() - 1;
        }
        search(from, forward, q::matches, tr("search.text.searching", label),
                pct -> tr("search.text.progress", label, pct), tr("search.text.notFound", label), result, line -> {
            String text = view.source().line(line);
            int[] r = hp == null ? null : forward ? nextRange(hp, text, 0) : prevRange(hp, text, text.length() + 1);
            if (r != null) {
                view.select(line, r[0], r[1]);
            } else {
                view.goToLine(line, true);
            }
        });
    }

    private static int[] nextRange(Pattern p, String text, int from) {
        Matcher m = p.matcher(text);
        int pos = Math.min(from, text.length());
        while (pos <= text.length() && m.find(pos)) {
            if (m.end() > m.start()) {
                return new int[]{m.start(), m.end()};
            }
            pos = m.end() + 1;
        }
        return null;
    }

    private static int[] prevRange(Pattern p, String text, int before) {
        Matcher m = p.matcher(text);
        int[] last = null;
        while (m.find() && m.start() < before) {
            if (m.end() > m.start()) {
                last = new int[]{m.start(), m.end()};
            }
        }
        return last;
    }

    /** Jumps to the next line colored by a line rule of the highlight profile. */
    void nextHighlighted(boolean forward) {
        Highlighter h = view.highlighter();
        if (!h.hasLineRules()) {
            setMessage(tr("search.noLineRules"));
            return;
        }
        long caret = view.caretLine() >= 0 ? view.caretLine() : view.topLine();
        long from = caret + (forward ? 1 : -1);
        if (!forward && from < 0) {
            from = view.lineCount() - 1;
        }
        search(from, forward, h::matchesLineRule, tr("search.highlighted.searching"),
                pct -> tr("search.highlighted.progress", pct), tr("search.highlighted.notFound"), found -> { },
                line -> view.goToLine(line, true));
    }

    /**
     * Searches the file for a line {@code pred} accepts, in the background.
     *
     * @param searching message while searching; {@code progress} with the percentage done
     * @param notFound  message if no line is found
     */
    private void search(long from, boolean forward, Predicate<String> pred, String searching,
                        IntFunction<String> progress, String notFound, Consumer<Boolean> onResult,
                        LongConsumer onFound) {
        cancelTask();
        Lines idx = lines();
        if (idx.lineCount() == 0) {
            return;
        }
        AtomicBoolean cancel = new AtomicBoolean();
        currentCancel = cancel;
        long total = idx.lineCount();
        setMessage(searching);
        task = owner.background().submit(() -> {
            LineSearch.Result r;
            try {
                r = LineSearch.find(idx, from, forward, true, pred,
                        line -> SwingUtilities.invokeLater(() -> {
                            if (!cancel.get()) {
                                setMessage(progress.apply(
                                        (int) (forward ? line * 100 / total : 100 - line * 100 / total)));
                            }
                        }),
                        cancel::get);
            } catch (IOException | RuntimeException e) {
                SwingUtilities.invokeLater(() -> setMessage(tr("search.failed", e.getMessage())));
                return;
            }
            LineSearch.Result result = r;
            SwingUtilities.invokeLater(() -> {
                if (cancel.get()) {
                    return;
                }
                if (result.found()) {
                    onFound.accept(toShown(idx, result.line()));
                    setMessage(result.wrapped()
                            ? tr(forward ? "search.wrappedToTop" : "search.wrappedToEnd")
                            : null);
                    onResult.accept(true);
                } else {
                    setMessage(notFound);
                    onResult.accept(false);
                }
            });
        });
    }

    void cancelTask() {
        if (currentCancel != null) {
            currentCancel.set(true);
        }
        if (task != null) {
            task.cancel(false);
            task = null;
        }
    }

    // ------------------------------------------------------------------ status

    String statusText() {
        if (merge != null) {
            return mergeStatusText();
        }
        Lines idx = file.lines();
        StringBuilder sb = new StringBuilder();
        switch (file.state()) {
            case INDEXING -> sb.append(tr("state.indexing", (int) (file.progress() * 100)));
            case MISSING -> sb.append(tr("state.missing"));
            case ERROR -> sb.append(tr("state.error"));
            case OPENING -> sb.append(tr("state.opening"));
            case LIVE -> sb.append(tr("state.live"));
        }
        sb.append("   ").append(trn("status.lines", idx.lineCount(), Format.count(idx.lineCount()))).append("   ")
                .append(Format.bytes(file.fileSize())).append("   ")
                .append(file.encoding().displayName());
        if (view.caretLine() >= 0) {
            sb.append("   ").append(tr("status.caretLine", Format.count(view.caretLine() + 1)));
        }
        return sb.toString();
    }

    private String mergeStatusText() {
        StringBuilder sb = new StringBuilder();
        long size = 0;
        long total = 0;
        for (LogFile f : files) {
            size += f.fileSize();
            total += f.index().lineCount();
        }
        Lines shown = lines();
        if (mergeError != null) {
            sb.append(tr("state.error"));
        } else if (!merge.ready()) {
            sb.append(tr("merge.state.reading"));
        } else if (!mergeDone) {
            sb.append(tr("merge.state.merging", total == 0 ? 0 : (int) Math.min(99, shown.lineCount() * 100 / total)));
        } else {
            sb.append(tr("state.live"));
        }
        sb.append("   ").append(trn("status.lines", shown.lineCount(), Format.count(shown.lineCount()))).append("   ")
                .append(Format.bytes(size));
        if (view.caretLine() >= 0) {
            sb.append("   ").append(tr("status.caretLine", Format.count(view.caretLine() + 1)));
        }
        return sb.toString();
    }

    /**
     * For the status bar of a merged tab: the file the current line comes from and its line number
     * there, else the files merged; an error of the merge first.
     */
    String mergeStatus() {
        if (mergeError != null) {
            return tr("status.error", mergeError);
        }
        long c = view.caretLine();
        LineSource src = view.source();
        int o = c >= 0 && c < src.lineCount() ? src.origin(c) : -1;
        if (o >= 0) {
            return tr("merge.status.line", files.get(o).path(), Format.count(src.originLine(c) + 1));
        }
        List<String> names = files.stream().map(f -> f.path().getFileName().toString()).toList();
        return tr("merge.status.files", String.join(", ", names));
    }

    /** For the status bar of a merged tab: the color of the file the current line comes from, or null. */
    Icon mergeStatusIcon() {
        long c = view.caretLine();
        LineSource src = view.source();
        int o = c >= 0 && c < src.lineCount() ? src.origin(c) : -1;
        return o < 0 ? null : Icons.swatch(originColor(o), 12, 12);
    }

    /** Path of the file line {@code line} of {@code v}, a view of this tab, comes from; null if not merged. */
    Path originPath(LogView v, long line) {
        int o = line >= 0 && line < v.lineCount() ? v.source().origin(line) : -1;
        return o < 0 ? null : files.get(o).path();
    }
}
