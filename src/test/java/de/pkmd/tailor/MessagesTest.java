package de.pkmd.tailor;

import de.pkmd.tailor.highlight.HighlightRule;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.Settings;
import de.pkmd.tailor.ui.Themes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagesTest {

    private static final Locale ORIGINAL = Locale.getDefault();
    private static final Pattern PLACEHOLDER = Pattern.compile("%(\\d+\\$)?[-#+0,(]*\\d*(\\.\\d+)?[sdfxXcn%]");

    @AfterEach
    void restore() {
        Locale.setDefault(ORIGINAL);
        Messages.setLanguage(null);
    }

    private static Properties bundle(String suffix) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Messages.class.getResourceAsStream("messages" + suffix + ".properties")) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return p;
    }

    private static List<String> placeholders(String s) {
        List<String> l = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(s);
        while (m.find()) {
            l.add(m.group());
        }
        l.sort(null);
        return l;
    }

    /** The keys of Tailor's own texts, without those for Java's dialogs. */
    private static Set<String> ownKeys(Properties p) {
        Set<String> keys = new TreeSet<>(p.stringPropertyNames());
        keys.removeIf(k -> k.startsWith("swing."));
        return keys;
    }

    @Test
    void everyLanguageHasEveryTextWithTheSamePlaceholders() throws IOException {
        Properties en = bundle("");
        assertEquals(ownKeys(en), en.stringPropertyNames(), "English has no texts for Java's dialogs, Java has them");
        for (String lang : List.of("_de", "_fr", "_th")) {
            Properties t = bundle(lang);
            assertEquals(ownKeys(en), ownKeys(t), lang);
            for (String key : en.stringPropertyNames()) {
                assertEquals(placeholders(en.getProperty(key)), placeholders(t.getProperty(key)), lang + " " + key);
                assertTrue(!t.getProperty(key).isBlank(), lang + " " + key);
            }
        }
    }

    @Test
    void textsForJavasDialogsUseKeysJavaKnows() throws IOException {
        Themes.apply("Light"); // FlatLaf, as in Tailor: it has texts of its own, e.g. for tabs
        for (String key : bundle("_th").stringPropertyNames()) {
            if (key.startsWith("swing.")) {
                String uiKey = key.substring("swing.".length());
                assertTrue(javax.swing.UIManager.getString(uiKey, Locale.ENGLISH) != null, uiKey);
            }
        }
    }

    @Test
    void everyKeyTheCodeUsesExists() throws IOException {
        Set<String> keys = bundle("").stringPropertyNames();
        // every key-like literal on a line calling tr or trn, also those chosen by a condition
        Pattern literal = Pattern.compile("\"([a-z][a-zA-Z]*(?:\\.[a-zA-Z_]+)+)\"");
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : Files.readAllLines(f)) {
                    boolean plural = line.contains("trn(");
                    if (!plural && !line.matches(".*\\btr\\(.*")) {
                        continue;
                    }
                    Matcher m = literal.matcher(line);
                    while (m.find()) {
                        if (line.substring(0, m.start()).endsWith("getProperty(")) {
                            continue;
                        }
                        String key = m.group(1);
                        List<String> need = plural && !keys.contains(key) ? List.of(key + ".one", key + ".other")
                                : List.of(key);
                        for (String k : need) {
                            if (!keys.contains(k)) {
                                missing.add(f.getFileName() + ": " + k);
                            }
                        }
                    }
                }
            }
        }
        // keys put together at run time
        for (String t : Settings.THEMES) {
            check(keys, "theme." + t.replace(' ', '_'), missing);
        }
        for (String p : List.of("Top", "Bottom", "Left", "Right")) {
            check(keys, "placement." + p, missing);
        }
        for (String u : List.of("B", "KB", "MB", "GB", "TB", "KiB", "MiB")) {
            check(keys, "unit." + u, missing);
        }
        for (Query.Mode m : Query.Mode.values()) {
            check(keys, "query.mode." + m.name(), missing);
        }
        for (HighlightRule.Scope s : HighlightRule.Scope.values()) {
            check(keys, "rule.scope." + s.name(), missing);
        }
        assertEquals(List.of(), missing);
    }

    private static void check(Set<String> keys, String key, List<String> missing) {
        if (!keys.contains(key)) {
            missing.add(key);
        }
    }

    @Test
    void speaksTheChosenLanguage() {
        Messages.setLanguage("de");
        assertEquals("de", Messages.language());
        assertEquals("Datei", Messages.tr("menu.file"));
        assertEquals("3 Zeilen", Messages.trn("status.lines", 3, "3"));
        assertEquals("0 Zeilen", Messages.trn("status.lines", 0, "0"));
        assertEquals("Deutsch", Messages.languageName("de"));
        Messages.setLanguage("fr");
        assertEquals("Fichier", Messages.tr("menu.file"));
        assertEquals("0 ligne", Messages.trn("status.lines", 0, "0"));
        assertEquals("2 lignes", Messages.trn("status.lines", 2, "2"));
        assertEquals("Français", Messages.languageName("fr"));
        Messages.setLanguage("th");
        assertEquals("ไฟล์", Messages.tr("menu.file"));
        assertEquals("3 บรรทัด", Messages.trn("status.lines", 3, "3"));
        assertEquals("1 บรรทัด", Messages.trn("status.lines", 1, "1"));
        assertEquals("ไทย", Messages.languageName("th"));
        assertEquals("ตกลง", Messages.swingTexts().get("OptionPane.okButtonText"));
        Messages.setLanguage("en");
        assertEquals("File", Messages.tr("menu.file"));
        assertEquals(java.util.Map.of(), Messages.swingTexts());
        assertEquals("1 line", Messages.trn("status.lines", 1, "1"));
        assertEquals("no.such.key", Messages.tr("no.such.key"));
    }
}
