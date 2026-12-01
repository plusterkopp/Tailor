package de.pkmd.tailor.ui;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What the font lists need to know about installed fonts beyond their names: which families Java
 * shows as themselves, and which typefaces are narrow.
 */
final class Fonts {

    /**
     * A typeface is narrow if its regular cut writes the lowercase alphabet in less than this many
     * heights of its x. Measured: Verdana 26.8, Segoe UI and Noto Sans 25.7, Arial 24.5, Liberation
     * Sans 24.1; Tahoma and Noto Sans SemiCondensed 23.3, Fira Sans Condensed 22.6, Arial Narrow 20.1.
     */
    static final double NARROW = 23.8;

    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz";

    /** Where names break into words: "MyriadPro-BoldCond" has the words Myriad, Pro, Bold and Cond. */
    private static final Pattern WORD_BREAK = Pattern.compile("[\\s_-]+|(?<=\\p{Ll})(?=\\p{Lu})"
            + "|(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})|(?<=\\p{L})(?=\\p{N})|(?<=\\p{N})(?=\\p{L})");

    /** Words for weights, by how far they are from regular; two words, as Semi Bold, written as one. */
    private static final Map<String, Integer> WEIGHTS = weights();

    /** Words for widths narrower than normal, as in Arial Narrow, Myriad Pro SemiCond or Swis721 Cn BT. */
    private static final Pattern NARROW_WORD = Pattern.compile("(?:semi|extra|ultra)?(?:cond|conden.*|cn|narrow|compress.*)");

    private static volatile Set<String> shown;
    private static volatile Set<String> narrow;

    private Fonts() {
    }

    private static Map<String, Integer> weights() {
        Map<String, Integer> m = new HashMap<>();
        for (String w : List.of("regular", "normal", "book")) {
            m.put(w, 0);
        }
        for (String w : List.of("medium", "med", "md", "semilight", "demilight")) {
            m.put(w, 1);
        }
        for (String w : List.of("light", "lt", "semibold", "demibold", "demi", "smbd")) {
            m.put(w, 2);
        }
        for (String w : List.of("hairline", "thin", "extralight", "ultralight", "xlight", "bold", "bd",
                "extrabold", "ultrabold", "xbold", "heavy", "black", "blk", "extrablack", "ultrablack")) {
            m.put(w, 3);
        }
        return Map.copyOf(m);
    }

    /**
     * The installed families with a name of letters that Java shows as themselves. On Windows, Java
     * lists the families Windows has, but some it cannot find a font file for and quietly replaces
     * with its Dialog font, like the instances of variable fonts (Bahnschrift Condensed) and names
     * longer than 31 letters.
     */
    static Set<String> shown() {
        Set<String> s = shown;
        if (s == null) {
            s = ViewConfig.installedFamilies().stream()
                    .filter(f -> f.codePoints().anyMatch(Character::isLetter) && shows(f))
                    .collect(Collectors.toUnmodifiableSet());
            shown = s;
        }
        return s;
    }

    /** The families of {@link #shown()} whose typeface is narrow, in all their weights. */
    static Set<String> narrow() {
        Set<String> n = narrow;
        if (n == null) {
            n = Set.copyOf(narrow(shown(), f -> width(new Font(f, Font.PLAIN, 100))));
            narrow = n;
        }
        return n;
    }

    /** True if Java shows {@code family} as itself, not another font in its place. */
    static boolean shows(String family) {
        Font f = new Font(family, Font.PLAIN, 12);
        return family.equalsIgnoreCase(f.getFamily()) || family.equalsIgnoreCase(f.getFamily(Locale.ENGLISH));
    }

    /**
     * The families among {@code families} whose typeface is narrow, in all its weights: as narrow as
     * {@code width} measures its most regular family, or narrow by name and with ordinary letters.
     * Bolder cuts are wider, so measuring each would keep only the light ones.
     */
    static Set<String> narrow(Collection<String> families, ToDoubleFunction<String> width) {
        Map<String, List<String>> typefaces = new HashMap<>();
        for (String f : families) {
            typefaces.computeIfAbsent(typeface(f), k -> new ArrayList<>()).add(f);
        }
        Set<String> narrow = new HashSet<>();
        for (List<String> members : typefaces.values()) {
            String regular = members.stream()
                    .min(Comparator.comparingInt(Fonts::boldness).thenComparingInt(String::length)).orElseThrow();
            double w = width.applyAsDouble(regular);
            if (w < NARROW || w < Double.POSITIVE_INFINITY && saysNarrow(regular)) {
                narrow.addAll(members);
            }
        }
        return narrow;
    }

    /**
     * How wide {@code font} writes the lowercase alphabet, in heights of its x, from the outlines and
     * so the same on every system. Infinite for fonts without ordinary Latin letters, like symbol
     * fonts and script fonts, whose x does not stand on the baseline, is not as high as their n or
     * small beside their H: they write narrow because their letters are small.
     */
    static double width(Font font) {
        if (font.canDisplayUpTo(LETTERS + "H") >= 0) {
            return Double.POSITIVE_INFINITY;
        }
        FontRenderContext frc = new FontRenderContext(null, true, true);
        Rectangle2D x = font.createGlyphVector(frc, "x").getVisualBounds();
        Rectangle2D n = font.createGlyphVector(frc, "n").getVisualBounds();
        Rectangle2D h = font.createGlyphVector(frc, "H").getVisualBounds();
        boolean ordinary = x.getHeight() > 0
                && Math.abs(x.getMaxY()) < font.getSize2D() * 0.03
                && Math.abs(n.getHeight() / x.getHeight() - 1) < 0.12
                && x.getHeight() > h.getHeight() * 0.55;
        return ordinary ? font.getStringBounds(LETTERS, frc).getWidth() / x.getHeight() : Double.POSITIVE_INFINITY;
    }

    /** The name of the typeface of {@code family}, without weight: Fira Sans Condensed ExtraLight → fira sans condensed. */
    static String typeface(String family) {
        List<String> words = words(family);
        removeWeight(words);
        return String.join(" ", words.isEmpty() ? words(family) : words).toLowerCase(Locale.ROOT);
    }

    /** True if {@code family} says it is narrow, like Arial Narrow, Fira Sans Condensed or Myriad Pro SemiCond. */
    static boolean saysNarrow(String family) {
        return words(family).stream().anyMatch(w -> NARROW_WORD.matcher(w.toLowerCase(Locale.ROOT)).matches());
    }

    /** How far the weight of {@code family} is from regular, from 0 (regular or none named) to 3. */
    private static int boldness(String family) {
        return removeWeight(words(family));
    }

    private static List<String> words(String family) {
        List<String> words = new ArrayList<>(List.of(WORD_BREAK.split(family.strip())));
        words.removeIf(String::isEmpty);
        return words;
    }

    /** Removes the words for weights from {@code words}; returns how far the weight is from regular. */
    private static int removeWeight(List<String> words) {
        int boldness = 0;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i).toLowerCase(Locale.ROOT);
            String two = i + 1 < words.size() ? w + words.get(i + 1).toLowerCase(Locale.ROOT) : null;
            Integer b = two != null ? WEIGHTS.get(two) : null;
            int n = 2;
            if (b == null) {
                b = WEIGHTS.get(w);
                n = 1;
            }
            if (b != null) {
                boldness = Math.max(boldness, b);
                words.subList(i, i + n).clear();
                i--;
            }
        }
        return boldness;
    }
}
