package de.pkmd.tailor.highlight;

import java.awt.Color;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One highlighting rule: a pattern plus the style applied either to the whole line
 * ({@link Scope#LINE}) or to each match within the line ({@link Scope#MATCH}).
 * <p>
 * Every style attribute is optional (null colors, null flags) and then inherited from the layer
 * below, see {@link Highlighter}. Mutable bean so it can be edited in the GUI and serialized as
 * JSON; colors are "#RRGGBB" strings. Each color remembers whether it was chosen on a dark
 * background; on the other kind of background it is shown adapted, see {@link ColorAdapter}.
 */
public final class HighlightRule {

    public enum Scope {
        LINE("Whole line"), MATCH("Matched text");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private boolean enabled = true;
    private String name = "";
    private String pattern = "";
    private boolean regex = true;
    private boolean caseSensitive;
    private Scope scope = Scope.MATCH;
    private String foreground;
    private String background;
    /** The colors were chosen on a dark background; null (not written) for light. */
    private Boolean foregroundOnDark;
    private Boolean backgroundOnDark;
    private Boolean bold;
    private Boolean italic;
    private Boolean underline;
    private Boolean strikethrough;

    public HighlightRule() {
    }

    public HighlightRule(String name, String pattern, Scope scope, String foreground, String background) {
        this.name = name;
        this.pattern = pattern;
        this.scope = scope;
        this.foreground = foreground;
        this.background = background;
    }

    public HighlightRule copy() {
        HighlightRule r = new HighlightRule(name, pattern, scope, foreground, background);
        r.foregroundOnDark = foregroundOnDark;
        r.backgroundOnDark = backgroundOnDark;
        r.enabled = enabled;
        r.regex = regex;
        r.caseSensitive = caseSensitive;
        r.bold = bold;
        r.italic = italic;
        r.underline = underline;
        r.strikethrough = strikethrough;
        return r;
    }

    /** Compiles the pattern; throws {@link PatternSyntaxException} if it is invalid. */
    public Pattern compile() {
        int flags = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        if (!regex) {
            flags |= Pattern.LITERAL;
        }
        return Pattern.compile(pattern == null ? "" : pattern, flags);
    }

    /** Error message of an invalid pattern, or null if it compiles. */
    public String validate() {
        if (pattern == null || pattern.isEmpty()) {
            return "empty pattern";
        }
        try {
            compile();
            return null;
        } catch (PatternSyntaxException e) {
            return e.getDescription();
        }
    }

    /** The style with the colors as chosen. */
    public TextStyle style() {
        return style(ColorAdapter.NONE);
    }

    /** The style with the colors as {@code colors} shows them. */
    public TextStyle style(ColorAdapter colors) {
        return new TextStyle(colors.text(getForeground(), isForegroundOnDark()),
                colors.background(getBackground(), isBackgroundOnDark()), bold, italic, underline, strikethrough);
    }

    public static Color parseColor(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Color.decode(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String formatColor(Color c) {
        return c == null ? null : String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPattern() {
        return pattern;
    }

    public void setPattern(String pattern) {
        this.pattern = pattern;
    }

    public boolean isRegex() {
        return regex;
    }

    public void setRegex(boolean regex) {
        this.regex = regex;
    }

    public boolean isCaseSensitive() {
        return caseSensitive;
    }

    public void setCaseSensitive(boolean caseSensitive) {
        this.caseSensitive = caseSensitive;
    }

    public Scope getScope() {
        return scope;
    }

    public void setScope(Scope scope) {
        this.scope = scope;
    }

    public Color getForeground() {
        return parseColor(foreground);
    }

    /** Sets a text color chosen on a light background. */
    public void setForeground(Color c) {
        setForeground(c, false);
    }

    public void setForeground(Color c, boolean chosenOnDark) {
        this.foreground = formatColor(c);
        this.foregroundOnDark = c != null && chosenOnDark ? Boolean.TRUE : null;
    }

    /** True if the text color was chosen on a dark background. */
    public boolean isForegroundOnDark() {
        return Boolean.TRUE.equals(foregroundOnDark);
    }

    public Color getBackground() {
        return parseColor(background);
    }

    /** Sets a background color chosen on a light background. */
    public void setBackground(Color c) {
        setBackground(c, false);
    }

    public void setBackground(Color c, boolean chosenOnDark) {
        this.background = formatColor(c);
        this.backgroundOnDark = c != null && chosenOnDark ? Boolean.TRUE : null;
    }

    /** True if the background color was chosen on a dark background. */
    public boolean isBackgroundOnDark() {
        return Boolean.TRUE.equals(backgroundOnDark);
    }

    /** Tri-state: true, false, or null to inherit. */
    public Boolean getBold() {
        return bold;
    }

    public void setBold(Boolean bold) {
        this.bold = bold;
    }

    public Boolean getItalic() {
        return italic;
    }

    public void setItalic(Boolean italic) {
        this.italic = italic;
    }

    public Boolean getUnderline() {
        return underline;
    }

    public void setUnderline(Boolean underline) {
        this.underline = underline;
    }

    public Boolean getStrikethrough() {
        return strikethrough;
    }

    public void setStrikethrough(Boolean strikethrough) {
        this.strikethrough = strikethrough;
    }

    public HighlightRule bold() {
        this.bold = true;
        return this;
    }

    public HighlightRule italic() {
        this.italic = true;
        return this;
    }

    public HighlightRule caseSensitive() {
        this.caseSensitive = true;
        return this;
    }
}
