package de.pkmd.tailor.settings;

import de.pkmd.tailor.Messages;
import de.pkmd.tailor.highlight.HighlightProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** All persistent preferences. Plain fields, serialized as JSON by {@link SettingsStore}. */
public final class Settings {

    public static final int MAX_RECENT = 15;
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
    public List<String> findHistory = new ArrayList<>();
    public List<String> filterHistory = new ArrayList<>();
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
        if (findHistory == null) {
            findHistory = new ArrayList<>();
        }
        if (filterHistory == null) {
            filterHistory = new ArrayList<>();
        }
        if (filter == null) {
            filter = new FilterState();
        }
        if (find == null) {
            find = new FindState();
        }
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

    /** Moves {@code value} to the front of a most-recently-used list. */
    public static void addToHistory(List<String> list, String value, int max) {
        if (value == null || value.isBlank()) {
            return;
        }
        list.remove(value);
        list.addFirst(value);
        while (list.size() > max) {
            list.removeLast();
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
