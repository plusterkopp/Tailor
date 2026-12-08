package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.SavedFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JCheckBox;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

import static de.pkmd.tailor.Messages.tr;
import static de.pkmd.tailor.ui.QueryBarTest.edt;
import static de.pkmd.tailor.ui.QueryBarTest.shown;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedFiltersTest {

    private static final QueryEntry ERRORS = new QueryEntry("(ERROR|FATAL)", Query.Mode.REGEX, true, false);
    private static final QueryEntry NO_HEARTBEAT = new QueryEntry("heartbeat", Query.Mode.TEXT, false, true);

    private final List<SavedFilter> saved = new ArrayList<>();
    /** The answers the user gives, in turn: names (null: canceled), or true / false to confirm. */
    private final Deque<Object> answers = new LinkedList<>();
    private static final KeyStroke SAVE = KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK);
    private final List<String> asked = new ArrayList<>();
    private JCheckBox invert;
    private QueryBar query;
    private SavedFilters filters;
    private int changes;
    private int shownPane;
    private int managed;

    @BeforeEach
    void setUp() throws Throwable {
        edt(() -> {
            Themes.apply("Light");
            invert = new JCheckBox("Invert");
            query = QueryBar.withSavedFilters(saved, "Filter", invert, "None");
            JPanel bar = new JPanel();
            query.addTo(bar, "Filter:");
            bar.add(invert);
            filters = new SavedFilters(saved, query, bar, SAVE);
            query.onChange(filters::update);
            filters.onChange(() -> changes++);
            filters.beforeUse(() -> shownPane++);
            filters.onManage(() -> managed++);
            filters.ask(new SavedFilters.Ask() {
                @Override
                public String name(Component parent, SavedFilter f) {
                    asked.add(f.label());
                    return (String) answers.removeFirst();
                }

                @Override
                public boolean confirm(Component parent, String question) {
                    asked.add(question);
                    return (Boolean) answers.removeFirst();
                }
            });
        });
    }

    @AfterEach
    void restoreTheme() throws Throwable {
        edt(() -> Themes.apply("Light"));
    }

    private void type(QueryEntry e) {
        query.mode.setSelectedItem(e.mode());
        query.matchCase.setSelected(e.matchCase());
        invert.setSelected(e.invert());
        query.setText(e.text());
        query.query();
    }

    private static List<String> texts(JPopupMenu m) {
        return Arrays.stream(m.getComponents()).map(c -> c instanceof JMenuItem it ? it.getText() : "—").toList();
    }

    private static JMenuItem item(JPopupMenu m, String text) {
        return Arrays.stream(m.getComponents()).filter(c -> c instanceof JMenuItem it && text.equals(it.getText()))
                .map(c -> (JMenuItem) c).findFirst().orElseThrow();
    }

    @Test
    void savesOnlyWhenAsked() throws Throwable {
        edt(() -> {
            type(ERRORS);
            assertEquals(List.of(), saved);
            assertTrue(filters.star.isEnabled());
            assertTrue(filters.saveAction.isEnabled());
            assertEquals(tr("filters.save.tip", SavedFilters.keyText(SAVE)), filters.star.getToolTipText());

            filters.star.doClick();
            assertEquals(List.of(new SavedFilter(ERRORS)), saved);
            assertEquals(1, changes);
            assertEquals(0, filters.current());
            assertFalse(filters.saveAction.isEnabled(), "saved already");
            assertTrue(filters.star.isEnabled(), "a saved one has its menu");
            assertEquals(tr("filters.saved.tip"), filters.star.getToolTipText());
            assertFalse(filters.save());
            assertEquals(1, saved.size());

            // the same text with other options is another filter
            invert.doClick();
            assertEquals(-1, filters.current());
            assertTrue(filters.saveAction.isEnabled());
            filters.saveAction.actionPerformed(null);
            assertEquals(List.of(new SavedFilter(ERRORS), new SavedFilter(new QueryEntry("(ERROR|FATAL)",
                    Query.Mode.REGEX, true, true))), saved, "added at the end, so that Alt+1 … stay");
            assertEquals(1, query.combo.getSelectedIndex(), "the list marks the filter in use");
        });
    }

    @Test
    void emptyAndInvalidFiltersCannotBeSaved() throws Throwable {
        edt(() -> {
            assertFalse(filters.star.isEnabled());
            assertFalse(filters.save());
            type(new QueryEntry("   ", Query.Mode.TEXT, false, false));
            assertFalse(filters.canSave());
            type(new QueryEntry("(ERROR|FATAL", Query.Mode.REGEX, false, false));
            assertFalse(filters.star.isEnabled());
            assertFalse(filters.saveAction.isEnabled());
            filters.star.doClick();
            assertEquals(List.of(), saved);
            assertEquals(0, changes);
        });
    }

    @Test
    void renamesAndRemovesAfterAsking() throws Throwable {
        edt(() -> {
            saved.addAll(List.of(new SavedFilter(ERRORS), new SavedFilter("Quiet", NO_HEARTBEAT)));
            answers.addAll(List.of("  Errors  ", "", false, true));
            filters.rename(saved.get(0));
            assertEquals(new SavedFilter("Errors", ERRORS), saved.get(0));
            filters.rename(saved.get(1));
            assertEquals(new SavedFilter(NO_HEARTBEAT), saved.get(1), "no name");
            assertEquals(List.of(ERRORS.text(), "Quiet"), asked);

            filters.remove(saved.get(1));
            assertEquals(2, saved.size(), "not confirmed");
            filters.remove(saved.get(1));
            assertEquals(List.of(new SavedFilter("Errors", ERRORS)), saved);
            assertEquals(tr("filters.removeConfirm", NO_HEARTBEAT.text()), asked.getLast());
            assertEquals(3, changes);

            // a name asked for and canceled leaves it
            answers.add(null);
            filters.rename(saved.get(0));
            assertEquals(new SavedFilter("Errors", ERRORS), saved.get(0));
        });
    }

    @Test
    void usingOneRestoresItExactlyAndShowsThePane() throws Throwable {
        edt(() -> {
            saved.addAll(List.of(new SavedFilter("Errors", ERRORS), new SavedFilter(NO_HEARTBEAT)));
            type(new QueryEntry("typed", Query.Mode.SIMPLE, false, false));
            filters.use(1);
            assertEquals(NO_HEARTBEAT, shown(query));
            assertEquals(1, shownPane);
            assertEquals(1, filters.current());
            filters.use(0);
            assertEquals(ERRORS, shown(query));
            assertEquals(tr("filters.savedAs.tip", "Errors"), filters.star.getToolTipText());
            filters.use(5);
            assertEquals(ERRORS, shown(query));
            assertEquals(2, shownPane);
        });
    }

    @Test
    void theMenuOfASavedFilter() throws Throwable {
        edt(() -> {
            saved.addAll(List.of(new SavedFilter("Errors", ERRORS), new SavedFilter(NO_HEARTBEAT)));
            assertNull(filters.menu(2));
            JPopupMenu m = filters.menu(1);
            assertEquals(List.of(NO_HEARTBEAT.text(), "—", tr("filters.use"), tr("common.rename"),
                    tr("filters.remove"), "—", tr("menu.manageFilters")), texts(m));
            assertFalse(((JMenuItem) m.getComponent(0)).isEnabled(), "the title");

            item(m, tr("filters.use")).doClick();
            assertEquals(NO_HEARTBEAT, shown(query));
            answers.add("Quiet");
            item(m, tr("common.rename")).doClick();
            assertEquals(new SavedFilter("Quiet", NO_HEARTBEAT), saved.get(1));
            item(m, tr("menu.manageFilters")).doClick();
            assertEquals(1, managed);

            // the menu of the right click on an entry, of the star of a saved filter
            List<String> list = texts(filters.menu(0));
            assertEquals("Errors", list.getFirst());
            answers.add(true);
            item(filters.menu(0), tr("filters.remove")).doClick();
            assertEquals(List.of(new SavedFilter("Quiet", NO_HEARTBEAT)), saved);
            assertEquals(1, query.combo.getItemCount(), "the list shows what is left");
        });
    }

    @Test
    void anotherQueryEmptiesTheStar() throws Throwable {
        edt(() -> {
            type(ERRORS);
            filters.save();
            assertEquals(tr("filters.saved.tip"), filters.star.getToolTipText());
            query.setText("(ERROR|FATAL|WARN)");
            query.query();
            assertEquals(tr("filters.save.tip", SavedFilters.keyText(SAVE)), filters.star.getToolTipText());
            assertTrue(filters.saveAction.isEnabled());

            // the list changed elsewhere, e.g. by an import
            saved.add(new SavedFilter(new QueryEntry("(ERROR|FATAL|WARN)", Query.Mode.REGEX, true, false)));
            filters.changed();
            assertEquals(tr("filters.saved.tip"), filters.star.getToolTipText());
            assertFalse(filters.saveAction.isEnabled());
        });
    }

    @Test
    void longLabelsAreCutOff() {
        assertEquals("short", SavedFilters.abbreviate("short"));
        String cut = SavedFilters.abbreviate("x".repeat(200));
        assertEquals(60, cut.length());
        assertTrue(cut.endsWith("…"));
    }
}
