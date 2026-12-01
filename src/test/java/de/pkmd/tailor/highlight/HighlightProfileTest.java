package de.pkmd.tailor.highlight;

import de.pkmd.tailor.highlight.HighlightRule.Scope;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.pkmd.tailor.highlight.HighlightProfile.XML_END_TAG;
import static de.pkmd.tailor.highlight.HighlightProfile.XML_TAG;
import static org.junit.jupiter.api.Assertions.assertEquals;

class HighlightProfileTest {

    private static List<String> matches(String pattern, String text) {
        List<String> l = new ArrayList<>();
        Matcher m = Pattern.compile(pattern).matcher(text);
        while (m.find()) {
            l.add(m.group());
        }
        return l;
    }

    private static List<String> patterns(HighlightProfile p) {
        return p.getRules().stream().map(HighlightRule::getPattern).toList();
    }

    @Test
    void xmlRulesFindTagsAndEndTags() {
        String s = "Received <Order><Id>4711</Id><Name>Müller & Söhne</Name><Items><Item sku=\"A-1\" qty=\"2\"/>"
                + "<Empty/></Items><ns:Größe unit=\"cm\">12</ns:Größe><Note>a > b</Note><a> <b>1</b> </a></Order>";
        assertEquals(List.of("<Order>", "<Id>", "<Name>", "<Items>", "<Item sku=\"A-1\" qty=\"2\"/>", "<Empty/>",
                "<ns:Größe unit=\"cm\">", "<Note>", "<a>", "<b>"), matches(XML_TAG, s));
        assertEquals(List.of("</Id>", "</Name>", "</Items>", "</ns:Größe>", "</Note>", "</b>", "</a>", "</Order>"),
                matches(XML_END_TAG, s));
    }

    @Test
    void xmlRulesLeaveGenericsStackFramesAndAddressesAlone() {
        for (String s : List.of("Converting List<String> to Map<String, List<Integer>>",
                "\tat com.foo.Bar.<init>(Bar.java:12)", "\tat com.foo.Bar$$Proxy.call(<generated>)",
                "user=<null> from John <john@example.com>, x < y > z")) {
            assertEquals(List.of(), matches(XML_TAG, s), s);
            assertEquals(List.of(), matches(XML_END_TAG, s), s);
        }
        assertEquals(List.of("<Order>", "<Id>"), matches(XML_TAG, "Response<Order>: <Order><Id>1</Id></Order>"));
    }

    @Test
    void defaultProfileColorsTagsButNotValues() {
        Highlighter h = Highlighter.compile(HighlightProfile.createDefault());
        List<Highlighter.Span> spans = new ArrayList<>(h.apply("<Id>4711</Id>").spans());
        spans.sort(Comparator.comparingInt(Highlighter.Span::start));
        assertEquals(2, spans.size());
        assertEquals(List.of(0, 4, 8, 13), List.of(spans.get(0).start(), spans.get(0).end(), spans.get(1).start(),
                spans.get(1).end()));
        assertEquals(new Color(0x8A3FB0), spans.get(0).style().foreground());
        assertEquals(new Color(0xA98BB8), spans.get(1).style().foreground());
    }

    @Test
    void newDefaultRulesAreAddedOnTopOnce() {
        HighlightRule mine = new HighlightRule("mine", "foo", Scope.MATCH, "#111111", null);
        HighlightProfile p = new HighlightProfile(HighlightProfile.DEFAULT_NAME, List.of(mine));
        HighlightProfile.addNewDefaultRules(p, 0);
        assertEquals(List.of(XML_TAG, XML_END_TAG, "foo"), patterns(p));
        HighlightProfile.addNewDefaultRules(p, 0);
        assertEquals(List.of(XML_TAG, XML_END_TAG, "foo"), patterns(p), "it has them already");

        HighlightProfile q = new HighlightProfile(HighlightProfile.DEFAULT_NAME, List.of(mine));
        HighlightProfile.addNewDefaultRules(q, HighlightProfile.DEFAULT_RULES_VERSION);
        assertEquals(List.of("foo"), patterns(q), "nothing new for the current version");
    }
}
