package de.pkmd.tailor.settings;

import de.pkmd.tailor.Messages;
import de.pkmd.tailor.highlight.HighlightProfile;
import de.pkmd.tailor.highlight.Query;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** All persistent preferences. Plain fields, serialized as JSON by {@link SettingsStore}. */
public final class Settings {

    public static final int MAX_RECENT = 15;
    /** Most queries kept in the find history. */
    public static final int MAX_QUERY_HISTORY = 100;
    /** Upper limit of {@link #maxLineKiB}: 1 GiB. */
    public static final int MAX_LINE_KIB = 1024 * 1024;
    public static final int MAX_DARK_BACKGROUND_LIGHTNESS = 50;
    public static final int MIN_TAB_HEIGHT = 18;
    public static final int MAX_TAB_HEIGHT = 64;

    // --- view
    /** Font family; null selects the first installed of a list of good monospaced fonts. */
    public String fontFamily;
    public int fontSize = 13;
    /** Extra pixels between two log lines. */
    public int lineGap = 2;
    /** Extra pixels between the rows of a wrapped log line. */
    public int wrapGap = 0;
    public boolean wrap = false;
    public int tabWidth = 4;
    public boolean showLineNumbers = true;
    public boolean followTail = true;
    /** Optional color overrides ("#RRGGBB"); null uses the theme's text colors. */
    public String textForeground;
    public String textBackground;
    public String searchHighlight = "#FFB000";
    public String currentLineHighlight;
    /** How dark the log background gets in dark themes: OKLCH lightness in percent, 0 is black. */
    public int darkBackgroundLightness = 25;

    // --- files
    public int pollIntervalMs = 500;
    public int maxLineKiB = 1024;
    public String defaultCharset = "UTF-8";

    // --- application
    /** One of {@link #THEMES}. */
    public String theme = "Light";
    /** Language of the user interface, one of {@link Messages#LANGUAGES}; null for the system's. */
    public String language;
    public boolean restoreSession = true;
    public String lastDirectory;
    /** Top, Bottom, Left or Right. */
    public String tabPlacement = "Top";
    /** Width of tabs on the left or right, in unscaled pixels; 0 fits them to their titles. */
    public int sideTabWidth;
    /** Font family of the tab titles; null for the user interface's. */
    public String tabFontFamily;
    /** Font size of the tab titles; 0 for the user interface's. */
    public int tabFontSize;
    /** Height of the tabs in unscaled pixels, at least what their titles need; 0 for the theme's. */
    public int tabHeight;

    public List<HighlightProfile> profiles = new ArrayList<>();
    /**
     * Version of the default profile's rules, see {@link HighlightProfile#DEFAULT_RULES_VERSION}; 0
     * before there were versions.
     */
    public int defaultRulesVersion;
    public List<FileSet> fileSets = new ArrayList<>();
    public List<String> recentFiles = new ArrayList<>();
    /** Find queries used, most recent first. */
    public List<QueryEntry> findQueryHistory = new ArrayList<>();
    /** The filters the user saved, in the user's order; a filter is saved only on request. */
    public List<SavedFilter> savedFilters = new ArrayList<>();
    /**
     * The find history of Tailor before 0.3, texts only. Read from old settings files and
     * moved into {@link #findQueryHistory} by {@link #normalize()}; never written.
     */
    public List<String> findHistory;
    /**
     * The filter history of Tailor before 0.3, texts only, kept on Enter. Read from old settings
     * files and taken over into {@link #savedFilters} by {@link #normalize()}; never written.
     */
    public List<String> filterHistory;
    /** The filter history of the development builds of 0.3, see {@link #filterHistory}. */
    public List<QueryEntry> filterQueryHistory;
    public FilterState filter = new FilterState();
    public FindState find = new FindState();

    // --- session
    public List<FileEntry> session = new ArrayList<>();
    public int sessionSelected;
    public int windowX = -1;
    public int windowY = -1;
    public int windowWidth = 1200;
    public int windowHeight = 800;
    public boolean windowMaximized;

    public static final List<String> THEMES = List.of("Light", "Dark", "IntelliJ", "Darcula", "macOS Light",
            "macOS Dark");

    /** Repairs values after loading: missing lists, out-of-range numbers, missing default profile. */
    public Settings normalize() {
        if (profiles == null) {
            profiles = new ArrayList<>();
        }
        if (profiles.stream().noneMatch(p -> HighlightProfile.DEFAULT_NAME.equals(p.getName()))) {
            profiles.addFirst(HighlightProfile.createDefault());
            defaultRulesVersion = HighlightProfile.DEFAULT_RULES_VERSION;
        }
        if (fileSets == null) {
            fileSets = new ArrayList<>();
        }
        if (recentFiles == null) {
            recentFiles = new ArrayList<>();
        }
        if (session == null) {
            session = new ArrayList<>();
        }
        if (filter == null) {
            filter = new FilterState();
        }
        if (find == null) {
            find = new FindState();
        }
        findQueryHistory = queryHistory(findQueryHistory, findHistory, find.mode, find.matchCase);
        savedFilters = savedFilters(savedFilters, filterQueryHistory, filterHistory, filter.mode, filter.matchCase);
        findHistory = null;
        filterHistory = null;
        filterQueryHistory = null;
        if (!List.of("Top", "Bottom", "Left", "Right").contains(tabPlacement)) {
            tabPlacement = "Top";
        }
        fontSize = clamp(fontSize, 6, 72);
        lineGap = clamp(lineGap, 0, 64);
        wrapGap = clamp(wrapGap, 0, 64);
        tabWidth = clamp(tabWidth, 1, 16);
        pollIntervalMs = clamp(pollIntervalMs, 50, 60_000);
        maxLineKiB = clamp(maxLineKiB, 1, MAX_LINE_KIB);
        darkBackgroundLightness = clamp(darkBackgroundLightness, 0, MAX_DARK_BACKGROUND_LIGHTNESS);
        sideTabWidth = Math.max(0, sideTabWidth);
        if (tabFontFamily != null && tabFontFamily.isBlank()) {
            tabFontFamily = null;
        }
        tabFontSize = tabFontSize <= 0 ? 0 : clamp(tabFontSize, 6, 72);
        tabHeight = tabHeight <= 0 ? 0 : clamp(tabHeight, MIN_TAB_HEIGHT, MAX_TAB_HEIGHT);
        if (language != null && !Messages.LANGUAGES.contains(language)) {
            language = null;
        }
        if (theme == null || !THEMES.contains(theme)) {
            theme = "Light";
        }
        return this;
    }

    /**
     * Adds the rules that came to the default profile since these settings were saved. Call after
     * setting the language: their names are in it.
     */
    public void addNewDefaultRules() {
        if (defaultRulesVersion < HighlightProfile.DEFAULT_RULES_VERSION) {
            HighlightProfile.addNewDefaultRules(defaultProfile(), defaultRulesVersion);
            defaultRulesVersion = HighlightProfile.DEFAULT_RULES_VERSION;
        }
    }

    public HighlightProfile profile(String name) {
        return findProfile(name).orElseGet(this::defaultProfile);
    }

    public Optional<HighlightProfile> findProfile(String name) {
        return profiles.stream().filter(p -> p.getName().equals(name)).findFirst();
    }

    public HighlightProfile defaultProfile() {
        return findProfile(HighlightProfile.DEFAULT_NAME).orElseGet(() -> profiles.getFirst());
    }

    public void addRecent(String path) {
        addToHistory(recentFiles, path, MAX_RECENT);
    }

    /**
     * Moves {@code value} to the front of a most-recently-used list of at most {@code max}
     * entries; null and blank texts are left out.
     */
    public static <T> void addToHistory(List<T> list, T value, int max) {
        if (value == null || value instanceof String s && s.isBlank()) {
            return;
        }
        list.remove(value);
        list.addFirst(value);
        while (list.size() > max) {
            list.removeLast();
        }
    }

    /**
     * A query history repaired after loading: without empty or repeated entries, at most
     * {@link #MAX_QUERY_HISTORY} long. Entries of the history of Tailor before 0.3 ({@code old},
     * texts only) are added at its end with the syntax and match case selected last: the old
     * version used them with what was selected when one was picked.
     */
    private static List<QueryEntry> queryHistory(List<QueryEntry> history, List<String> old, String mode,
                                                 boolean matchCase) {
        List<QueryEntry> l = history == null ? new ArrayList<>() : history;
        List<QueryEntry> kept = new ArrayList<>(l.stream().filter(e -> e != null && !e.text().isBlank())
                .distinct().toList());
        if (old != null) {
            for (String text : old) {
                QueryEntry e = new QueryEntry(text, Query.Mode.parse(mode), matchCase, false);
                if (text != null && !text.isBlank() && !kept.contains(e)) {
                    kept.add(e);
                }
            }
        }
        // the same list stays: the find bar holds it
        l.clear();
        l.addAll(kept.subList(0, Math.min(kept.size(), MAX_QUERY_HISTORY)));
        return l;
    }

    /**
     * The saved filters repaired after loading: without empty ones, and each query once. The
     * filter history of older versions is taken over at their end, so that no filter used there is
     * lost: {@code used}, the history of the 0.3 development builds, with syntax and options, and
     * {@code old}, that of 0.2 (texts only), with the syntax and match case selected last.
     */
    private static List<SavedFilter> savedFilters(List<SavedFilter> saved, List<QueryEntry> used, List<String> old,
                                                  String mode, boolean matchCase) {
        List<SavedFilter> l = saved == null ? new ArrayList<>() : saved;
        List<SavedFilter> all = new ArrayList<>(l);
        if (used != null) {
            used.stream().filter(Objects::nonNull).map(SavedFilter::new).forEach(all::add);
        }
        if (old != null) {
            old.stream().filter(Objects::nonNull)
                    .map(t -> new SavedFilter(new QueryEntry(t, Query.Mode.parse(mode), matchCase, false)))
                    .forEach(all::add);
        }
        Set<QueryEntry> queries = new HashSet<>();
        List<SavedFilter> kept = all.stream()
                .filter(f -> f != null && f.query() != null && !f.query().text().isBlank() && queries.add(f.query()))
                .toList();
        // the same list stays: the filter pane holds it
        l.clear();
        l.addAll(kept);
        return l;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
