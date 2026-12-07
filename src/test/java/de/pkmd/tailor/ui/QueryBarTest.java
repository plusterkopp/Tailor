package de.pkmd.tailor.ui;

import com.formdev.flatlaf.util.UIScale;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JCheckBox;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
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
    private static final QueryEntry INVERTED = new QueryEntry("heartbeat", Query.Mode.TEXT, false, true);
    private static final QueryEntry SIMPLE = new QueryEntry("timeout -retry", Query.Mode.SIMPLE, false, false);

    private final List<QueryEntry> history = new ArrayList<>();
    private JCheckBox invert;
    private QueryBar bar;
    private JPanel panel;
    private int changes;

    @BeforeEach
    void setUp() throws Throwable {
        edt(() -> {
            Themes.apply("Light");
            invert = new JCheckBox("Invert");
            bar = new QueryBar(history, "Filter", invert);
            bar.onChange(() -> changes++);
            panel = new JPanel();
            bar.addTo(panel, "Filter:");
            panel.add(invert);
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
    private static void edt(Runnable r) throws Throwable {
        try {
            SwingUtilities.invokeAndWait(r);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void type(String text, Query.Mode mode, boolean matchCase, boolean inverted) {
        bar.mode.setSelectedItem(mode);
        bar.matchCase.setSelected(matchCase);
        invert.setSelected(inverted);
        bar.setText(text);
    }

    private void type(QueryEntry e) {
        type(e.text(), e.mode(), e.matchCase(), e.invert());
    }

    /** What the bar holds now, as an entry of the history would. */
    private QueryEntry shown() {
        return new QueryEntry(bar.field.getText(), (Query.Mode) bar.mode.getSelectedItem(),
                bar.matchCase.isSelected(), invert.isSelected());
    }

    /**
     * Clicks entry {@code index} in the history list: the list's own mouse listeners, among them
     * that of BasicComboPopup, get the release. Dispatching the event would ask the toolkit for
     * the menu shortcut key, which fails without a screen.
     */
    private void click(int index) {
        ComboPopup popup = (ComboPopup) bar.combo.getUI().getAccessibleChild(bar.combo, 0);
        JList<Object> list = popup.getList();
        list.setSelectedIndex(index);
        MouseEvent release = new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
                InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, MouseEvent.BUTTON1);
        for (MouseListener l : list.getMouseListeners()) {
            l.mouseReleased(release);
        }
    }

    @Test
    void remembersTheQueryWithItsSyntaxAndOptions() throws Throwable {
        edt(() -> {
            type(REGEX);
            bar.remember();
            type(INVERTED);
            bar.remember();
            assertEquals(List.of(INVERTED, REGEX), history);
        });
    }

    @Test
    void theSameTextWithOtherOptionsIsAnotherQuery() throws Throwable {
        edt(() -> {
            type("error", Query.Mode.SIMPLE, false, false);
            bar.remember();
            type("error", Query.Mode.REGEX, false, false);
            bar.remember();
            type("error", Query.Mode.REGEX, true, false);
            bar.remember();
            type("error", Query.Mode.SIMPLE, false, false);
            bar.remember();
            assertEquals(List.of(new QueryEntry("error", Query.Mode.SIMPLE, false, false),
                    new QueryEntry("error", Query.Mode.REGEX, true, false),
                    new QueryEntry("error", Query.Mode.REGEX, false, false)), history, "used again, it moves to the top");
        });
    }

    @Test
    void leavesOutEmptyAndInvalidQueries() throws Throwable {
        edt(() -> {
            type("", Query.Mode.SIMPLE, false, false);
            bar.remember();
            type("   ", Query.Mode.TEXT, false, false);
            bar.remember();
            type("(ERROR|WARN", Query.Mode.REGEX, false, false);
            bar.remember();
            assertEquals(List.of(), history);
            assertNull(bar.query());
        });
    }

    @Test
    void keepsTheMostRecentQueries() throws Throwable {
        edt(() -> {
            for (int i = 0; i < Settings.MAX_QUERY_HISTORY + 10; i++) {
                type("query " + i, Query.Mode.SIMPLE, false, false);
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
            history.addAll(List.of(SIMPLE, REGEX, INVERTED));
            type("something else", Query.Mode.SIMPLE, false, false);
            bar.query();

            bar.combo.setSelectedIndex(1);
            assertEquals(REGEX, shown());
            Query q = bar.query();
            assertNotNull(q);
            assertTrue(q.matches("42 FATAL disk gone"));
            assertFalse(q.matches("42 fatal disk gone"), "match case is restored");

            bar.combo.setSelectedIndex(2);
            assertEquals(INVERTED, shown());
            assertEquals(List.of(SIMPLE, REGEX, INVERTED), history, "picking alone does not reorder the list");
        });
    }

    @Test
    void pickingAnEntryWithTheMouseRestoresItExactly() throws Throwable {
        edt(() -> {
            history.addAll(List.of(SIMPLE, REGEX, INVERTED));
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
            assertEquals(INVERTED, shown());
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
            history.addFirst(INVERTED);
            bar.combo.firePopupMenuWillBecomeVisible();
            assertEquals(typed, shown());
            assertEquals(List.of(typed, INVERTED, SIMPLE, REGEX), history, "picking another one would lose it");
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
            bar.focusMovedTo(invert, panel);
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

            QueryEntry wide = new QueryEntry("^\\d{4}-\\d\\d-\\d\\d .*(ERROR|FATAL) .*Connection(Refused|Reset)Exception",
                    Query.Mode.REGEX, true, false);
            history.addAll(List.of(SIMPLE, wide));
            ComboPopup popup = (ComboPopup) bar.combo.getUI().getAccessibleChild(bar.combo, 0);
            JList<Object> list = popup.getList();
            int width = ((QueryBar.HistoryComboUI) bar.combo.getUI()).listWidth();
            assertTrue(width > bar.combo.getPreferredSize().width + 100, "wider than the field, for syntax and options");
            list.setSize(width, 200);
            assertNull(tooltip(list, 1), "shown whole");
            list.setSize(width - 40, 200);
            assertEquals(wide.text(), tooltip(list, 1), "cut off");
            assertNull(tooltip(list, 0));

            history.add(new QueryEntry("x".repeat(500), Query.Mode.TEXT, false, false));
            assertEquals(UIScale.scale(QueryBar.HistoryComboUI.MAX_LIST_WIDTH),
                    ((QueryBar.HistoryComboUI) bar.combo.getUI()).listWidth());
            list.setSize(400, 200);
            @SuppressWarnings("unchecked")
            ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) bar.combo.getRenderer();
            Component plain = renderer.getListCellRendererComponent(list, REGEX, -1, false, false);
            int textOnly = plain.getPreferredSize().width;
            Component row = renderer.getListCellRendererComponent(list, REGEX, 1, true, false);
            assertTrue(row.getPreferredSize().width > textOnly + 20, "room for the options at the right");
            row.setSize(400, row.getPreferredSize().height);
            BufferedImage img = new BufferedImage(400, row.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            row.paint(g);
            g.dispose();
        });
    }
}
