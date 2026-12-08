package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.SavedFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static de.pkmd.tailor.Messages.tr;
import static de.pkmd.tailor.Messages.trn;
import static de.pkmd.tailor.ui.QueryBarTest.edt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedFiltersDialogTest {

    private static final SavedFilter ERRORS = new SavedFilter("Errors",
            new QueryEntry("(ERROR|FATAL)", Query.Mode.REGEX, true, false));
    private static final SavedFilter QUIET = new SavedFilter(new QueryEntry("heartbeat", Query.Mode.TEXT, false, true));
    private static final SavedFilter SLOW = new SavedFilter("Slow", new QueryEntry("took * ms", Query.Mode.SIMPLE, false,
            false));

    private final List<String> asked = new ArrayList<>();
    private boolean confirm = true;
    private SavedFiltersDialog.Editor editor;

    @BeforeEach
    void setUp() throws Throwable {
        edt(() -> {
            Themes.apply("Light");
            editor = new SavedFiltersDialog.Editor(List.of(ERRORS, QUIET, SLOW), "Ctrl+S");
            editor.confirm = q -> {
                asked.add(q);
                return confirm;
            };
        });
    }

    @AfterEach
    void restoreTheme() throws Throwable {
        edt(() -> Themes.apply("Light"));
    }

    private static JMenuItem item(JPopupMenu m, String text) {
        return Arrays.stream(m.getComponents()).filter(c -> c instanceof JMenuItem it && text.equals(it.getText()))
                .map(c -> (JMenuItem) c).findFirst().orElseThrow();
    }

    @Test
    void editsTheSelectedFilter() throws Throwable {
        edt(() -> {
            assertEquals(0, editor.list.getSelectedIndex());
            assertEquals("Errors", editor.name.getText());
            assertEquals("(ERROR|FATAL)", editor.text.getText());
            assertEquals(Query.Mode.REGEX, editor.mode.getSelectedItem());
            assertTrue(editor.matchCase.isSelected());

            editor.list.setSelectedIndex(1);
            assertEquals("", editor.name.getText());
            assertTrue(editor.invert.isSelected());
            editor.name.setText("Quiet");
            editor.text.setText("heartbeat|keepalive");
            editor.mode.setSelectedItem(Query.Mode.REGEX);
            editor.invert.doClick();
            assertEquals(new SavedFilter("Quiet", new QueryEntry("heartbeat|keepalive", Query.Mode.REGEX, false, false)),
                    editor.filters().get(1));
            assertEquals(List.of(ERRORS, SLOW), List.of(editor.filters().get(0), editor.filters().get(2)));
            assertNull(editor.problem());
        });
    }

    @Test
    void showsWhatKeepsTheFiltersFromBeingTakenOver() throws Throwable {
        edt(() -> {
            editor.list.clearSelection();
            assertFalse(editor.text.isEnabled(), "the form is off without a filter");
            editor.list.setSelectedIndex(0);
            assertTrue(editor.text.isEnabled());
            editor.text.setText("(ERROR|FATAL");
            String invalid = editor.problem();
            assertTrue(invalid != null && !invalid.isBlank());
            assertEquals(invalid, editor.error.getText(), "shown below the filter as it is typed");
            editor.text.setText("(ERROR|FATAL)");
            assertNull(editor.problem());
            assertEquals(" ", editor.error.getText());

            editor.list.setSelectedIndex(1);
            editor.text.setText("");
            editor.list.setSelectedIndex(2);
            assertEquals(tr("filters.empty"), editor.problem());
            assertEquals(1, editor.list.getSelectedIndex(), "the filter with the problem is selected");

            // the same query as another one
            editor.text.setText("took * ms");
            editor.mode.setSelectedItem(Query.Mode.SIMPLE);
            editor.invert.doClick();
            assertEquals(tr("filters.twice", "Slow"), editor.problem());
            assertEquals(2, editor.list.getSelectedIndex());
        });
    }

    @Test
    void deletesSeveralAfterAsking() throws Throwable {
        edt(() -> {
            editor.list.setSelectedIndices(new int[] {0, 2});
            assertFalse(editor.name.isEnabled(), "the form edits one filter");
            assertTrue(editor.delete.isEnabled());
            confirm = false;
            editor.delete.doClick();
            assertEquals(3, editor.filters().size());
            assertEquals(List.of(trn("filters.deleteConfirm", 2, 2)), asked);
            confirm = true;
            item(editor.menu(), tr("common.delete")).doClick();
            assertEquals(List.of(QUIET), editor.filters());
            assertEquals(0, editor.list.getSelectedIndex());
            confirm = false;
            editor.delete.doClick();
            assertEquals(tr("filters.removeConfirm", QUIET.label()), asked.getLast());
            assertEquals(List.of(QUIET), editor.filters());
        });
    }

    @Test
    void movesFiltersUpAndDown() throws Throwable {
        edt(() -> {
            assertFalse(editor.up.isEnabled());
            editor.down.doClick();
            assertEquals(List.of(QUIET, ERRORS, SLOW), editor.filters());
            assertEquals(1, editor.list.getSelectedIndex());
            item(editor.menu(), tr("common.moveDown")).doClick();
            assertEquals(List.of(QUIET, SLOW, ERRORS), editor.filters());
            assertFalse(editor.down.isEnabled());
            editor.up.doClick();
            assertEquals(List.of(QUIET, ERRORS, SLOW), editor.filters());
        });
    }

    @Test
    void newAndDuplicate() throws Throwable {
        edt(() -> {
            editor.duplicate.doClick();
            assertEquals(new SavedFilter(tr("common.copyName", "Errors"), ERRORS.query()), editor.filters().get(1));
            assertEquals(1, editor.list.getSelectedIndex());
            assertEquals(tr("filters.twice", tr("common.copyName", "Errors")), editor.problem());
            editor.text.setText("ERROR");

            editor.addNew();
            assertEquals(5, editor.filters().size());
            assertEquals(4, editor.list.getSelectedIndex());
            assertEquals(tr("filters.empty"), editor.problem());
            editor.text.setText("new one");
            assertNull(editor.problem());
        });
    }

    @Test
    void theMenuUsesTheFilterClicked() throws Throwable {
        edt(() -> {
            List<Integer> used = new ArrayList<>();
            editor.onUse = used::add;
            editor.list.setSelectedIndex(2);
            item(editor.menu(), tr("filters.useFilter")).doClick();
            assertEquals(List.of(2), used);
            editor.list.setSelectedIndices(new int[] {0, 1});
            assertFalse(item(editor.menu(), tr("filters.useFilter")).isEnabled());
            assertFalse(item(editor.menu(), tr("common.duplicate")).isEnabled());
        });
    }
}
