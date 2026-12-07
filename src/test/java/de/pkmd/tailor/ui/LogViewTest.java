package de.pkmd.tailor.ui;

import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogViewTest {

    private static final List<String> LINES = List.of(
            "2026-12-07 10:00:01 INFO  service started",
            "2026-12-07 10:00:02 WARN  disk almost full",
            "2026-12-07 10:00:03 ERROR request failed",
            "\tat de.pkmd.Service.handle(Service.java:42)",
            "2026-12-07 10:00:04 INFO  request done");
    private static final String NL = System.lineSeparator();

    @BeforeAll
    static void theme() {
        Themes.apply("Light");
    }

    /** A view of {@link #LINES}, painted once so that it knows where its lines are. */
    private static LogView view() {
        LogView v = new LogView(ViewConfig.from(new Settings()));
        v.setSize(900, 400);
        v.setSource(LineSource.of(LINES), true);
        BufferedImage img = new BufferedImage(v.getWidth(), v.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            v.paint(g);
        } finally {
            g.dispose();
        }
        return v;
    }

    private static String lines(int from, int to) {
        return String.join(NL, LINES.subList(from, to + 1));
    }

    /** Runs what {@code modifiers}+{@code key} is bound to, as if it was pressed in the view. */
    private static void key(LogView v, int key, int modifiers) {
        Object name = v.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, modifiers));
        assertNotNull(name, "no binding for key " + key + " with " + modifiers);
        v.getActionMap().get(name).actionPerformed(new ActionEvent(v, ActionEvent.ACTION_PERFORMED, name.toString()));
    }

    /** A mouse event {@code x} pixels into the text of {@code line}, in the middle of its first row. */
    private static void mouse(LogView v, int id, long line, int x, int modifiers, int button, boolean popupTrigger) {
        Rectangle r = v.lineBounds(line);
        assertNotNull(r, "line " + line + " in sight");
        v.dispatchEvent(new MouseEvent(v, id, System.currentTimeMillis(), modifiers, r.x + x,
                r.y + Math.min(r.height, 10) / 2, 1, popupTrigger, button));
    }

    private static void drag(LogView v, long fromLine, int fromX, long toLine, int toX) {
        mouse(v, MouseEvent.MOUSE_PRESSED, fromLine, fromX, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1, false);
        mouse(v, MouseEvent.MOUSE_DRAGGED, toLine, toX, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.NOBUTTON, false);
        mouse(v, MouseEvent.MOUSE_RELEASED, toLine, toX, 0, MouseEvent.BUTTON1, false);
    }

    @Test
    void copiesTheWholeLinesOfASelection() {
        LogView v = view();
        drag(v, 1, 60, 2, 40);
        assertTrue(v.selectionStart().col() > 0, "starts within line 1: " + v.selectionStart());
        assertTrue(v.selectionEnd().col() < LINES.get(2).length(), "ends within line 2: " + v.selectionEnd());
        assertEquals(lines(1, 2), v.selectedLines());
        assertTrue(lines(1, 2).contains(v.selectedText()) && !v.selectedText().equals(lines(1, 2)), v.selectedText());
    }

    @Test
    void aSelectionEndingAtTheStartOfALineLeavesItOut() {
        LogView v = view();
        drag(v, 1, 60, 3, 0);
        assertEquals(new LogView.Pos(3, 0), v.selectionEnd());
        assertEquals(lines(1, 2), v.selectedLines(), "nothing of line 3 is selected");
    }

    @Test
    void withoutASelectionTheCurrentLineIsCopied() {
        LogView v = view();
        assertNull(v.selectedLines(), "no current line yet");
        v.goToLine(2, false);
        assertEquals(LINES.get(2), v.selectedLines());
        assertEquals(LINES.get(2), v.selectedText());
    }

    @Test
    void shiftWithTheKeysThatMoveTheCurrentLineSelectsWholeLines() {
        LogView v = view();
        v.goToLine(1, false);
        key(v, KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(2, v.caretLine());
        assertEquals(new LogView.Pos(1, 0), v.selectionStart());
        assertEquals(new LogView.Pos(2, LINES.get(2).length()), v.selectionEnd());
        assertEquals(lines(1, 2), v.selectedText());
        assertEquals(lines(1, 2), v.selectedLines());

        key(v, KeyEvent.VK_UP, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(1, v.caretLine());
        assertEquals(LINES.get(1), v.selectedText(), "back to the line it started from, whole");
        key(v, KeyEvent.VK_UP, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(0, v.caretLine());
        assertEquals(lines(0, 1), v.selectedText(), "upwards from the line it started from");

        key(v, KeyEvent.VK_END, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(4, v.caretLine());
        assertEquals(lines(1, 4), v.selectedText());
        key(v, KeyEvent.VK_HOME, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(lines(0, 1), v.selectedText());
        key(v, KeyEvent.VK_PAGE_DOWN, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(4, v.caretLine());
        assertEquals(lines(1, 4), v.selectedText());

        key(v, KeyEvent.VK_UP, 0);
        assertFalse(v.hasSelection(), "moving without Shift ends the selection");
        assertEquals(3, v.caretLine());
    }

    @Test
    void shiftClickAfterMovingWithTheKeysSelectsFromTheCurrentLine() {
        LogView v = view();
        v.goToLine(3, false);
        mouse(v, MouseEvent.MOUSE_PRESSED, 1, 60, InputEvent.SHIFT_DOWN_MASK | InputEvent.BUTTON1_DOWN_MASK,
                MouseEvent.BUTTON1, false);
        assertEquals(1, v.selectionStart().line());
        assertTrue(v.selectionStart().col() > 0);
        assertEquals(new LogView.Pos(3, LINES.get(3).length()), v.selectionEnd(), "the current line whole");
        assertEquals(lines(1, 3), v.selectedLines());
    }

    @Test
    void aRightClickOutsideTheSelectionMakesTheClickedLineCurrent() {
        LogView v = view();
        List<LogView> asked = new ArrayList<>();
        v.setContextMenu(view -> {
            asked.add(view);
            return null;
        });
        v.goToLine(0, false);
        key(v, KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);

        // Linux and macOS: on pressing the button
        mouse(v, MouseEvent.MOUSE_PRESSED, 1, 5, InputEvent.BUTTON3_DOWN_MASK, MouseEvent.BUTTON3, true);
        assertEquals(List.of(v), asked);
        assertEquals(lines(0, 1), v.selectedText(), "inside the selection: it stays");
        mouse(v, MouseEvent.MOUSE_RELEASED, 1, 5, 0, MouseEvent.BUTTON3, false);
        assertEquals(1, asked.size());

        // Windows: on releasing it
        mouse(v, MouseEvent.MOUSE_PRESSED, 3, 5, InputEvent.BUTTON3_DOWN_MASK, MouseEvent.BUTTON3, false);
        assertTrue(v.hasSelection(), "not yet on pressing");
        mouse(v, MouseEvent.MOUSE_RELEASED, 3, 5, 0, MouseEvent.BUTTON3, true);
        assertEquals(2, asked.size());
        assertFalse(v.hasSelection());
        assertEquals(3, v.caretLine());
        assertEquals(LINES.get(3), v.selectedLines());
    }

    @Test
    void theContextMenuKeysAskForTheMenu() {
        LogView v = view();
        List<LogView> asked = new ArrayList<>();
        v.setContextMenu(view -> {
            asked.add(view);
            return null;
        });
        v.goToLine(2, false);
        key(v, KeyEvent.VK_CONTEXT_MENU, 0);
        key(v, KeyEvent.VK_F10, InputEvent.SHIFT_DOWN_MASK);
        assertEquals(List.of(v, v), asked);
        assertEquals(2, v.caretLine());
        assertNull(v.lineBounds(LINES.size()), "no such line");
    }

    @Test
    void aSelectionBeyondTheLinesIsCutToThem() {
        LogView v = view();
        v.goToLine(3, false);
        key(v, KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);
        // in the filter pane, an unfinished last line that turns out not to match goes away again
        v.setSource(LineSource.of(LINES.subList(0, 4)), false);
        assertEquals(LINES.get(3), v.selectedText());
        assertEquals(LINES.get(3), v.selectedLines());
    }
}
