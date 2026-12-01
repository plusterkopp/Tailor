package de.pkmd.tailor.highlight;

import de.pkmd.tailor.highlight.HighlightRule.Scope;

import java.util.ArrayList;
import java.util.List;

import static de.pkmd.tailor.Messages.tr;

/** A named, ordered list of highlight rules. Earlier rules take precedence. */
public final class HighlightProfile {

    public static final String DEFAULT_NAME = "Default";

    /** The name to show for profile {@code name}: the default profile's in the user's language. */
    public static String displayName(String name) {
        return DEFAULT_NAME.equals(name) ? tr("profile.default") : name;
    }

    private String name;
    private List<HighlightRule> rules = new ArrayList<>();

    public HighlightProfile() {
    }

    public HighlightProfile(String name, List<HighlightRule> rules) {
        this.name = name;
        this.rules = new ArrayList<>(rules);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<HighlightRule> getRules() {
        if (rules == null) {
            rules = new ArrayList<>();
        }
        return rules;
    }

    public void setRules(List<HighlightRule> rules) {
        this.rules = new ArrayList<>(rules);
    }

    public HighlightProfile copy() {
        return new HighlightProfile(name, getRules().stream().map(HighlightRule::copy).toList());
    }

    /** The name to show, see {@link #displayName}. */
    @Override
    public String toString() {
        return displayName(name);
    }

    /**
     * Version of the default profile's rules. Settings remember the version of theirs, so that
     * rules added later are added to their default profile once, see {@link #addNewDefaultRules}.
     * Version 1 added the XML rules.
     */
    public static final int DEFAULT_RULES_VERSION = 1;

    /**
     * XML start tags and empty-element tags. A start tag only counts if a tag or an end tag follows,
     * so that e.g. {@code List<String>}, or {@code <init>} in a stack frame, does not.
     */
    public static final String XML_TAG = "<[\\p{L}_][\\p{L}\\p{N}_.:-]*(?:\\s[^<>]*)?(?:/>|>(?=\\s*<|[^<]*</))";
    /** XML end tags. */
    public static final String XML_END_TAG = "</[\\p{L}_][\\p{L}\\p{N}_.:-]*\\s*>";

    /**
     * Rules for messages in XML, also when written without spaces: tags get a color of their own and
     * end tags a faded one, so that the values between them stand out.
     */
    private static List<HighlightRule> xmlRules() {
        return List.of(
                new HighlightRule(tr("rule.default.xmlTags"), XML_TAG, Scope.MATCH, "#8A3FB0", null).caseSensitive(),
                new HighlightRule(tr("rule.default.xmlEndTags"), XML_END_TAG, Scope.MATCH, "#A98BB8", null)
                        .caseSensitive());
    }

    /**
     * Rules for typical Java/log4j/syslog style logs and for XML in them; colors chosen to read on
     * light and dark themes. Shows the layering: error lines get colors from a line rule, their level
     * keyword is made bold by a match rule that sets no colors.
     */
    public static HighlightProfile createDefault() {
        List<HighlightRule> r = new ArrayList<>(xmlRules());
        r.add(new HighlightRule(tr("rule.default.levels"), "\\b(ERROR|FATAL|SEVERE|CRITICAL|WARN|WARNING)\\b", Scope.MATCH,
                null, null).bold().caseSensitive());
        r.add(new HighlightRule(tr("rule.default.exceptions"), "\\b[\\w$.]+(?:Exception|Error)\\b|^Caused by:", Scope.MATCH,
                "#D03838", null).bold().caseSensitive());
        r.add(new HighlightRule(tr("rule.default.timestamp"),
                "^\\[?\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?\\]?",
                Scope.MATCH, "#3F7CC4", null));
        r.add(new HighlightRule(tr("rule.default.info"), "\\bINFO\\b", Scope.MATCH, "#2E8B57", null).bold().caseSensitive());
        r.add(new HighlightRule(tr("rule.default.debug"), "\\b(DEBUG|TRACE|FINE|FINER|FINEST)\\b", Scope.MATCH, "#8A8A8A", null)
                .caseSensitive());
        r.add(new HighlightRule(tr("rule.default.stack"), "^\\s+at\\s.*$", Scope.MATCH, "#8A8A8A", null).italic()
                .caseSensitive());
        r.add(new HighlightRule(tr("rule.default.errorLines"), "\\b(ERROR|FATAL|SEVERE|CRITICAL|EMERG|ALERT)\\b", Scope.LINE,
                "#5C0000", "#F6C9C9").caseSensitive());
        r.add(new HighlightRule(tr("rule.default.warningLines"), "\\b(WARN|WARNING)\\b", Scope.LINE, "#4A3A00", "#FCEDB8")
                .caseSensitive());
        return new HighlightProfile(DEFAULT_NAME, r);
    }

    /**
     * Adds to {@code profile}, a default profile with rules of {@code version}, the rules added to
     * the default profile since, on top, except those it already has a rule with the same pattern for.
     */
    public static void addNewDefaultRules(HighlightProfile profile, int version) {
        List<HighlightRule> added = new ArrayList<>();
        if (version < 1) {
            added.addAll(xmlRules());
        }
        added.removeIf(a -> profile.getRules().stream().anyMatch(r -> a.getPattern().equals(r.getPattern())));
        profile.getRules().addAll(0, added);
    }
}
