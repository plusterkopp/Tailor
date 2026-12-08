package de.pkmd.tailor.ui;

import de.pkmd.tailor.Tailor;
import de.pkmd.tailor.highlight.HighlightProfile;
import de.pkmd.tailor.highlight.HighlightRule;
import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.io.FilePoller;
import de.pkmd.tailor.io.LogFile;
import de.pkmd.tailor.io.LogMerge;
import de.pkmd.tailor.io.TimeFormat;
import de.pkmd.tailor.settings.FileEntry;
import de.pkmd.tailor.settings.FileSet;
import de.pkmd.tailor.settings.SavedFilter;
import de.pkmd.tailor.settings.Settings;
import de.pkmd.tailor.settings.SettingsStore;
import de.pkmd.tailor.settings.TabState;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static de.pkmd.tailor.Messages.tr;

/** Main window: tabs of log files, menus, toolbar and status bar. */
public final class MainFrame extends JFrame {

    private static final int MENU = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    // shortcuts of the menu bar that the context menu of the log views shows too
    private static final KeyStroke COPY = KeyStroke.getKeyStroke(KeyEvent.VK_C, MENU);
    private static final KeyStroke COPY_LINES = KeyStroke.getKeyStroke(KeyEvent.VK_C, MENU | InputEvent.SHIFT_DOWN_MASK);
    private static final KeyStroke SELECT_ALL = KeyStroke.getKeyStroke(KeyEvent.VK_A, MENU);
    private static final KeyStroke FIND = KeyStroke.getKeyStroke(KeyEvent.VK_F, MENU);
    private static final KeyStroke TOGGLE_BOOKMARK = KeyStroke.getKeyStroke(KeyEvent.VK_F2, MENU);
    private static final KeyStroke SAVE_FILTER = KeyStroke.getKeyStroke(KeyEvent.VK_S, MENU);
    private static final KeyStroke MERGE_TABS = KeyStroke.getKeyStroke(KeyEvent.VK_M, MENU | InputEvent.SHIFT_DOWN_MASK);
    /** Most saved filters the Filters menu lists; the dialog has them all. */
    private static final int MAX_FILTERS_IN_MENU = 20;
    private static final List<String> COMMON_CHARSETS = List.of("UTF-8", "ISO-8859-1", "ISO-8859-15",
            "windows-1252", "UTF-16LE", "UTF-16BE", "US-ASCII");

    private final SettingsStore store;
    private final Settings settings;
    private final FilePoller poller;
    private final ExecutorService background = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "search");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Highlighter> highlighters = new HashMap<>();
    /** The open files, shared by the tabs showing them. */
    private final Map<Path, SharedFile> shared = new HashMap<>();
    private ViewConfig viewConfig;

    private final FileTabs tabs = new FileTabs();
    private final JLabel statusLeft = new JLabel(" ");
    private final JLabel statusRight = new JLabel(" ");
    private final JToggleButton followButton = new JToggleButton(tr("toolbar.follow"), Icons.follow());
    private final JToggleButton wrapButton = new JToggleButton(tr("toolbar.wrap"), Icons.wrap());
    private final JComboBox<String> profileCombo = new JComboBox<>();
    private final JCheckBoxMenuItem followItem = new JCheckBoxMenuItem();
    private final JCheckBoxMenuItem wrapItem = new JCheckBoxMenuItem();
    private final JCheckBoxMenuItem lineNumbersItem = new JCheckBoxMenuItem();
    private final Timer statusTimer = new Timer(1000, e -> updateStatus());
    private final Timer autosaveTimer = new Timer(30_000, e -> autosave());
    private final JToggleButton filterButton = new JToggleButton(tr("toolbar.filter"), Icons.filter());
    private final JCheckBoxMenuItem filterItem = new JCheckBoxMenuItem();
    private final JMenu filtersMenu = new JMenu(tr("menu.filters"));
    private final FilterPane filterPane;
    private final FindBar findBar;
    /** Tabs with the find bar below; the top of the split when the filter pane is shown. */
    private final JPanel mainArea = new JPanel(new BorderLayout());
    private final JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
    private boolean filterVisible;
    private String lastSavedJson;
    private boolean syncing;

    public MainFrame(SettingsStore store, Settings settings) {
        super("Tailor");
        this.store = store;
        this.settings = settings;
        this.poller = new FilePoller(settings.pollIntervalMs);
        this.viewConfig = ViewConfig.from(settings);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setIconImages(Icons.appIcons());

        tabs.putClientProperty("JTabbedPane.tabClosable", true);
        tabs.putClientProperty("JTabbedPane.tabCloseToolTipText", tr("tab.close.tip", keyText(KeyEvent.VK_W, MENU)));
        tabs.onSideWidthChanged(w -> {
            settings.sideTabWidth = w;
            saveSettings();
        });
        tabs.putClientProperty("JTabbedPane.tabCloseCallback", (IntConsumer) i -> closeTab(tab(i)));
        tabs.putClientProperty("JTabbedPane.showTabSeparators", true);
        tabs.addChangeListener(e -> selectedTabChanged());
        tabs.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                handleTabMouse(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                handleTabMouse(e);
            }
        });

        JPanel status = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)));
        status.add(statusLeft, BorderLayout.CENTER);
        status.add(statusRight, BorderLayout.EAST);

        filterPane = new FilterPane(this, SAVE_FILTER);
        filterPane.restore(settings.filter);
        filterPane.savedFilters().onManage(this::manageFilters);
        filterPane.savedFilters().onChange(() -> {
            buildFiltersMenu();
            saveSettings();
        });
        findBar = new FindBar(this);
        findBar.restore(settings.find);
        findBar.setVisible(false);
        mainArea.add(tabs, BorderLayout.CENTER);
        mainArea.add(findBar, BorderLayout.SOUTH);
        split.setResizeWeight(0.7);
        split.setContinuousLayout(true);
        split.setBorder(null);

        setJMenuBar(createMenuBar());
        getContentPane().add(createToolBar(), BorderLayout.NORTH);
        getContentPane().add(mainArea, BorderLayout.CENTER);
        getContentPane().add(status, BorderLayout.SOUTH);
        FileDropHandler drop = new FileDropHandler();
        setTransferHandler(drop);
        tabs.setTransferHandler(drop);
        applyTabs();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
        restoreBounds();
        statusTimer.start();
        autosaveTimer.start();
        if (settings.filter.visible) {
            setFilterVisible(true);
        }
        updateControls();
    }

    // ------------------------------------------------------------------ accessors for tabs

    FilePoller poller() {
        return poller;
    }

    ExecutorService background() {
        return background;
    }

    Settings settings() {
        return settings;
    }

    private LogTab tab(int i) {
        return i >= 0 && i < tabs.getTabCount() ? (LogTab) tabs.getComponentAt(i) : null;
    }

    private LogTab current() {
        return tab(tabs.getSelectedIndex());
    }

    boolean isSelected(LogTab t) {
        return t == current();
    }

    private List<LogTab> allTabs() {
        List<LogTab> l = new ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            l.add(tab(i));
        }
        return l;
    }

    private void withTab(Consumer<LogTab> action) {
        LogTab t = current();
        if (t != null) {
            action.accept(t);
        }
    }

    /** The background of the log views, which colors like those of merged files are made for. */
    java.awt.Color viewBackground() {
        return viewConfig.background();
    }

    Highlighter highlighter(String profile) {
        HighlightProfile p = settings.profile(profile);
        return highlighters.computeIfAbsent(p.getName(), n -> Highlighter.compile(p, viewConfig.colors()));
    }

    // ------------------------------------------------------------------ opening and closing

    public void openPaths(List<Path> paths) {
        LogTab first = null;
        for (Path p : paths) {
            LogTab t = openFile(new FileEntry(p.toString()));
            if (first == null) {
                first = t;
            }
        }
        if (first != null) {
            tabs.setSelectedComponent(first);
        }
    }

    /**
     * Opens the file (or selects its tab if it is already open), or for a merged entry a merged
     * tab of its files.
     */
    LogTab openFile(FileEntry entry) {
        if (entry.isMerged()) {
            return openMerged(entry, -1);
        }
        Path path = Path.of(entry.getPath()).toAbsolutePath().normalize();
        for (LogTab t : allTabs()) {
            if (!t.isMerged() && t.file().path().equals(path)) {
                return t;
            }
        }
        LogFile file = acquire(path, entry.getCharset());
        String profile = settings.findProfile(entry.getProfile()).map(HighlightProfile::getName)
                .orElse(HighlightProfile.DEFAULT_NAME);
        LogTab tab = new LogTab(this, file, viewConfig, highlighter(profile), profile, entry.getState());
        tab.view().setSearchPattern(findBar.highlightPattern());
        tabs.addTab(tab.title(), null, tab, tab.tooltip());
        settings.addRecent(path.toString());
        if (tabs.getTabCount() == 1) {
            tabs.setSelectedIndex(0);
        }
        return tab;
    }

    /**
     * Opens a tab with the files of {@code spec} merged by time, at tab position {@code index}, or
     * at the end if -1. A file listed twice is merged once.
     */
    LogTab openMerged(FileEntry spec, int index) {
        List<LogFile> files = new ArrayList<>();
        List<FileEntry> used = new ArrayList<>();
        List<LogMerge.Source> sources = new ArrayList<>();
        for (FileEntry e : spec.getMerge()) {
            Path path = Path.of(e.getPath()).toAbsolutePath().normalize();
            if (files.size() == LogMerge.MAX_FILES || files.stream().anyMatch(f -> f.path().equals(path))) {
                continue;
            }
            LogFile f = acquire(path, e.getCharset());
            files.add(f);
            FileEntry u = e.copy();
            u.setPath(path.toString());
            u.setState(null);
            used.add(u);
            sources.add(new LogMerge.Source(f, timeFormat(e.getTimeFormat()), e.getTimeShift()));
        }
        FileEntry s = FileEntry.merged(spec.getName(), used);
        String profile = settings.findProfile(spec.getProfile()).map(HighlightProfile::getName)
                .orElse(HighlightProfile.DEFAULT_NAME);
        LogTab tab = new LogTab(this, s, files, new LogMerge(sources), viewConfig, highlighter(profile), profile,
                spec.getState());
        tab.view().setSearchPattern(findBar.highlightPattern());
        if (index >= 0 && index <= tabs.getTabCount()) {
            tabs.insertTab(tab.title(), Icons.merged(), tab, tab.tooltip(), index);
        } else {
            tabs.addTab(tab.title(), Icons.merged(), tab, tab.tooltip());
        }
        if (tabs.getTabCount() == 1) {
            tabs.setSelectedIndex(0);
        }
        return tab;
    }

    /** The time stamp format for a pattern of a merged file; null to detect it. */
    private static TimeFormat timeFormat(String pattern) {
        try {
            return pattern == null ? null : TimeFormat.ofPattern(pattern);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A file open in one or more tabs. */
    private static final class SharedFile {
        final LogFile file;
        int users;

        SharedFile(LogFile file) {
            this.file = file;
        }
    }

    /**
     * The file at {@code path}, shared with the tabs that already show it; polled while a tab
     * shows it. An encoding given replaces the one it has.
     */
    LogFile acquire(Path path, String charset) {
        SharedFile s = shared.get(path);
        if (s == null) {
            LogFile file = new LogFile(path);
            file.setDefaultCharset(charsetOrNull(settings.defaultCharset, Charset.defaultCharset()));
            file.setMaxLineBytes(settings.maxLineKiB * 1024);
            s = new SharedFile(file);
            shared.put(path, s);
            poller.add(file);
        }
        Charset cs = charsetOrNull(charset, null);
        if (cs != null && !cs.equals(s.file.forcedCharset())) {
            s.file.setCharset(cs);
            poller.pollNow(s.file);
        }
        s.users++;
        return s.file;
    }

    /** A tab no longer shows {@code file}; it is closed when no tab shows it. */
    void release(LogFile file) {
        SharedFile s = shared.get(file.path());
        if (s != null && s.file == file && --s.users == 0) {
            shared.remove(file.path());
            poller.remove(file);
            file.close();
        }
    }

    public void openFileSet(FileSet set) {
        LogTab first = null;
        List<String> missing = new ArrayList<>();
        List<FileEntry> concreteEntries = new ArrayList<>();
        for (FileEntry e : set.getFiles()) {
            List<Path> paths = e.resolve();
            if (paths.isEmpty()) {
                missing.add(e.getPath());
            }
            for (Path p : paths) {
                FileEntry concrete = e.copy();
                concrete.setPath(p.toString());
                concreteEntries.add(concrete);
            }
        }
        if (set.isMerged()) {
            if (!concreteEntries.isEmpty()) {
                first = openMerged(FileEntry.merged(set.getName(), concreteEntries), -1);
            }
        } else {
            for (FileEntry concrete : concreteEntries) {
                LogTab t = openFile(concrete);
                if (first == null) {
                    first = t;
                }
            }
        }
        if (first != null) {
            tabs.setSelectedComponent(first);
        }
        if (!missing.isEmpty()) {
            JOptionPane.showMessageDialog(this, tr("fileSet.noMatch", String.join("\n", missing)),
                    tr("fileSet.title", set.getName()), JOptionPane.WARNING_MESSAGE);
        }
    }

    private void closeTab(LogTab t) {
        if (t != null) {
            tabs.remove(t);
            t.dispose();
        }
    }

    private void closeOthers(LogTab keep) {
        for (LogTab t : allTabs()) {
            if (t != keep) {
                closeTab(t);
            }
        }
    }

    private void openDialog() {
        JFileChooser fc = new JFileChooser(settings.lastDirectory);
        fc.setMultiSelectionEnabled(true);
        fc.setDialogTitle(tr("open.title"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File[] files = fc.getSelectedFiles();
            if (files.length > 0) {
                settings.lastDirectory = files[0].getParent();
                openPaths(java.util.Arrays.stream(files).map(File::toPath).toList());
            }
        }
    }

    public void restoreSession() {
        if (!settings.restoreSession || settings.session.isEmpty()) {
            return;
        }
        for (FileEntry e : settings.session) {
            openFile(e);
        }
        if (settings.sessionSelected >= 0 && settings.sessionSelected < tabs.getTabCount()) {
            tabs.setSelectedIndex(settings.sessionSelected);
        }
    }

    /** Copies open tabs and window geometry into the settings. */
    private void captureSession() {
        settings.session = openTabEntries(true);
        filterPane.store(settings.filter);
        findBar.store(settings.find);
        settings.filter.visible = filterVisible;
        if (filterVisible) {
            settings.filter.divider = split.getDividerLocation();
        }
        settings.sessionSelected = tabs.getSelectedIndex();
        settings.windowMaximized = (getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
        if (!settings.windowMaximized && isShowing()) {
            settings.windowX = getX();
            settings.windowY = getY();
            settings.windowWidth = getWidth();
            settings.windowHeight = getHeight();
        }
    }

    /** Saves the session now and then, so a crash does not lose it. */
    private void autosave() {
        captureSession();
        String json = SettingsStore.toJson(settings);
        if (!json.equals(lastSavedJson)) {
            saveSettings();
        }
    }

    private void exit() {
        // the find query in use goes into the history
        if (findBar.isVisible()) {
            findBar.queryBar().remember();
        }
        captureSession();
        saveSettings();
        for (LogTab t : allTabs()) {
            t.dispose();
        }
        poller.close();
        background.shutdownNow();
        dispose();
        System.exit(0);
    }

    /**
     * Entries for the open tabs.
     *
     * @param withState with find query, position, bookmarks etc. (session); else without (file sets)
     */
    List<FileEntry> openTabEntries(boolean withState) {
        List<FileEntry> l = new ArrayList<>();
        for (LogTab t : allTabs()) {
            String profile = HighlightProfile.DEFAULT_NAME.equals(t.profileName()) ? null : t.profileName();
            if (t.isMerged()) {
                if (withState) {
                    FileEntry e = t.mergeSpec().copy();
                    e.setProfile(profile);
                    e.setState(t.captureState());
                    l.add(e);
                } else { // a file set has the merged files
                    for (FileEntry src : t.mergeSpec().getMerge()) {
                        if (l.stream().noneMatch(x -> x.getPath().equals(src.getPath()))) {
                            l.add(src.copy());
                        }
                    }
                }
                continue;
            }
            Charset cs = t.file().forcedCharset();
            FileEntry e = new FileEntry(t.file().path().toString(), profile, cs == null ? null : cs.name());
            if (withState) {
                e.setState(t.captureState());
            } else {
                l.removeIf(x -> x.getPath().equals(e.getPath()));
            }
            l.add(e);
        }
        return l;
    }

    void saveSettings() {
        try {
            store.save(settings);
            lastSavedJson = SettingsStore.toJson(settings);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, tr("settings.saveFailed", store.file(), e.getMessage()),
                    "Tailor", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void restoreBounds() {
        setSize(Math.max(400, settings.windowWidth), Math.max(300, settings.windowHeight));
        if (settings.windowX >= 0 && settings.windowY >= 0
                && isOnScreen(settings.windowX, settings.windowY)) {
            setLocation(settings.windowX, settings.windowY);
        } else {
            setLocationRelativeTo(null);
        }
        if (settings.windowMaximized) {
            setExtendedState(Frame.MAXIMIZED_BOTH);
        }
    }

    private static boolean isOnScreen(int x, int y) {
        for (var gd : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            if (gd.getDefaultConfiguration().getBounds().contains(x + 50, y + 20)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ tab callbacks

    void tabUpdated(LogTab t, boolean grew) {
        int i = tabs.indexOfComponent(t);
        if (i < 0) {
            return;
        }
        if (grew && filterVisible) {
            filterPane.tabGrew(t);
        }
        updateTabTitle(i);
        if (t == current()) {
            updateStatus();
        }
    }

    void tabStatusChanged(LogTab t) {
        if (t == current()) {
            updateStatus();
            updateControls();
        }
    }

    private void updateTabTitle(int i) {
        LogTab t = tab(i);
        String name = t.title();
        boolean missing = !t.isMerged() && t.file().state() == LogFile.State.MISSING;
        String title = (t.isUnseen() ? "● " : "") + (missing ? tr("tab.missing", name) : name);
        if (!title.equals(tabs.getTitleAt(i))) {
            tabs.setTitleAt(i, title);
        }
    }

    private void selectedTabChanged() {
        LogTab t = current();
        if (filterVisible) {
            filterPane.show(t);
        }
        if (t != null) {
            t.markSeen();
            updateTabTitle(tabs.getSelectedIndex());
            SwingUtilities.invokeLater(() -> t.view().requestFocusInWindow());
            setTitle(t.longTitle() + " – Tailor");
        } else {
            setTitle("Tailor");
        }
        updateControls();
        updateStatus();
    }

    private void updateStatus() {
        LogTab t = current();
        if (t == null) {
            statusLeft.setText(tr("status.empty", keyText(KeyEvent.VK_O, MENU)));
            statusRight.setText(" ");
            return;
        }
        String msg = t.message();
        Icon icon = null;
        if (msg == null) {
            if (t.isMerged()) {
                msg = t.mergeStatus();
                icon = t.mergeStatusIcon();
            } else {
                LogFile f = t.file();
                msg = f.state() == LogFile.State.ERROR ? tr("status.error", f.error()) : f.path().toString();
            }
            long last = t.files().stream().mapToLong(LogFile::lastAppend).max().orElse(0);
            if (last > 0) {
                long ago = (System.currentTimeMillis() - last) / 1000;
                msg += "   • " + (ago < 2 ? tr("status.updatedNow")
                        : ago < 120 ? tr("status.updatedSeconds", ago) : tr("status.updatedMinutes", ago / 60));
            }
        }
        statusLeft.setIcon(icon);
        statusLeft.setText(msg);
        statusRight.setText(t.statusText() + (t.view().isFollow() ? "   ⬇ " + tr("status.following") : ""));
    }

    private void updateControls() {
        syncing = true;
        try {
            LogTab t = current();
            boolean follow = t != null && t.view().isFollow();
            followButton.setSelected(follow);
            followItem.setSelected(follow);
            filterButton.setSelected(filterVisible);
            filterItem.setSelected(filterVisible);
            wrapButton.setSelected(settings.wrap);
            wrapItem.setSelected(settings.wrap);
            lineNumbersItem.setSelected(settings.showLineNumbers);
            profileCombo.removeAllItems();
            for (HighlightProfile p : settings.profiles) {
                profileCombo.addItem(p.getName());
            }
            profileCombo.setSelectedItem(t != null ? t.profileName() : null);
            profileCombo.setEnabled(t != null);
        } finally {
            syncing = false;
        }
    }

    private void handleTabMouse(MouseEvent e) {
        int i = tabs.indexAtLocation(e.getX(), e.getY());
        if (i < 0) {
            return;
        }
        LogTab t = tab(i);
        if (e.getID() == MouseEvent.MOUSE_RELEASED && SwingUtilities.isMiddleMouseButton(e)) {
            closeTab(t);
        } else if (e.isPopupTrigger()) {
            JPopupMenu m = new JPopupMenu();
            m.add(item(tr("tab.close"), () -> closeTab(t)));
            m.add(item(tr("tab.closeOthers"), () -> closeOthers(t)));
            m.add(item(tr("tab.closeAll"), () -> closeOthers(null)));
            m.addSeparator();
            JMenuItem merge = item(tr("tab.merge"), MERGE_TABS, () -> mergeTabs(t));
            merge.setEnabled(fileTabs().size() >= 2);
            if (!merge.isEnabled()) {
                merge.setToolTipText(tr("merge.needTwo"));
            }
            m.add(merge);
            if (t.isMerged()) {
                m.add(item(tr("tab.editMerge"), () -> editMerge(t)));
                m.add(item(tr("tab.saveMergeAsFileSet"), () -> saveFileSet(t.mergeSpec().getName(),
                        t.mergeSpec().getMerge().stream().map(FileEntry::copy).toList(), true)));
                m.addSeparator();
                m.add(item(tr("action.reload"), t::reload));
                m.show(tabs, e.getX(), e.getY());
                return;
            }
            m.addSeparator();
            m.add(item(tr("tab.copyPath"), () -> copyToClipboard(t.file().path().toString())));
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                m.add(item(tr("tab.openFolder"), () -> {
                    try {
                        Desktop.getDesktop().open(t.file().path().getParent().toFile());
                    } catch (IOException | RuntimeException ex) {
                        JOptionPane.showMessageDialog(this, ex.getMessage(), "Tailor", JOptionPane.ERROR_MESSAGE);
                    }
                }));
            }
            m.add(item(tr("action.reload"), t::reload));
            m.show(tabs, e.getX(), e.getY());
        }
    }

    // ------------------------------------------------------------------ settings

    void zoom(int delta) {
        int size = delta == 0 ? 13 : settings.fontSize + delta;
        settings.fontSize = Math.max(6, Math.min(72, size));
        applySettings();
    }

    /** Re-applies all settings to the open tabs, e.g. after the settings dialog. */
    void applySettings() {
        settings.normalize();
        applyTabs();
        poller.setInterval(settings.pollIntervalMs);
        viewConfig = ViewConfig.from(settings);
        highlighters.clear();
        for (SharedFile f : shared.values()) {
            f.file.setMaxLineBytes(settings.maxLineKiB * 1024);
            f.file.setDefaultCharset(charsetOrNull(settings.defaultCharset, Charset.defaultCharset()));
        }
        for (LogTab t : allTabs()) {
            String profile = settings.findProfile(t.profileName()).map(HighlightProfile::getName)
                    .orElse(HighlightProfile.DEFAULT_NAME);
            t.setProfile(profile, highlighter(profile));
            t.setConfig(viewConfig);
            tabs.setToolTipTextAt(tabs.indexOfComponent(t), t.tooltip()); // merged tabs: colors of the theme
        }
        updateControls();
        updateStatus();
    }

    void applyTheme() {
        Themes.apply(settings.theme);
        if (split.getParent() == null) {
            SwingUtilities.updateComponentTreeUI(split); // out of the window with the filter pane
        }
        filterPane.updateUIOutOfSight(allTabs());
        applySettings();
    }

    // ------------------------------------------------------------------ find bar

    private void showFind(String initial) {
        findBar.activate(initial);
        mainArea.revalidate();
        findPatternChanged();
    }

    /** Next or previous match of the find query in the selected tab. */
    void findNext(boolean forward) {
        LogTab t = current();
        QueryBar qb = findBar.queryBar();
        Query q = qb.query();
        if (q == null) {
            if (!findBar.isVisible()) {
                showFind(null);
            }
            return;
        }
        if (t != null) {
            qb.remember();
            t.find(q, qb.text(), forward, qb::setFound);
        }
    }

    void closeFind() {
        findBar.queryBar().remember();
        findBar.setVisible(false);
        mainArea.revalidate();
        findPatternChanged();
        for (LogTab t : allTabs()) {
            t.clearSearch();
        }
        withTab(t -> t.view().requestFocusInWindow());
    }

    /** The find query or its options changed: mark matches in every tab. */
    void findPatternChanged() {
        java.util.regex.Pattern p = findBar.highlightPattern();
        for (LogTab t : allTabs()) {
            t.view().setSearchPattern(p);
        }
    }

    // ------------------------------------------------------------------ filter pane

    /** Shows or hides the filter pane below the tabs; its query stays the same for all tabs. */
    void setFilterVisible(boolean visible) {
        if (visible == filterVisible) {
            return;
        }
        filterVisible = visible;
        java.awt.Container c = getContentPane();
        if (visible) {
            c.remove(mainArea);
            split.setTopComponent(mainArea);
            split.setBottomComponent(filterPane);
            c.add(split, BorderLayout.CENTER);
            filterPane.show(current());
            int divider = settings.filter.divider;
            c.revalidate();
            SwingUtilities.invokeLater(() -> {
                if (divider > 80 && divider < split.getHeight() - 60) {
                    split.setDividerLocation(divider);
                } else {
                    split.setDividerLocation(0.65);
                }
            });
        } else {
            settings.filter.divider = split.getDividerLocation();
            filterPane.show(null);
            c.remove(split);
            split.setTopComponent(null);
            split.setBottomComponent(null);
            c.add(mainArea, BorderLayout.CENTER);
            c.revalidate();
            withTab(t -> t.view().requestFocusInWindow());
        }
        c.repaint();
        updateControls();
    }

    /** Opens the filter pane and focuses its query; hides it if the query already has the focus. */
    private void toggleFilter() {
        java.awt.Component focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (!filterVisible) {
            setFilterVisible(true);
            filterPane.focusQuery();
        } else if (filterPane.hasFocus(focus)) {
            setFilterVisible(false);
        } else {
            filterPane.focusQuery();
        }
    }

    private void applyTabs() {
        tabs.setTabPlacement(switch (settings.tabPlacement) {
            case "Bottom" -> JTabbedPane.BOTTOM;
            case "Left" -> JTabbedPane.LEFT;
            case "Right" -> JTabbedPane.RIGHT;
            default -> JTabbedPane.TOP;
        });
        tabs.setSideWidth(settings.sideTabWidth);
        tabs.setTitles(FileTabs.titleFont(settings.tabFontFamily, settings.tabFontSize), settings.tabHeight);
    }

    private void setWrap(boolean wrap) {
        settings.wrap = wrap;
        viewConfig = viewConfig.withWrap(wrap);
        for (LogTab t : allTabs()) {
            t.setConfig(viewConfig);
        }
        updateControls();
    }

    private void setLineNumbers(boolean on) {
        settings.showLineNumbers = on;
        viewConfig = viewConfig.withLineNumbers(on);
        for (LogTab t : allTabs()) {
            t.setConfig(viewConfig);
        }
        updateControls();
    }

    private void setFollow(boolean follow) {
        withTab(t -> {
            t.view().setFollow(follow);
            if (follow) {
                t.view().goToEnd();
            }
        });
        updateControls();
    }

    private void editHighlights(HighlightRule newRule) {
        LogTab t = current();
        String profile = t != null ? t.profileName() : HighlightProfile.DEFAULT_NAME;
        HighlightEditor.show(this, settings, profile, newRule, sampleLines(t), () -> {
            highlighters.clear();
            applySettings();
            saveSettings();
        });
    }

    private static List<String> sampleLines(LogTab t) {
        List<String> lines = new ArrayList<>();
        if (t != null) {
            LineSource src = t.view().source();
            long start = Math.max(0, t.view().topLine());
            for (long l = start; l < Math.min(src.lineCount(), start + 30); l++) {
                lines.add(src.line(l));
            }
        }
        return lines;
    }

    // ------------------------------------------------------------------ menus

    private JMenuBar createMenuBar() {
        JMenuBar mb = new JMenuBar();

        JMenu file = new JMenu(tr("menu.file"));
        file.setMnemonic('F');
        file.add(item(tr("action.open"), KeyStroke.getKeyStroke(KeyEvent.VK_O, MENU), this::openDialog));
        JMenu recent = new JMenu(tr("menu.openRecent"));
        onShow(recent, () -> {
            recent.removeAll();
            for (String p : settings.recentFiles) {
                recent.add(item(p, () -> openPaths(List.of(Path.of(p)))));
            }
            if (settings.recentFiles.isEmpty()) {
                JMenuItem none = new JMenuItem(tr("menu.none"));
                none.setEnabled(false);
                recent.add(none);
            } else {
                recent.addSeparator();
                recent.add(item(tr("menu.clearList"), () -> settings.recentFiles.clear()));
            }
        });
        file.add(recent);
        file.addSeparator();
        file.add(item(tr("menu.mergeTabs"), MERGE_TABS, () -> mergeTabs(current())));
        file.addSeparator();
        file.add(item(tr("action.reload"), KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), () -> withTab(LogTab::reload)));
        file.add(item(tr("menu.closeTab"), KeyStroke.getKeyStroke(KeyEvent.VK_W, MENU), () -> closeTab(current())));
        file.add(item(tr("menu.closeAllTabs"), KeyStroke.getKeyStroke(KeyEvent.VK_W, MENU | InputEvent.SHIFT_DOWN_MASK),
                () -> closeOthers(null)));
        file.addSeparator();
        file.add(item(tr("menu.exportSettings"), this::exportSettings));
        file.add(item(tr("menu.importSettings"), this::importSettings));
        file.addSeparator();
        file.add(item(tr("menu.exit"), KeyStroke.getKeyStroke(KeyEvent.VK_Q, MENU), this::exit));
        mb.add(file);

        JMenu edit = new JMenu(tr("menu.edit"));
        edit.setMnemonic('E');
        edit.add(item(tr("action.copy"), COPY, () -> copy(focusedView(), false)));
        edit.add(item(tr("menu.copyLines"), COPY_LINES, () -> copy(focusedView(), true)));
        edit.add(item(tr("menu.selectAll"), SELECT_ALL, () -> {
            LogView v = focusedView();
            if (v != null) {
                v.selectAll();
            }
        }));
        edit.addSeparator();
        edit.add(item(tr("action.find"), FIND, () -> find(focusedView())));
        edit.add(item(tr("menu.findNext"), KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), () -> findNext(true)));
        edit.add(item(tr("menu.findPrevious"), KeyStroke.getKeyStroke(KeyEvent.VK_F3, InputEvent.SHIFT_DOWN_MASK),
                () -> findNext(false)));
        edit.addSeparator();
        edit.add(item(tr("menu.settings"), KeyStroke.getKeyStroke(KeyEvent.VK_COMMA, MENU),
                () -> SettingsDialog.show(this, settings)));
        mb.add(edit);

        JMenu view = new JMenu(tr("menu.view"));
        view.setMnemonic('V');
        followItem.setAction(action(tr("menu.followTail"), KeyStroke.getKeyStroke(KeyEvent.VK_T, MENU),
                () -> setFollow(followItem.isSelected())));
        view.add(followItem);
        wrapItem.setAction(action(tr("menu.wordWrap"), KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.ALT_DOWN_MASK),
                () -> setWrap(wrapItem.isSelected())));
        view.add(wrapItem);
        lineNumbersItem.setAction(action(tr("menu.lineNumbers"), KeyStroke.getKeyStroke(KeyEvent.VK_L,
                MENU | InputEvent.SHIFT_DOWN_MASK), () -> setLineNumbers(lineNumbersItem.isSelected())));
        view.add(lineNumbersItem);
        filterItem.setAction(action(tr("menu.filterPane"), KeyStroke.getKeyStroke(KeyEvent.VK_F,
                MENU | InputEvent.SHIFT_DOWN_MASK), this::toggleFilter));
        view.add(filterItem);
        view.addSeparator();
        view.add(item(tr("menu.zoomIn"), KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, MENU), () -> zoom(1)));
        view.add(item(tr("menu.zoomOut"), KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, MENU), () -> zoom(-1)));
        view.add(item(tr("menu.resetZoom"), KeyStroke.getKeyStroke(KeyEvent.VK_0, MENU), () -> zoom(0)));
        view.addSeparator();
        JMenu encoding = new JMenu(tr("menu.encoding"));
        onShow(encoding, () -> buildEncodingMenu(encoding));
        view.add(encoding);
        JMenu theme = new JMenu(tr("menu.theme"));
        onShow(theme, () -> {
            theme.removeAll();
            ButtonGroup g = new ButtonGroup();
            for (String name : Settings.THEMES) {
                JRadioButtonMenuItem it = new JRadioButtonMenuItem(Themes.displayName(name), name.equals(settings.theme));
                it.addActionListener(e -> {
                    settings.theme = name;
                    applyTheme();
                });
                g.add(it);
                theme.add(it);
            }
        });
        view.add(theme);
        mb.add(view);

        JMenu nav = new JMenu(tr("menu.navigate"));
        nav.setMnemonic('N');
        nav.add(item(tr("menu.goToLine"), KeyStroke.getKeyStroke(KeyEvent.VK_G, MENU), this::goToLineDialog));
        nav.add(item(tr("menu.goToStart"), KeyStroke.getKeyStroke(KeyEvent.VK_HOME, MENU),
                () -> withTab(t -> t.view().goToStart())));
        nav.add(item(tr("menu.goToEnd"), KeyStroke.getKeyStroke(KeyEvent.VK_END, MENU),
                () -> withTab(t -> t.view().goToEnd())));
        nav.addSeparator();
        nav.add(item(tr("menu.nextHighlighted"), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK),
                () -> withTab(t -> t.nextHighlighted(true))));
        nav.add(item(tr("menu.previousHighlighted"), KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK),
                () -> withTab(t -> t.nextHighlighted(false))));
        nav.addSeparator();
        nav.add(item(tr("menu.toggleBookmark"), TOGGLE_BOOKMARK, () -> withTab(t -> t.view().toggleBookmark())));
        nav.add(item(tr("menu.nextBookmark"), KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0),
                () -> withTab(t -> t.view().nextBookmark(true))));
        nav.add(item(tr("menu.previousBookmark"), KeyStroke.getKeyStroke(KeyEvent.VK_F2, InputEvent.SHIFT_DOWN_MASK),
                () -> withTab(t -> t.view().nextBookmark(false))));
        nav.add(item(tr("menu.clearBookmarks"), () -> withTab(t -> {
            t.view().bookmarks().clear();
            t.view().repaint();
        })));
        nav.addSeparator();
        nav.add(item(tr("menu.nextTab"), KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, MENU), () -> cycleTab(1)));
        nav.add(item(tr("menu.previousTab"), KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, MENU), () -> cycleTab(-1)));
        mb.add(nav);

        JMenu hl = new JMenu(tr("menu.highlighting"));
        hl.setMnemonic('H');
        onShow(hl, () -> {
            hl.removeAll();
            hl.add(item(tr("menu.editRules"), KeyStroke.getKeyStroke(KeyEvent.VK_H,
                    MENU | InputEvent.SHIFT_DOWN_MASK), () -> editHighlights(null)));
            hl.add(item(tr("menu.ruleFromSelection"), () -> ruleFromSelection(focusedView())));
            hl.addSeparator();
            JMenuItem label = new JMenuItem(tr("menu.profileForTab"));
            label.setEnabled(false);
            hl.add(label);
            ButtonGroup g = new ButtonGroup();
            LogTab t = current();
            for (HighlightProfile p : settings.profiles) {
                JRadioButtonMenuItem it = new JRadioButtonMenuItem(HighlightProfile.displayName(p.getName()),
                        t != null && p.getName().equals(t.profileName()));
                it.setEnabled(t != null);
                it.addActionListener(e -> setTabProfile(p.getName()));
                g.add(it);
                hl.add(it);
            }
        });
        mb.add(hl);

        filtersMenu.setMnemonic('I');
        onShow(filtersMenu, this::buildFiltersMenu);
        mb.add(filtersMenu);

        JMenu sets = new JMenu(tr("action.fileSets"));
        sets.setMnemonic('S');
        onShow(sets, () -> {
            sets.removeAll();
            for (FileSet s : settings.fileSets) {
                sets.add(item(s.getName() + "  (" + s.getFiles().size() + ")", () -> openFileSet(s)));
            }
            if (settings.fileSets.isEmpty()) {
                JMenuItem none = new JMenuItem(tr("menu.noFileSets"));
                none.setEnabled(false);
                sets.add(none);
            }
            sets.addSeparator();
            sets.add(item(tr("action.saveTabsAsFileSet"), this::saveTabsAsFileSet));
            sets.add(item(tr("action.manageFileSets"), () -> FileSetDialog.show(this, settings)));
        });
        mb.add(sets);

        JMenu help = new JMenu(tr("menu.help"));
        help.add(item(tr("menu.shortcuts"), this::showShortcuts));
        help.add(item(tr("menu.about"), () -> JOptionPane.showMessageDialog(this,
                tr("about.text", Tailor.version(), System.getProperty("java.version"), store.file()),
                tr("about.title"), JOptionPane.INFORMATION_MESSAGE)));
        mb.add(help);
        return mb;
    }

    private JToolBar createToolBar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        JButton open = new JButton(tr("action.open"), Icons.open());
        open.addActionListener(e -> openDialog());
        tb.add(open);
        JButton setsButton = new JButton(tr("action.fileSets") + " ▾", Icons.fileSets());
        setsButton.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            for (FileSet s : settings.fileSets) {
                m.add(item(s.getName(), () -> openFileSet(s)));
            }
            if (!settings.fileSets.isEmpty()) {
                m.addSeparator();
            }
            m.add(item(tr("action.saveTabsAsFileSet"), this::saveTabsAsFileSet));
            m.add(item(tr("action.manageFileSets"), () -> FileSetDialog.show(this, settings)));
            m.show(setsButton, 0, setsButton.getHeight());
        });
        tb.add(setsButton);
        tb.addSeparator();
        followButton.setToolTipText(tr("toolbar.follow.tip", keyText(KeyEvent.VK_T, MENU)));
        followButton.addActionListener(e -> {
            if (!syncing) {
                setFollow(followButton.isSelected());
            }
        });
        tb.add(followButton);
        wrapButton.setToolTipText(tr("toolbar.wrap.tip", keyText(KeyEvent.VK_Z, InputEvent.ALT_DOWN_MASK)));
        wrapButton.addActionListener(e -> {
            if (!syncing) {
                setWrap(wrapButton.isSelected());
            }
        });
        tb.add(wrapButton);
        tb.addSeparator();
        JButton find = new JButton(tr("action.find"), Icons.find());
        find.addActionListener(e -> showFind(null));
        tb.add(find);
        filterButton.setToolTipText(tr("toolbar.filter.tip",
                keyText(KeyEvent.VK_F, MENU | InputEvent.SHIFT_DOWN_MASK)));
        filterButton.addActionListener(e -> {
            if (!syncing) {
                setFilterVisible(filterButton.isSelected());
                if (filterVisible) {
                    filterPane.focusQuery();
                }
            }
        });
        tb.add(filterButton);
        tb.addSeparator();
        tb.add(new JLabel(tr("toolbar.highlighting") + " "));
        profileCombo.setRenderer(new NameRenderer(v -> HighlightProfile.displayName((String) v)));
        profileCombo.setMaximumSize(new java.awt.Dimension(200, profileCombo.getPreferredSize().height + 4));
        profileCombo.addActionListener(e -> {
            if (!syncing && profileCombo.getSelectedItem() instanceof String name) {
                setTabProfile(name);
            }
        });
        tb.add(profileCombo);
        JButton rules = new JButton(tr("toolbar.rules"), Icons.rules());
        rules.setToolTipText(tr("toolbar.rules.tip"));
        rules.addActionListener(e -> editHighlights(null));
        tb.add(rules);
        return tb;
    }

    private void buildEncodingMenu(JMenu menu) {
        menu.removeAll();
        LogTab t = current();
        boolean single = t != null && !t.isMerged();
        Charset forced = single ? t.file().forcedCharset() : null;
        ButtonGroup g = new ButtonGroup();
        JRadioButtonMenuItem auto = new JRadioButtonMenuItem(tr("encoding.auto"), forced == null);
        auto.addActionListener(e -> withTab(x -> x.setCharset(null)));
        g.add(auto);
        menu.add(auto);
        menu.addSeparator();
        for (String name : COMMON_CHARSETS) {
            Charset cs = charsetOrNull(name, null);
            if (cs == null) {
                continue;
            }
            JRadioButtonMenuItem it = new JRadioButtonMenuItem(cs.name(), cs.equals(forced));
            it.addActionListener(e -> withTab(x -> x.setCharset(cs)));
            g.add(it);
            menu.add(it);
        }
        menu.addSeparator();
        menu.add(item(tr("encoding.other"), () -> {
            String[] all = Charset.availableCharsets().keySet().toArray(new String[0]);
            Object sel = JOptionPane.showInputDialog(this, tr("encoding.charset"), tr("menu.encoding"), JOptionPane.PLAIN_MESSAGE, null,
                    all, forced != null ? forced.name() : "UTF-8");
            if (sel != null) {
                withTab(x -> x.setCharset(Charset.forName(sel.toString())));
            }
        }));
        for (var c : menu.getMenuComponents()) {
            c.setEnabled(single);
        }
    }

    private void setTabProfile(String name) {
        withTab(t -> t.setProfile(name, highlighter(name)));
        updateControls();
    }

    private void cycleTab(int delta) {
        int n = tabs.getTabCount();
        if (n > 1) {
            tabs.setSelectedIndex((tabs.getSelectedIndex() + delta + n) % n);
        }
    }

    /** The log view with keyboard focus (main or filter pane), else the current tab's main view. */
    private LogView focusedView() {
        if (java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof LogView v) {
            return v;
        }
        LogTab t = current();
        return t == null ? null : t.view();
    }

    /**
     * The menu for a right click into a log view, for its selection or else its current line:
     * copying, finding, a rule for it and, in a tab's own view, a bookmark on it.
     */
    JPopupMenu contextMenu(LogView v) {
        if (v.lineCount() == 0) {
            return null;
        }
        boolean selection = v.hasSelection();
        boolean line = selection || v.caretLine() >= 0 && v.caretLine() < v.lineCount();
        JPopupMenu m = new JPopupMenu();
        JMenuItem copy = item(tr(selection ? "action.copy" : "menu.copyLine"), COPY, () -> copy(v, false));
        copy.setEnabled(line);
        m.add(copy);
        if (selection) {
            m.add(item(tr("menu.copyLines"), COPY_LINES, () -> copy(v, true)));
        }
        m.add(item(tr("menu.selectAll"), SELECT_ALL, v::selectAll));
        m.addSeparator();
        m.add(item(tr("action.find"), FIND, () -> find(v)));
        JMenuItem filter = item(tr("menu.filterSelection"), () -> filterBySelection(v));
        filter.setEnabled(oneLineSelection(v) != null);
        m.add(filter);
        m.add(item(tr("menu.ruleFromSelection"), () -> ruleFromSelection(v)));
        LogTab owner = tabOf(v);
        long at = selection ? v.selectionStart().line() : v.caretLine();
        Path origin = owner != null ? owner.originPath(v, at) : null;
        if (origin != null) {
            m.addSeparator();
            long originLine = v.source().originLine(at);
            m.add(item(tr("menu.showInFile", origin.getFileName()), () -> showInFile(origin, originLine)));
        }
        if (v.isBookmarksEnabled()) {
            m.addSeparator();
            m.add(item(tr("menu.toggleBookmark"), TOGGLE_BOOKMARK, v::toggleBookmark));
        }
        return m;
    }

    /** Copies the selection of {@code v} or its whole lines, without a selection the current line. */
    private void copy(LogView v, boolean wholeLines) {
        if (v == null) {
            return;
        }
        try {
            String text = wholeLines ? v.selectedLines() : v.selectedText();
            if (text != null) {
                copyToClipboard(text);
            }
        } catch (IllegalStateException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), tr("action.copy"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Opens the find bar, with the selection of {@code v} to find if it is on one line. */
    private void find(LogView v) {
        showFind(oneLineSelection(v));
    }

    /** Shows the lines with the selection of {@code v} in the filter pane, if it is on one line. */
    private void filterBySelection(LogView v) {
        String sel = oneLineSelection(v);
        if (sel != null && !sel.isEmpty() && sel.indexOf('\n') < 0 && sel.indexOf('\r') < 0) {
            setFilterVisible(true);
            filterPane.filterFor(sel);
        }
    }

    /**
     * Fills the Filters menu: the saved filters, the first nine with Alt+1 … Alt+9, the one in use
     * marked, then saving the filter in use and the dialog for all of them. Built again whenever
     * they change, so that the shortcuts always use the filters as they are.
     */
    private void buildFiltersMenu() {
        JMenu menu = filtersMenu;
        menu.removeAll();
        SavedFilters saved = filterPane.savedFilters();
        List<SavedFilter> list = settings.savedFilters;
        int current = filterVisible ? saved.current() : -1;
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < Math.min(list.size(), MAX_FILTERS_IN_MENU); i++) {
            int index = i;
            SavedFilter f = list.get(i);
            KeyStroke ks = i < 9 ? KeyStroke.getKeyStroke(KeyEvent.VK_1 + i, InputEvent.ALT_DOWN_MASK) : null;
            JRadioButtonMenuItem it = new JRadioButtonMenuItem();
            it.putClientProperty("html.disable", Boolean.TRUE); // a name or query is text, never markup
            it.setAction(action(SavedFilters.abbreviate(f.label()), ks, () -> saved.use(index)));
            it.setSelected(i == current);
            it.setToolTipText(f.name() != null ? SavedFilters.abbreviate(f.query().text()) + "  ·  "
                    + QueryBar.describe(f.query()) : QueryBar.describe(f.query()));
            g.add(it);
            menu.add(it);
        }
        if (list.size() > MAX_FILTERS_IN_MENU) {
            menu.add(item(tr("menu.moreFilters", list.size() - MAX_FILTERS_IN_MENU), this::manageFilters));
        }
        if (list.isEmpty()) {
            JMenuItem none = new JMenuItem(tr("menu.noSavedFilters"));
            none.setEnabled(false);
            menu.add(none);
        }
        menu.addSeparator();
        menu.add(new JMenuItem(saved.saveAction));
        menu.add(item(tr("menu.manageFilters"), this::manageFilters));
    }

    /** Opens the dialog to name, edit, order and delete the saved filters. */
    private void manageFilters() {
        SavedFiltersDialog.show(this, filterPane.savedFilters(), settings.savedFilters);
    }

    /** The selected text of {@code v} if it is on one line, else null. */
    private static String oneLineSelection(LogView v) {
        LogView.Pos s = v == null ? null : v.selectionStart();
        return s != null && s.line() == v.selectionEnd().line() ? v.selectedText() : null;
    }

    private static void copyToClipboard(String s) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
    }

    private void goToLineDialog() {
        LogTab t = current();
        if (t == null) {
            return;
        }
        long n = t.view().lineCount();
        String s = JOptionPane.showInputDialog(this, tr("goto.prompt", Format.count(n)), tr("goto.title"),
                JOptionPane.PLAIN_MESSAGE);
        if (s == null || s.isBlank()) {
            return;
        }
        try {
            long line = Long.parseLong(s.replaceAll("[\\s\\p{Z},._'’]", "")); // digit grouping of any language
            t.view().goToLine(line - 1, true);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, tr("goto.invalid", s), tr("goto.title"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Opens the rule editor with a new rule for the selection of {@code v} if it is on one line. */
    private void ruleFromSelection(LogView v) {
        String sel = oneLineSelection(v);
        HighlightRule r = new HighlightRule();
        if (sel != null && sel.indexOf('\n') < 0 && sel.indexOf('\r') < 0) {
            r.setPattern(sel);
            r.setName(sel.length() > 30 ? sel.substring(0, 30) + "…" : sel);
            r.setRegex(false);
            r.setCaseSensitive(true);
        }
        r.setBackground(new java.awt.Color(0xC8E6FF));
        editHighlights(r);
    }

    private void saveTabsAsFileSet() {
        List<LogTab> open = allTabs();
        if (open.isEmpty()) {
            JOptionPane.showMessageDialog(this, tr("fileSet.noOpenFiles"), tr("action.fileSets"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        saveFileSet(null, openTabEntries(false), false);
    }

    /**
     * Asks for a name, suggesting {@code suggested}, and saves a file set of {@code entries}, opened
     * as one merged tab if {@code merged}.
     */
    private void saveFileSet(String suggested, List<FileEntry> entries, boolean merged) {
        String name = (String) JOptionPane.showInputDialog(this, tr("fileSet.newName", entries.size()),
                tr("fileSet.save"), JOptionPane.PLAIN_MESSAGE, null, null, suggested);
        if (name == null || name.isBlank()) {
            return;
        }
        name = name.trim();
        FileSet set = new FileSet(name, entries);
        set.setMerged(merged);
        String n = name;
        int existing = -1;
        for (int i = 0; i < settings.fileSets.size(); i++) {
            if (settings.fileSets.get(i).getName().equals(n)) {
                existing = i;
            }
        }
        if (existing >= 0) {
            int ok = JOptionPane.showConfirmDialog(this, tr("fileSet.replace", name), tr("fileSet.save"),
                    JOptionPane.OK_CANCEL_OPTION);
            if (ok != JOptionPane.OK_OPTION) {
                return;
            }
            settings.fileSets.set(existing, set);
        } else {
            settings.fileSets.add(set);
        }
        saveSettings();
    }

    // ------------------------------------------------------------------ merged tabs

    /** The tabs showing a single file. */
    private List<LogTab> fileTabs() {
        return allTabs().stream().filter(t -> !t.isMerged()).toList();
    }

    /** The tab {@code v} belongs to, as its main view or its filter results. */
    private LogTab tabOf(LogView v) {
        for (LogTab t : allTabs()) {
            if (t.view() == v || t.results().view() == v) {
                return t;
            }
        }
        return null;
    }

    /**
     * Asks which open files to merge, with those of {@code from} checked, and opens a merged tab
     * of them.
     */
    private void mergeTabs(LogTab from) {
        List<LogTab> open = fileTabs();
        if (open.size() < 2) {
            JOptionPane.showMessageDialog(this, tr("merge.needTwo"), tr("merge.title"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<MergeDialog.Candidate> candidates = new ArrayList<>();
        for (LogTab t : open) {
            boolean checked = from != null && from.files().contains(t.file());
            candidates.add(new MergeDialog.Candidate(t.file(), checked, null, 0));
        }
        FileEntry spec = MergeDialog.show(this, tr("merge.title"), candidates, null);
        if (spec != null) {
            tabs.setSelectedComponent(openMerged(spec, -1));
        }
    }

    /** Lets the user change which files {@code t} merges, their order, time formats and shifts. */
    private void editMerge(LogTab t) {
        List<MergeDialog.Candidate> candidates = new ArrayList<>();
        List<FileEntry> spec = t.mergeSpec().getMerge();
        for (int i = 0; i < t.files().size(); i++) {
            FileEntry e = spec.get(i);
            candidates.add(new MergeDialog.Candidate(t.files().get(i), true, e.getTimeFormat(), e.getTimeShift()));
        }
        for (LogTab o : fileTabs()) {
            if (!t.files().contains(o.file())) {
                candidates.add(new MergeDialog.Candidate(o.file(), false, null, 0));
            }
        }
        FileEntry edited = MergeDialog.show(this, tr("merge.editTitle"), candidates, t.mergeSpec().getName());
        if (edited == null) {
            return;
        }
        edited.setProfile(HighlightProfile.DEFAULT_NAME.equals(t.profileName()) ? null : t.profileName());
        TabState state = new TabState();
        state.follow = t.view().isFollow();
        edited.setState(state);
        int index = tabs.indexOfComponent(t);
        boolean selected = t == current();
        LogTab n = openMerged(edited, index); // before closing t, so that its files stay open
        closeTab(t);
        if (selected) {
            tabs.setSelectedComponent(n);
        }
    }

    /** Shows line {@code line} of {@code path} in its own tab, opening one if needed. */
    private void showInFile(Path path, long line) {
        LogTab target = null;
        for (LogTab t : fileTabs()) {
            if (t.file().path().equals(path)) {
                target = t;
            }
        }
        if (target == null) {
            target = openFile(new FileEntry(path.toString()));
        }
        tabs.setSelectedComponent(target);
        target.showLine(line);
        LogTab t = target;
        SwingUtilities.invokeLater(() -> t.view().requestFocusInWindow());
    }

    private void showShortcuts() {
        JOptionPane.showMessageDialog(this, shortcutTable(tr("shortcuts.text")), tr("menu.shortcuts"),
                JOptionPane.PLAIN_MESSAGE);
    }

    /**
     * The shortcut text as a table: lines without indent are headings, indented lines are keys
     * and what they do, separated by a tab. A table lines up in any script, even where letters
     * do not have a fixed width.
     */
    static JPanel shortcutTable(String text) {
        JPanel p = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.anchor = java.awt.GridBagConstraints.LINE_START;
        c.gridy = 0;
        for (String line : text.split("\n")) {
            if (line.isBlank()) {
                c.gridy++;
                continue;
            }
            if (!line.startsWith(" ")) {
                JLabel heading = new JLabel(line);
                heading.setFont(heading.getFont().deriveFont(Font.BOLD));
                c.gridx = 0;
                c.gridwidth = 2;
                c.insets = new java.awt.Insets(c.gridy == 0 ? 0 : 10, 0, 3, 0);
                p.add(heading, c);
            } else {
                String[] cols = line.trim().split("\t", 2);
                c.gridwidth = 1;
                c.insets = new java.awt.Insets(1, 12, 1, 16);
                c.gridx = 0;
                p.add(new JLabel(cols[0]), c);
                c.gridx = 1;
                c.insets = new java.awt.Insets(1, 0, 1, 0);
                p.add(new JLabel(cols.length > 1 ? cols[1] : ""), c);
            }
            c.gridy++;
        }
        return p;
    }

    // ------------------------------------------------------------------ helpers

    static Charset charsetOrNull(String name, Charset fallback) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        try {
            return Charset.forName(name.trim());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static String keyText(int key, int modifiers) {
        String mods = InputEvent.getModifiersExText(modifiers);
        if (key == 0) {
            return mods.isEmpty() ? "" : mods + "+";
        }
        return (mods.isEmpty() ? "" : mods + "+") + KeyEvent.getKeyText(key);
    }

    private static Action action(String name, KeyStroke ks, Runnable r) {
        Action a = new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        };
        if (ks != null) {
            a.putValue(Action.ACCELERATOR_KEY, ks);
        }
        return a;
    }

    private static JMenuItem item(String name, KeyStroke ks, Runnable r) {
        return new JMenuItem(action(name, ks, r));
    }

    private static JMenuItem item(String name, Runnable r) {
        return item(name, null, r);
    }

    private static void onShow(JMenu menu, Runnable r) {
        // build once now so accelerators of dynamic menus work before the menu is first opened
        r.run();
        menu.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                r.run();
            }

            @Override
            public void menuDeselected(MenuEvent e) {
            }

            @Override
            public void menuCanceled(MenuEvent e) {
            }
        });
    }

    /** Opens files dropped onto the window. */
    final class FileDropHandler extends TransferHandler {
        /** Linux file managers offer only a URI list. */
        private final DataFlavor uriList = uriListFlavor();

        private static DataFlavor uriListFlavor() {
            try {
                return new DataFlavor("text/uri-list;class=java.lang.String");
            } catch (ClassNotFoundException e) {
                return null;
            }
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                    || uriList != null && support.isDataFlavorSupported(uriList);
        }

        @Override
        public boolean importData(TransferSupport support) {
            try {
                List<Path> paths = new ArrayList<>();
                if (support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) support.getTransferable()
                            .getTransferData(DataFlavor.javaFileListFlavor);
                    files.forEach(f -> paths.add(f.toPath()));
                } else {
                    String data = (String) support.getTransferable().getTransferData(uriList);
                    for (String line : data.split("\\R")) {
                        line = line.trim();
                        if (line.startsWith("file:")) {
                            paths.add(Path.of(java.net.URI.create(line)));
                        }
                    }
                }
                List<Path> files = paths.stream().filter(Files::isRegularFile).toList();
                SwingUtilities.invokeLater(() -> openPaths(files));
                return !files.isEmpty();
            } catch (Exception e) {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------ import / export

    private void exportSettings() {
        JFileChooser fc = new JFileChooser(settings.lastDirectory);
        fc.setDialogTitle(tr("export.title"));
        fc.setSelectedFile(new File(fc.getCurrentDirectory(), "tailor-settings.json"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = fc.getSelectedFile().toPath();
        if (Files.exists(target) && JOptionPane.showConfirmDialog(this, tr("export.overwrite", target), tr("export.short"),
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }
        captureSession();
        try {
            new SettingsStore(target).save(settings);
            JOptionPane.showMessageDialog(this, tr("export.done", target), tr("export.short"),
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, tr("export.failed", target, e.getMessage()), tr("export.short"),
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void importSettings() {
        JFileChooser fc = new JFileChooser(settings.lastDirectory);
        fc.setDialogTitle(tr("import.title"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path source = fc.getSelectedFile().toPath();
        Settings in;
        try {
            in = SettingsStore.read(source);
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(this, tr("import.failed", source, e.getMessage()), tr("import.short"),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        javax.swing.JCheckBox profiles = new javax.swing.JCheckBox(tr("import.profiles", in.profiles.size()), true);
        javax.swing.JCheckBox sets = new javax.swing.JCheckBox(tr("import.fileSets", in.fileSets.size()), true);
        javax.swing.JCheckBox filters = new javax.swing.JCheckBox(tr("import.savedFilters", in.savedFilters.size()),
                true);
        javax.swing.JCheckBox general = new javax.swing.JCheckBox(tr("import.general"), false);
        javax.swing.JCheckBox history = new javax.swing.JCheckBox(tr("import.history"), false);
        Object[] message = {tr("import.from", source.getFileName()), profiles, sets, filters, general, history};
        if (JOptionPane.showConfirmDialog(this, message, tr("import.title"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        SettingsStore.merge(in, settings, profiles.isSelected(), sets.isSelected(), filters.isSelected(),
                general.isSelected(), history.isSelected());
        filterPane.savedFilters().changed();
        if (general.isSelected()) {
            applyTheme();
        } else {
            applySettings();
        }
        saveSettings();
    }
}
