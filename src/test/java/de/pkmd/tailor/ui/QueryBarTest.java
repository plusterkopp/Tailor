package de.pkmd.tailor.ui;

import com.formdev.flatlaf.util.UIScale;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.SavedFilter;
import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

import static de.pkmd.tailor.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryBarTest {

    private static final QueryEntry REGEX = new QueryEntry("^\\d+ (ERROR|FATAL)", Query.Mode.REGEX, true, false);
    private static final QueryEntry TEXT = new QueryEntry("heartbeat", Query.Mode.TEXT, false, false);
    private static final QueryEntry SIMPLE = new QueryEntry("timeout -retry", Query.Mode.SIMPLE, false, false);
    private static final QueryEntry INVERTED = new QueryEntry("heartbeat", Query.Mode.TEXT, false, true);

    private final List<QueryEntry> history = new ArrayList<>();
    private final List<SavedFilter> saved = new ArrayList<>();
    /** The find bar's: its list is the history of the queries used. */
    private QueryBar bar;
    /** The filter's: its list holds the saved filters. */
    private QueryBar filter;
    private JCheckBox invert;
    private JPanel panel;
    private int changes;

    @BeforeEach
    void setUp() throws Throwable {
        edt(() -> {
            Themes.apply("Light");
            bar = QueryBar.withHistory(history, "Find");
            bar.onChange(() -> changes++);
            panel = new JPanel();
            bar.addTo(panel, "Find:");
            invert = new JCheckBox("Invert");
            filter = QueryBar.withSavedFilters(saved, "Filter", invert, "None saved yet");
            JPanel filterPanel = new JPanel();
            filter.addTo(filterPanel, "Filter:");
            filterPanel.add(invert);
        });
    }

    @AfterEach
    void restoreTheme() throws Throwable {
        edt(() -> Themes.apply("Light"));
    }

    /**
     * Runs {@code r} on the event dispatch thread, where Swing wants to be used: resizing the list,
     * for one, posts events that are handled there, with the same renderer.
     */
    static void edt(Runnable r) throws Throwable {
        try {
            SwingUtilities.invokeAndWait(r);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void type(String text, Query.Mode mode, boolean matchCase) {
        bar.mode.setSelectedItem(mode);
        bar.matchCase.setSelected(matchCase);
        bar.setText(text);
    }

    private void type(QueryEntry e) {
        type(e.text(), e.mode(), e.matchCase());
    }

    /** What {@code b} holds now, as an entry of its list would. */
    static QueryEntry shown(QueryBar b) {
        return new QueryEntry(b.field.getText(), (Query.Mode) b.mode.getSelectedItem(), b.matchCase.isSelected(),
                b.invert != null && b.invert.isSelected());
    }

    private QueryEntry shown() {
        return shown(bar);
    }

    @SuppressWarnings("unchecked")
    static JList<Object> list(QueryBar b) {
        JList<Object> list = ((QueryBar.EntryComboUI) b.combo.getUI()).list();
        assertNotNull(list);
        return list;
    }

    /**
     * Clicks entry {@code index} in the list of {@code b}: the list's own mouse listeners, among
     * them that of BasicComboPopup, get the release. Dispatching the event would ask the toolkit
     * for the menu shortcut key, which fails without a screen.
     */
    static void click(QueryBar b, int index) {
        JList<Object> list = list(b);
        list.setSelectedIndex(index);
        MouseEvent release = new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
                InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, MouseEvent.BUTTON1);
        for (MouseListener l : list.getMouseListeners()) {
            l.mouseReleased(release);
        }
    }

    private void click(int index) {
        click(bar, index);
    }

    /** Clicks entry {@code index} in the list of {@code b} with the right button: press, then release. */
    static void rightClick(QueryBar b, int index) {
        JList<Object> list = list(b);
        list.setSize(400, 300);
        Rectangle r = list.getCellBounds(index, index);
        for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            // the popup trigger is the press on Linux and macOS, the release on Windows
            MouseEvent e = new MouseEvent(list, id, System.currentTimeMillis(), InputEvent.BUTTON3_DOWN_MASK,
                    r.x + 5, r.y + 3, 1, id == MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON3);
            for (MouseListener l : list.getMouseListeners()) {
                if (id == MouseEvent.MOUSE_PRESSED) {
                    l.mousePressed(e);
                } else {
                    l.mouseReleased(e);
                }
            }
        }
    }

    // ------------------------------------------------------------------ find history

    @Test
    void remembersTheQueryWithItsSyntaxAndOptions() throws Throwable {
        edt(() -> {
            type(REGEX);
            bar.remember();
            type(TEXT);
            bar.remember();
            assertEquals(List.of(TEXT, REGEX), history);
        });
    }

    @Test
    void theSameTextWithOtherOptionsIsAnotherQuery() throws Throwable {
        edt(() -> {
            type("error", Query.Mode.SIMPLE, false);
            bar.remember();
            type("error", Query.Mode.REGEX, false);
            bar.remember();
            type("error", Query.Mode.REGEX, true);
            bar.remember();
            type("error", Query.Mode.SIMPLE, false);
            bar.remember();
            assertEquals(List.of(new QueryEntry("error", Query.Mode.SIMPLE, false, false),
                    new QueryEntry("error", Query.Mode.REGEX, true, false),
                    new QueryEntry("error", Query.Mode.REGEX, false, false)), history, "used again, it moves to the top");
        });
    }

    @Test
    void leavesOutEmptyAndInvalidQueries() throws Throwable {
        edt(() -> {
            type("", Query.Mode.SIMPLE, false);
            bar.remember();
            type("   ", Query.Mode.TEXT, false);
            bar.remember();
            type("(ERROR|WARN", Query.Mode.REGEX, false);
            bar.remember();
            assertEquals(List.of(), history);
            assertNull(bar.query());
        });
    }

    @Test
    void keepsTheMostRecentQueries() throws Throwable {
        edt(() -> {
            for (int i = 0; i < Settings.MAX_QUERY_HISTORY + 10; i++) {
                type("query " + i, Query.Mode.SIMPLE, false);
                bar.remember();
            }
            assertEquals(Settings.MAX_QUERY_HISTORY, history.size());
            assertEquals("query " + (Settings.MAX_QUERY_HISTORY + 9), history.getFirst().text());
            assertEquals(Settings.MAX_QUERY_HISTORY, bar.combo.getItemCount(), "the list shows the history as it is");
        });
    }

    @Test
    void pickingAnEntryWithTheKeysRestoresItExactly() throws Throwable {
        edt(() -> {
            history.addAll(List.of(SIMPLE, REGEX, TEXT));
            type("something else", Query.Mode.SIMPLE, false);
            bar.query();

            bar.combo.setSelectedIndex(1);
            assertEquals(REGEX, shown());
            Query q = bar.query();
            assertNotNull(q);
            assertTrue(q.matches("42 FATAL disk gone"));
            assertFalse(q.matches("42 fatal disk gone"), "match case is restored");

            bar.combo.setSelectedIndex(2);
            assertEquals(TEXT, shown());
            assertEquals(List.of(SIMPLE, REGEX, TEXT), history, "picking alone does not reorder the list");
        });
    }

    @Test
    void pickingAnEntryWithTheMouseRestoresItExactly() throws Throwable {
        edt(() -> {
            history.addAll(List.of(SIMPLE, REGEX, TEXT));
            click(1);
            assertEquals(REGEX, shown());
            assertEquals(1, bar.combo.getSelectedIndex(), "the list marks the query shown");

            // changed by hand, then picked again: the entry, not what was changed
            bar.mode.setSelectedItem(Query.Mode.TEXT);
            bar.matchCase.setSelected(false);
            assertEquals(-1, bar.combo.getSelectedIndex());
            click(1);
            assertEquals(REGEX, shown());

            bar.setText("typed");
            click(1);
            assertEquals(REGEX, shown());
            click(2);
            assertEquals(TEXT, shown());
        });
    }

    @Test
    void pickingTheQueryShownDoesNotCompileItAgain() throws Throwable {
        edt(() -> {
            history.add(REGEX);
            click(0);
            Query q = bar.query();
            int before = changes;
            click(0);
            bar.mode.setSelectedItem(Query.Mode.REGEX);
            assertSame(q, bar.query(), "the filter does not scan the file again");
            assertTrue(changes > before);
            bar.matchCase.doClick();
            assertNotSame(q, bar.query());
        });
    }

    @Test
    void whatWasTypedStaysAndIsKeptWhenTheListOpens() throws Throwable {
        edt(() -> {
            history.addAll(List.of(SIMPLE, REGEX));
            click(1);
            bar.mode.setSelectedItem(Query.Mode.TEXT);
            bar.setText("typed by hand");
            QueryEntry typed = new QueryEntry("typed by hand", Query.Mode.TEXT, true, false);

            // the field hands its text to the combo box, as when it loses the focus
            bar.combo.actionPerformed(new ActionEvent(bar.combo.getEditor(), ActionEvent.ACTION_PERFORMED, ""));
            assertEquals(typed, shown());
            assertEquals(List.of(SIMPLE, REGEX), history);

            // an import adds to the history, then the list opens
            history.addFirst(TEXT);
            bar.combo.firePopupMenuWillBecomeVisible();
            assertEquals(typed, shown());
            assertEquals(List.of(typed, TEXT, SIMPLE, REGEX), history, "picking another one would lose it");
            assertEquals(4, bar.combo.getItemCount());

            bar.mode.setSelectedItem(Query.Mode.REGEX);
            bar.setText("(unclosed");
            bar.combo.firePopupMenuWillBecomeVisible();
            assertEquals("(unclosed", bar.field.getText());
            assertEquals(4, history.size(), "an invalid query is not kept");
        });
    }

    @Test
    void remembersTheQueryWhenTheFocusLeavesTheBar() throws Throwable {
        edt(() -> {
            JPanel results = new JPanel();
            type(SIMPLE);
            bar.focusMovedTo(bar.field, panel);
            bar.focusMovedTo(bar.mode, panel);
            bar.focusMovedTo(bar.matchCase, panel);
            assertEquals(List.of(), history, "moving between its controls is still entering the query");

            bar.focusMovedTo(results, panel);
            assertEquals(List.of(SIMPLE), history);

            // the focus comes back and leaves again without a change: still one entry
            bar.focusMovedTo(bar.field, panel);
            bar.focusMovedTo(results, panel);
            type(REGEX);
            bar.focusMovedTo(results, panel);
            assertEquals(List.of(SIMPLE), history, "changed elsewhere, e.g. restored, it was not entered here");
            bar.focusMovedTo(bar.field, panel);
            bar.focusMovedTo(results, panel);
            assertEquals(List.of(REGEX, SIMPLE), history);
        });
    }

    @Test
    void keepsWorkingAfterAThemeSwitch() throws Throwable {
        edt(() -> {
            Themes.apply("Dark");
            SwingUtilities.updateComponentTreeUI(panel);
            assertSame(bar.field, bar.combo.getEditor().getEditorComponent(), "the field with the listeners stays");
            bar.setText("error");
            assertNotNull(bar.query());
            history.add(REGEX);
            click(0);
            assertEquals(REGEX, shown());
        });
    }

    private static String tooltip(JList<Object> list, int index) {
        Rectangle r = list.getCellBounds(index, index);
        return list.getToolTipText(new MouseEvent(list, MouseEvent.MOUSE_MOVED, 0, 0, r.x + 5, r.y + 3, 0, false));
    }

    @Test
    void theListShowsSyntaxAndOptions() throws Throwable {
        edt(() -> {
            assertEquals(Query.Mode.REGEX + " · " + tr("query.history.matchCase"), QueryBar.describe(REGEX));
            assertEquals(Query.Mode.TEXT + " · " + tr("query.history.invert"), QueryBar.describe(INVERTED));
            assertEquals(Query.Mode.SIMPLE.toString(), QueryBar.describe(SIMPLE));

            // wide for the field, but within the widest list even in a wide font (a CI machine's)
            QueryEntry wide = new QueryEntry("^\\d{4}-\\d\\d .*(ERROR|FATAL) .*Refused",
                    Query.Mode.REGEX, true, false);
            history.addAll(List.of(SIMPLE, wide));
            JList<Object> list = list(bar);
            int width = ((QueryBar.EntryComboUI) bar.combo.getUI()).listWidth();
            assertTrue(width > bar.combo.getPreferredSize().width + 100, "wider than the field, for syntax and options");
            list.setSize(width, 200);
            assertNull(tooltip(list, 1), "shown whole");
            list.setSize(width - 40, 200);
            assertEquals(wide.text(), tooltip(list, 1), "cut off");
            assertNull(tooltip(list, 0));

            history.add(new QueryEntry("x".repeat(500), Query.Mode.TEXT, false, false));
            assertEquals(UIScale.scale(QueryBar.EntryComboUI.MAX_LIST_WIDTH),
                    ((QueryBar.EntryComboUI) bar.combo.getUI()).listWidth());
            list.setSize(400, 200);
            @SuppressWarnings("unchecked")
            ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) bar.combo.getRenderer();
            Component plain = renderer.getListCellRendererComponent(list, REGEX, -1, false, false);
            int textOnly = plain.getPreferredSize().width;
            Component row = renderer.getListCellRendererComponent(list, REGEX, 1, true, false);
            assertTrue(row.getPreferredSize().width > textOnly + 20, "room for the options at the right");
            paint(row, 400);
        });
    }

    private static void paint(Component row, int width) {
        row.setSize(width, row.getPreferredSize().height);
        BufferedImage img = new BufferedImage(width, row.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        row.paint(g);
        g.dispose();
    }

    // ------------------------------------------------------------------ saved filters

    @Test
    void theFilterListHoldsOnlyWhatWasSaved() throws Throwable {
        edt(() -> {
            invert.setSelected(true);
            filter.setText("timeout");
            assertNotNull(filter.query());
            filter.remember();
            filter.combo.firePopupMenuWillBecomeVisible();
            filter.focusMovedTo(new JPanel(), new JPanel());
            assertEquals(List.of(), saved, "used is not saved");

            // an empty list says how to save one; picking that leaves the query as it is
            assertEquals(1, filter.combo.getItemCount());
            assertEquals(new QueryBar.Empty("None saved yet"), filter.combo.getItemAt(0));
            click(filter, 0);
            assertEquals(new QueryEntry("timeout", Query.Mode.SIMPLE, false, true), shown(filter));

            saved.add(new SavedFilter(SIMPLE));
            filter.listChanged();
            assertEquals(1, filter.combo.getItemCount());
            assertEquals(new SavedFilter(SIMPLE), filter.combo.getItemAt(0));
        });
    }

    @Test
    void pickingASavedFilterRestoresItExactly() throws Throwable {
        edt(() -> {
            QueryEntry errors = new QueryEntry("(ERROR|FATAL)", Query.Mode.REGEX, true, true);
            saved.addAll(List.of(new SavedFilter("Errors", errors), new SavedFilter(SIMPLE)));
            filter.setText("typed");
            filter.combo.setSelectedIndex(0);
            assertEquals(errors, shown(filter));
            assertTrue(invert.isSelected(), "invert is part of the filter");
            click(filter, 1);
            assertEquals(SIMPLE, shown(filter));
            assertFalse(invert.isSelected());
            assertEquals(1, filter.combo.getSelectedIndex(), "the list marks the filter in use");
            filter.use(errors);
            assertEquals(errors, shown(filter));
            assertEquals(0, filter.combo.getSelectedIndex());
        });
    }

    @Test
    void theListShowsNamesBeforeQueries() throws Throwable {
        edt(() -> {
            QueryEntry q = new QueryEntry("(ERROR|FATAL) .*Connection(Refused|Reset)Exception", Query.Mode.REGEX,
                    false, true);
            SavedFilter named = new SavedFilter("Connections", q);
            saved.addAll(List.of(named, new SavedFilter(new QueryEntry("<html><b>bold", Query.Mode.TEXT, false, false))));
            JList<Object> list = list(filter);
            @SuppressWarnings("unchecked")
            ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) filter.combo.getRenderer();
            JComponent row = (JComponent) renderer.getListCellRendererComponent(list, named, 0, false, false);
            int withName = row.getPreferredSize().width;
            JComponent unnamed = (JComponent) renderer.getListCellRendererComponent(list, new SavedFilter(q), 0, false,
                    false);
            assertTrue(withName > unnamed.getPreferredSize().width + 40, "the name, then the query");
            row = (JComponent) renderer.getListCellRendererComponent(list, named, 0, false, false);
            paint(row, 300);
            assertEquals("Connections", ((javax.swing.JLabel) row).getText());

            int width = ((QueryBar.EntryComboUI) filter.combo.getUI()).listWidth();
            list.setSize(width, 200);
            assertNull(tooltip(list, 0));
            list.setSize(width - 60, 200);
            assertEquals("Connections – " + q.text(), tooltip(list, 0));

            JComponent markup = (JComponent) renderer.getListCellRendererComponent(list, saved.get(1), 1, false,
                    false);
            assertNull(markup.getClientProperty("html"), "a query is shown as text, never as markup");
        });
    }

    @Test
    void aRightClickOpensTheMenuOfTheEntryInsteadOfPickingIt() throws Throwable {
        edt(() -> {
            List<Integer> asked = new ArrayList<>();
            filter.entryMenu(i -> {
                asked.add(i);
                return null;
            });
            rightClick(filter, 0);
            assertEquals(List.of(), asked, "not for what an empty list shows");

            saved.addAll(List.of(new SavedFilter(SIMPLE), new SavedFilter(REGEX)));
            filter.listChanged();
            filter.setText("typed");
            rightClick(filter, 1);
            assertEquals(List.of(1), asked);
            assertEquals("typed", filter.field.getText(), "the right button does not pick");
            click(filter, 1);
            assertEquals(REGEX, shown(filter));
        });
    }

    @Test
    void deleteInTheFieldStillDeletesWhileTheListIsClosed() throws Throwable {
        edt(() -> {
            List<Integer> removed = new ArrayList<>();
            KeyStroke delete = KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0);
            filter.bindToMarkedEntry(delete, "removeEntry", removed::add);
            saved.add(new SavedFilter(SIMPLE));
            filter.setText("abc");
            filter.field.setCaretPosition(1);
            assertEquals(-1, filter.markedEntry());
            Action a = filter.field.getActionMap().get(filter.field.getInputMap(JComponent.WHEN_FOCUSED).get(delete));
            a.actionPerformed(new ActionEvent(filter.field, ActionEvent.ACTION_PERFORMED, ""));
            assertEquals("ac", filter.field.getText());
            assertEquals(List.of(), removed);
        });
    }
}
