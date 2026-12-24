package de.pkmd.tailor.settings;

import de.pkmd.tailor.highlight.HighlightProfile;
import de.pkmd.tailor.highlight.HighlightRule;
import de.pkmd.tailor.highlight.Query;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsStoreTest {

    @TempDir
    Path dir;

    @Test
    void savesToAFileGivenByNameOnly() throws Exception {
        Path name = Path.of("settings-store-test-" + System.nanoTime() + ".json");
        try {
            Settings s = new Settings();
            s.wrap = true;
            new SettingsStore(name).save(s); // like --config name.json
            assertTrue(new SettingsStore(name).load().wrap);
        } finally {
            Files.deleteIfExists(name);
        }
    }

    @Test
    void roundTripsEverything() throws IOException {
        Settings s = new Settings().normalize();
        s.lineGap = 5;
        s.wrapGap = 1;
        s.fontFamily = "Monospaced";
        HighlightRule r = new HighlightRule("x", "foo", HighlightRule.Scope.LINE, "#112233", null);
        r.setUnderline(false);
        r.setBackground(new Color(0x3A2020), true);
        s.darkBackgroundLightness = 12;
        s.tabFontFamily = "Arial Narrow";
        s.tabFontSize = 11;
        s.tabHeight = 20;
        s.profiles.add(new HighlightProfile("Mine", List.of(r)));
        FileEntry e = new FileEntry("/var/log/app/*.log", "Mine", "ISO-8859-1");
        e.setNewestOnly(true);
        TabState st = new TabState();
        st.bookmarks.add(42L);
        s.find.text = "needle";
        s.find.highlightAll = false;
        e.setState(st);
        s.filter.text = "error -heartbeat";
        s.filter.visible = true;
        s.filter.divider = 321;
        s.fileSets.add(new FileSet("App", List.of(e)));
        s.session.add(e);
        s.findQueryHistory.add(new QueryEntry("needle", Query.Mode.TEXT, true, false));
        SavedFilter errors = new SavedFilter("Errors", new QueryEntry("^\\d+ ERROR", Query.Mode.REGEX, false, true));
        SavedFilter unnamed = new SavedFilter(new QueryEntry("error -heartbeat", Query.Mode.SIMPLE, false, false));
        s.savedFilters.addAll(List.of(errors, unnamed));

        SettingsStore store = new SettingsStore(dir.resolve("sub/settings.json"));
        store.save(s);
        Settings t = store.load();

        assertEquals(5, t.lineGap);
        assertEquals(1, t.wrapGap);
        HighlightRule r2 = t.findProfile("Mine").orElseThrow().getRules().getFirst();
        assertEquals(HighlightRule.Scope.LINE, r2.getScope());
        assertEquals(Boolean.FALSE, r2.getUnderline());
        assertNull(r2.getBold());
        assertEquals(new Color(0x3A2020), r2.getBackground());
        assertTrue(r2.isBackgroundOnDark());
        assertEquals(false, r2.isForegroundOnDark());
        assertEquals(12, t.darkBackgroundLightness);
        assertEquals("Arial Narrow", t.tabFontFamily);
        assertEquals(11, t.tabFontSize);
        assertEquals(20, t.tabHeight);
        FileEntry e2 = t.fileSets.getFirst().getFiles().getFirst();
        assertTrue(e2.isNewestOnly());
        assertEquals("error -heartbeat", t.filter.text);
        assertTrue(t.filter.visible);
        assertEquals(321, t.filter.divider);
        assertEquals("needle", t.find.text);
        assertEquals(false, t.find.highlightAll);
        assertEquals(List.of(42L), t.session.getFirst().getState().bookmarks);
        assertEquals(List.of(new QueryEntry("needle", Query.Mode.TEXT, true, false)), t.findQueryHistory);
        assertEquals(List.of(errors, unnamed), t.savedFilters);
        assertTrue(t.findProfile(HighlightProfile.DEFAULT_NAME).isPresent());
    }

    @Test
    void roundTripsMergedTabsAndFileSets() throws IOException {
        Settings s = new Settings().normalize();
        FileEntry app = new FileEntry("/var/log/app.log", null, "UTF-8");
        FileEntry db = new FileEntry("/var/log/db.log");
        db.setTimeFormat("dd.MM.yy HH:mm:ss");
        db.setTimeShift(-3600);
        FileEntry merged = FileEntry.merged("Backend", List.of(app, db));
        merged.setProfile("Mine");
        TabState st = new TabState();
        st.bookmarks.add(7L);
        merged.setState(st);
        s.session.add(merged);
        FileSet set = new FileSet("Both", List.of(app, db));
        set.setMerged(true);
        s.fileSets.add(set);
        s.fileSets.add(new FileSet("Apart", List.of(app)));

        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        store.save(s);
        String json = Files.readString(store.file());
        assertFalse(json.contains("timeShift\": 0"), "no shift is left out");
        Settings t = store.load();

        FileEntry m = t.session.getFirst();
        assertTrue(m.isMerged());
        assertEquals("Backend", m.getName());
        assertEquals("/var/log/app.log", m.getPath(), "older versions open the first file");
        assertEquals("Mine", m.getProfile());
        assertEquals(List.of(7L), m.getState().bookmarks);
        assertEquals(List.of(app, db), m.getMerge());
        assertEquals("dd.MM.yy HH:mm:ss", m.getMerge().get(1).getTimeFormat());
        assertEquals(-3600, m.getMerge().get(1).getTimeShift());
        assertNull(m.getMerge().getFirst().getTimeFormat());
        assertEquals(merged, m);
        assertEquals(merged, merged.copy());
        assertFalse(merged.copy().getMerge() == merged.getMerge(), "a deep copy");
        assertTrue(t.fileSets.get(0).isMerged());
        assertFalse(t.fileSets.get(1).isMerged());
        assertTrue(set.copy().isMerged());
    }

    @Test
    void entriesOfOlderVersionsAreFiles() throws IOException {
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Files.writeString(store.file(), """
                {
                  "session": [{"path": "/var/log/app.log", "profile": "Default"}],
                  "fileSets": [{"name": "Logs", "files": [{"path": "/var/log/*.log"}]}]
                }
                """);
        Settings s = store.load();
        assertFalse(s.session.getFirst().isMerged());
        assertNull(s.session.getFirst().getMerge());
        assertEquals(0, s.session.getFirst().getTimeShift());
        assertFalse(s.fileSets.getFirst().isMerged());
    }

    @Test
    void takesOverTheHistoryOfOlderVersions() throws IOException {
        // as Tailor 0.2.1 wrote it: texts only, the syntax and options of the bars apart
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Files.writeString(store.file(), """
                {
                  "findHistory": ["needle", "", "haystack", "needle"],
                  "filterHistory": ["(ERROR|FATAL) .*", "timeout -heartbeat", " "],
                  "filter": {"text": "(ERROR|FATAL) .*", "mode": "REGEX", "matchCase": true, "invert": true},
                  "find": {"text": "needle", "mode": "TEXT", "matchCase": false}
                }
                """);
        Settings s = store.load();
        // with the syntax and match case selected last: what 0.2.1 used them with when picked
        assertEquals(List.of(new QueryEntry("needle", Query.Mode.TEXT, false, false),
                new QueryEntry("haystack", Query.Mode.TEXT, false, false)), s.findQueryHistory);
        // filters used then are saved filters now, so that none is lost
        assertEquals(List.of(new SavedFilter(new QueryEntry("(ERROR|FATAL) .*", Query.Mode.REGEX, true, false)),
                new SavedFilter(new QueryEntry("timeout -heartbeat", Query.Mode.REGEX, true, false))), s.savedFilters);
        assertNull(s.findHistory);
        assertNull(s.filterHistory);
        assertEquals("(ERROR|FATAL) .*", s.filter.text);
        assertTrue(s.filter.invert);

        // written in the new form only, and read back the same
        store.save(s);
        String json = Files.readString(store.file());
        assertFalse(json.contains("\"findHistory\""), json);
        assertFalse(json.contains("\"filterHistory\""), json);
        Settings t = store.load();
        assertEquals(s.findQueryHistory, t.findQueryHistory);
        assertEquals(s.savedFilters, t.savedFilters);
    }

    @Test
    void takesOverTheFilterHistoryOfDevelopmentBuilds() throws IOException {
        // the development builds of 0.3 kept every filter used, with syntax and options
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Files.writeString(store.file(), """
                {
                  "savedFilters": [{"name": "Mine", "query": {"text": "a", "mode": "TEXT"}}],
                  "filterQueryHistory": [
                    {"text": "b", "mode": "REGEX", "matchCase": true, "invert": true},
                    {"text": "a", "mode": "TEXT"}
                  ]
                }
                """);
        Settings s = store.load();
        assertEquals(List.of(new SavedFilter("Mine", new QueryEntry("a", Query.Mode.TEXT, false, false)),
                new SavedFilter(new QueryEntry("b", Query.Mode.REGEX, true, true))), s.savedFilters);
        assertNull(s.filterQueryHistory);
        store.save(s);
        String json = Files.readString(store.file());
        assertFalse(json.contains("\"filterQueryHistory\""), json);
        assertEquals(s.savedFilters, store.load().savedFilters);
    }

    @Test
    void repairsTheQueryHistory() throws IOException {
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Files.writeString(store.file(), """
                {"findQueryHistory": [
                  {"text": "a"},
                  {"text": "b", "mode": "FUZZY", "matchCase": true},
                  {"text": "  ", "mode": "TEXT"},
                  {"mode": "REGEX"},
                  null,
                  {"text": "a", "mode": "SIMPLE"},
                  {"text": "a", "mode": "REGEX"}
                ],
                "savedFilters": [
                  {"name": " ", "query": {"text": "x"}},
                  {"name": "no query"},
                  null,
                  {"name": "blank", "query": {"text": "  "}},
                  {"name": "the same query", "query": {"text": "x", "mode": "SIMPLE"}},
                  {"query": {"text": "y", "mode": "FUZZY"}}
                ]}
                """);
        Settings s = store.load();
        // a syntax unknown to this version becomes Simple; empty and repeated entries go
        assertEquals(List.of(new QueryEntry("a", Query.Mode.SIMPLE, false, false),
                new QueryEntry("b", Query.Mode.SIMPLE, true, false),
                new QueryEntry("a", Query.Mode.REGEX, false, false)), s.findQueryHistory);
        assertEquals(List.of(new SavedFilter(new QueryEntry("x", Query.Mode.SIMPLE, false, false)),
                new SavedFilter(new QueryEntry("y", Query.Mode.SIMPLE, false, false))), s.savedFilters);

        Settings many = new Settings();
        List<QueryEntry> list = many.findQueryHistory;
        IntStream.range(0, Settings.MAX_QUERY_HISTORY + 20)
                .forEach(i -> list.add(new QueryEntry("q" + i, Query.Mode.SIMPLE, false, false)));
        many.normalize();
        assertSame(list, many.findQueryHistory, "the find bar holds the list");
        assertEquals(Settings.MAX_QUERY_HISTORY, list.size());
        assertEquals("q0", list.getFirst().text());
    }

    @Test
    void importsTheHistoryInFront() {
        Settings into = new Settings().normalize();
        QueryEntry mine = new QueryEntry("mine", Query.Mode.SIMPLE, false, false);
        QueryEntry both = new QueryEntry("error", Query.Mode.REGEX, true, false);
        into.findQueryHistory.addAll(List.of(mine, both));
        Settings from = new Settings().normalize();
        QueryEntry theirs = new QueryEntry("theirs", Query.Mode.TEXT, false, false);
        QueryEntry other = new QueryEntry("error", Query.Mode.SIMPLE, false, false);
        from.findQueryHistory.addAll(List.of(theirs, both, other));

        SettingsStore.merge(from, into, false, false, false, false, false);
        assertEquals(List.of(mine, both), into.findQueryHistory);

        List<QueryEntry> held = into.findQueryHistory;
        SettingsStore.merge(from, into, false, false, false, false, true);
        // same text with other options is another query
        assertEquals(List.of(theirs, both, other, mine), into.findQueryHistory);
        assertSame(held, into.findQueryHistory, "the find bar holds the list");
    }

    @Test
    void importsSavedFiltersByTheirQuery() {
        QueryEntry a = new QueryEntry("a", Query.Mode.TEXT, false, false);
        QueryEntry b = new QueryEntry("b", Query.Mode.REGEX, true, true);
        QueryEntry c = new QueryEntry("c", Query.Mode.SIMPLE, false, false);
        Settings into = new Settings().normalize();
        into.savedFilters.addAll(List.of(new SavedFilter("Mine", a), new SavedFilter(b)));
        Settings from = new Settings().normalize();
        from.savedFilters.addAll(List.of(new SavedFilter(a), new SavedFilter("Theirs", b), new SavedFilter("New", c)));
        List<SavedFilter> held = into.savedFilters;

        SettingsStore.merge(from, into, true, true, false, true, true);
        assertEquals(List.of(new SavedFilter("Mine", a), new SavedFilter(b)), into.savedFilters, "not asked for");

        SettingsStore.merge(from, into, false, false, true, false, false);
        // the same query is the same filter: an imported name replaces the name, none keeps it
        assertEquals(List.of(new SavedFilter("Mine", a), new SavedFilter("Theirs", b), new SavedFilter("New", c)),
                into.savedFilters);
        assertSame(held, into.savedFilters, "the filter pane holds the list");
    }

    private static List<String> defaultPatterns(Settings s) {
        return s.defaultProfile().getRules().stream().map(HighlightRule::getPattern).toList();
    }

    @Test
    void addsRulesNewToTheDefaultProfileOnce() throws IOException {
        // saved before the default rules had versions, with a rule of the user's own
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Files.writeString(store.file(), """
                {"profiles": [{"name": "Default", "rules": [{"name": "Mine", "pattern": "foo"}]}]}
                """);
        Settings s = store.load();
        s.addNewDefaultRules();
        assertEquals(List.of(HighlightProfile.XML_TAG, HighlightProfile.XML_END_TAG, "foo"), defaultPatterns(s));
        assertEquals(HighlightProfile.DEFAULT_RULES_VERSION, s.defaultRulesVersion);

        // deleted, they stay deleted
        s.defaultProfile().getRules().subList(0, 2).clear();
        store.save(s);
        Settings t = store.load();
        t.addNewDefaultRules();
        assertEquals(List.of("foo"), defaultPatterns(t));

        Settings fresh = new Settings().normalize();
        fresh.addNewDefaultRules();
        assertEquals(1, defaultPatterns(fresh).stream().filter(HighlightProfile.XML_TAG::equals).count());
    }

    @Test
    void mergesImportedProfilesAndSetsByName() {
        Settings into = new Settings().normalize();
        into.fileSets.add(new FileSet("A", List.of(new FileEntry("/old"))));
        into.lineGap = 3;
        Settings from = new Settings().normalize();
        from.fileSets.add(new FileSet("A", List.of(new FileEntry("/new"))));
        from.fileSets.add(new FileSet("B", List.of()));
        from.profiles.add(new HighlightProfile("Extra", List.of()));
        from.lineGap = 9;

        SettingsStore.merge(from, into, true, true, false, false, false);
        assertEquals(2, into.fileSets.size());
        assertEquals("/new", into.fileSets.stream().filter(f -> f.getName().equals("A")).findFirst()
                .orElseThrow().getFiles().getFirst().getPath());
        assertTrue(into.findProfile("Extra").isPresent());
        assertEquals(1, into.profiles.stream().filter(p -> p.getName().equals(HighlightProfile.DEFAULT_NAME))
                .count());
        assertEquals(3, into.lineGap);

        SettingsStore.merge(from, into, false, false, false, true, false);
        assertEquals(9, into.lineGap);
    }

    @Test
    void resolvesWildcardEntries() throws IOException {
        Path a = Files.writeString(dir.resolve("app-2026-11-23.log"), "a");
        Path b = Files.writeString(dir.resolve("app-2026-11-24.log"), "b");
        Files.writeString(dir.resolve("other.txt"), "c");
        Files.setLastModifiedTime(a, FileTime.fromMillis(1_000_000));
        Files.setLastModifiedTime(b, FileTime.fromMillis(2_000_000));
        FileEntry all = new FileEntry(dir + java.io.File.separator + "app-*.log"); // no Path: Windows allows no *
        assertEquals(List.of(a, b), all.resolve());
        all.setNewestOnly(true);
        assertEquals(List.of(b), all.resolve());
        assertEquals(List.of(dir.resolve("plain.log")), new FileEntry(dir.resolve("plain.log").toString()).resolve());
        assertEquals(List.of(), new FileEntry("not\0valid.log").resolve());
    }

    @Test
    void findsTheFileNameInPathsWithWildcards() {
        assertEquals("app-*.log", name("C:\\logs\\app-*.log", '\\'));
        assertEquals("app-*.log", name("C:/logs/app-*.log", '\\'));
        assertEquals("app-*.log", name("app-*.log", '\\'));
        assertEquals("app-*.log", name("/var/log/app-*.log", '/'));
        assertEquals("a\\b*.log", name("/var/log/a\\b*.log", '/'));
    }

    private static String name(String path, char separator) {
        return path.substring(FileEntry.nameStart(path, separator));
    }
}
