package de.pkmd.tailor;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.TreeMap;

/**
 * The texts of the user interface, in English, German, French or Thai ({@code messages*.properties}
 * next to this class), following the default locale or the language chosen in the settings.
 * Texts with arguments are {@link String#format} patterns.
 */
public final class Messages {

    /** Languages there are texts for, as language tags. */
    public static final List<String> LANGUAGES = List.of("en", "de", "fr", "th");
    /** Texts that are UIManager defaults for Java's own dialogs, for languages Java has no texts for. */
    private static final String SWING = "swing.";

    /** The system's locale, before a language chosen in the settings replaced it. */
    private static final Locale SYSTEM = Locale.getDefault();
    private static volatile ResourceBundle bundle = load(Locale.getDefault());

    private Messages() {
    }

    /**
     * Uses {@code language}, a tag from {@link #LANGUAGES}, or the system's language if null or
     * empty. It becomes the default locale too, so that numbers and Java's own dialogs follow.
     * Call before building the user interface.
     */
    public static void setLanguage(String language) {
        if (language != null && !language.isBlank()) {
            Locale.setDefault(Locale.forLanguageTag(language));
        }
        bundle = load(Locale.getDefault());
    }

    /** The language the texts are in. */
    public static String language() {
        String l = bundle.getLocale().getLanguage();
        return l.isEmpty() ? "en" : l;
    }

    /**
     * Texts for Java's own dialogs (option panes, color and file choosers) in languages Java has
     * none for, as UIManager keys and values.
     */
    public static Map<String, String> swingTexts() {
        Map<String, String> m = new TreeMap<>();
        for (String k : bundle.keySet()) {
            if (k.startsWith(SWING)) {
                m.put(k.substring(SWING.length()), bundle.getString(k));
            }
        }
        return m;
    }

    /** The name of the language {@code tag} in that language, e.g. "Deutsch"; for null or "" the system's. */
    public static String languageName(String tag) {
        Locale l = tag == null || tag.isEmpty() ? SYSTEM : Locale.forLanguageTag(tag);
        String n = l.getDisplayLanguage(l);
        return n.isEmpty() ? String.valueOf(tag) : n.substring(0, 1).toUpperCase(l) + n.substring(1);
    }

    private static ResourceBundle load(Locale locale) {
        return ResourceBundle.getBundle("de.pkmd.tailor.messages", locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    /** The text for {@code key}, or the key itself if there is none. */
    public static String tr(String key) {
        try {
            return bundle.getString(key);
        } catch (MissingResourceException e) {
            return key;
        }
    }

    /** The text for {@code key} with {@code args} filled into its placeholders. */
    public static String tr(String key, Object... args) {
        return String.format(tr(key), args);
    }

    /**
     * The text for {@code key + ".one"} or {@code key + ".other"}, as {@code n} needs it in the
     * language (French counts 0 as one), with {@code args} filled in.
     */
    public static String trn(String key, long n, Object... args) {
        boolean one = n == 1 || n == 0 && "fr".equals(language());
        return tr(key + (one ? ".one" : ".other"), args);
    }
}
