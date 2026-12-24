package de.pkmd.tailor.ui;

import de.pkmd.tailor.settings.Settings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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

    /** Counts the lines read from it: laying out a line reads it. */
    private record Counting(LineSource of, AtomicInteger reads) implements LineSource {
        @Override
        public long lineCount() {
            return of.lineCount();
        }

        @Override
        public String line(long n) {
            reads.incrementAndGet();
            return of.line(n);
        }
    }

    @Test
    void growthBelowDoesNotLayOutLines() {
        Settings s = new Settings();
        s.wrap = true; // where the last page starts depends on the rows of its lines
        LogView v = view();
        v.setConfig(ViewConfig.from(s));
        v.setFollow(false);
        AtomicInteger reads = new AtomicInteger();
        for (int n = 1; n <= 20; n++) {
            v.setSource(new Counting(LineSource.of(Collections.nCopies(n * 100, LINES.get(1))), reads), false);
        }
        assertEquals(0, v.topLine());
        assertEquals(2000, v.lineCount());
        assertEquals(0, reads.get(), "lines laid out though none came into sight");

        v.setFollow(true);
        assertTrue(v.topLine() > 1900, "following shows the end");
        v.setSource(LineSource.of(LINES), false);
        assertEquals(0, v.topLine(), "a shorter log moves the view back");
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

    /** {@code lines} as if merged from two files: even lines from the first, odd ones from the second. */
    private static LineSource merged(List<String> lines) {
        return new LineSource() {
            @Override
            public long lineCount() {
                return lines.size();
            }

            @Override
            public String line(long n) {
                return lines.get((int) n);
            }

            @Override
            public int origin(long n) {
                return (int) (n % 2);
            }

            @Override
            public long originLine(long n) {
                return n / 2;
            }

            @Override
            public int[] timeStamp(long n, String text) {
                return text.startsWith("2026") ? new int[]{0, 19} : null;
            }
        };
    }

    private static BufferedImage paint(LogView v) {
        BufferedImage img = new BufferedImage(v.getWidth(), v.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            v.paint(g);
        } finally {
            g.dispose();
        }
        return img;
    }

    /** Pixels of {@code color} in the middle row of {@code line}, from {@code x0} to {@code x1}. */
    private static int count(BufferedImage img, LogView v, long line, int x0, int x1, Color color) {
        Rectangle r = v.lineBounds(line);
        int y = r.y + r.height / 2;
        int n = 0;
        for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
            if ((img.getRGB(x, y) & 0xFFFFFF) == (color.getRGB() & 0xFFFFFF)) {
                n++;
            }
        }
        return n;
    }

    @Test
    void mergedLinesShowTheFileTheyComeFrom() {
        ViewConfig cfg = ViewConfig.from(new Settings());
        LogView v = new LogView(cfg);
        v.setSize(900, 400);
        v.setSource(merged(LINES), true);
        BufferedImage img = paint(v);
        Color bg = cfg.background();
        for (int line = 0; line < LINES.size(); line++) {
            int origin = line % 2;
            int textX = v.lineBounds(line).x;
            Color stripe = OriginColors.stripe(origin, bg);
            Color other = OriginColors.stripe(1 - origin, bg);
            assertTrue(count(img, v, line, 0, textX, stripe) >= 3, "stripe of line " + line);
            assertEquals(0, count(img, v, line, 0, img.getWidth(), other), "other stripe in line " + line);
            int tint = count(img, v, line, textX, img.getWidth(), OriginColors.tint(origin, bg));
            if (LINES.get(line).startsWith("2026")) {
                assertTrue(tint > 20, "time stamp of line " + line + " tinted");
            } else {
                assertEquals(0, tint, "line " + line + " has no time stamp");
            }
        }

        LogView plain = view();
        BufferedImage p = paint(plain);
        for (int i = 0; i < 2; i++) {
            assertEquals(0, count(p, plain, 0, 0, p.getWidth(), OriginColors.stripe(i, bg)), "no stripes in files");
            assertEquals(0, count(p, plain, 0, 0, p.getWidth(), OriginColors.tint(i, bg)), "no tints in files");
        }
    }

    @Test
    void linesSortedInLaterTakeTheCurrentLineBookmarksAndSelectionAlong() {
        LogView v = view();
        v.goToLine(3, false);
        v.toggleBookmark(1);
        v.toggleBookmark(4);
        List<String> more = new ArrayList<>(LINES);
        more.add(2, "2026-12-07 10:00:02 INFO  arrived late");
        v.setSource(LineSource.of(more), 2, n -> n + 1);
        assertEquals(4, v.caretLine());
        assertEquals(LINES.get(3), v.source().line(v.caretLine()));
        assertEquals(List.of(1L, 5L), new ArrayList<>(v.bookmarks()));

        // a line that is gone takes the current line to where the change starts
        v.setSource(LineSource.of(more), 2, n -> n == 4 ? -1 : n);
        assertEquals(2, v.caretLine());

        paint(v);
        drag(v, 3, 0, 4, 40);
        v.setSource(LineSource.of(more), 3, n -> n + 1 < more.size() ? n + 1 : -1);
        assertEquals(4, v.selectionStart().line());
        assertEquals(5, v.selectionEnd().line());
    }
}
