package de.pkmd.tailor.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.UIManager;
import javax.swing.plaf.UIResource;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileTabsTest {

    private static final String LONG = "application-server-cluster-node-07-2026-11-30.log";

    private FileTabs tabs;

    @BeforeEach
    void setUp() {
        Themes.apply("Light");
        tabs = new FileTabs();
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, true);
        tabs.addTab("a.log", new JPanel());
        tabs.addTab(LONG, new JPanel());
        tabs.setTabPlacement(JTabbedPane.LEFT);
        tabs.setSize(900, 400);
        tabs.doLayout();
    }

    @AfterAll
    static void restore() {
        Themes.apply("Light");
    }

    private void layout() {
        tabs.invalidate();
        tabs.validate();
        tabs.doLayout();
    }

    /** A left mouse button event at the height of the second tab. */
    private MouseEvent mouse(int id, int x, int clicks) {
        Rectangle second = tabs.getBoundsAt(1);
        return new MouseEvent(tabs, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x,
                second.y + second.height / 2, clicks, false, MouseEvent.BUTTON1);
    }

    private String tip(int tab) {
        Rectangle r = tabs.getBoundsAt(tab);
        return tabs.getToolTipText(new MouseEvent(tabs, MouseEvent.MOUSE_MOVED, 0, 0, r.x + 10, r.y + r.height / 2, 0,
                false));
    }

    @Test
    void sideTabsCanBeNarrowerThanTheirTitlesAndShowThemAsTooltips() {
        int full = tabs.getBoundsAt(1).width;
        assertNull(tip(0));
        assertNull(tip(1));
        tabs.setSideWidth(120);
        layout();
        assertEquals(UIScale.scale(120), tabs.getBoundsAt(1).width, 1);
        assertTrue(tabs.getBoundsAt(1).width < full);
        assertEquals(LONG, tip(1));
        assertNull(tip(0));
        assertEquals(FlatClientProperties.TABBED_PANE_ALIGN_LEADING,
                tabs.getClientProperty(FlatClientProperties.TABBED_PANE_TAB_ALIGNMENT));
    }

    @Test
    void theInnerEdgeCanBeDraggedAndDoubleClicked() {
        List<Integer> changes = new ArrayList<>();
        tabs.onSideWidthChanged(changes::add);
        tabs.setSelectedIndex(0);
        Rectangle r = tabs.getBoundsAt(0);
        int edge = r.x + r.width - 1;
        tabs.dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, edge, 1));
        tabs.dispatchEvent(mouse(MouseEvent.MOUSE_DRAGGED, edge - UIScale.scale(150), 1));
        tabs.dispatchEvent(mouse(MouseEvent.MOUSE_RELEASED, edge - UIScale.scale(150), 1));
        assertEquals(0, tabs.getSelectedIndex(), "grabbing the edge next to the second tab does not select it");
        assertEquals(1, changes.size());
        int width = changes.getFirst();
        assertEquals(UIScale.unscale(r.width) - 150, width, 2);
        assertEquals(width, tabs.sideWidth());
        layout();
        Rectangle narrow = tabs.getBoundsAt(0);
        tabs.dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, narrow.x + narrow.width - 1, 2));
        assertEquals(0, tabs.sideWidth());
        assertEquals(List.of(width, 0), changes);
    }

    @Test
    void lowTabsAndASmallerFontNeedLessSpace() {
        Rectangle normal = tabs.getBoundsAt(1);
        tabs.setTitles(null, 0);
        layout();
        assertEquals(normal, tabs.getBoundsAt(1), "the theme's height");
        assertEquals(UIScale.scale(32), normal.height);

        tabs.setTitles(null, 20);
        layout();
        Rectangle low = tabs.getBoundsAt(1);
        assertTrue(low.height < normal.height, low.height + " < " + normal.height);
        assertEquals(normal.width - UIScale.scale(2 * 6), low.width, 1, "less space left and right");
        int needed = tabs.getFontMetrics(tabs.getFont()).getHeight() + UIScale.scale(4);
        assertEquals(Math.max(UIScale.scale(20), needed), low.height, 1, "not lower than the title needs");

        tabs.setTitles(FileTabs.titleFont(null, tabs.getFont().getSize() - 2), 20);
        layout();
        Rectangle small = tabs.getBoundsAt(1);
        assertTrue(small.height <= low.height);
        assertTrue(small.width < low.width);
    }

    @Test
    void titleFontsFallBackToTheThemes() {
        Font theme = UIManager.getFont("TabbedPane.font");
        assertNull(FileTabs.titleFont(null, 0));
        assertNull(FileTabs.titleFont("No Such Font 4711", 0));
        Font f = FileTabs.titleFont("No Such Font 4711", 10);
        assertEquals(theme.getFamily(), f.getFamily());
        assertEquals(10, f.getSize());
        assertFalse(f instanceof UIResource, "a change of theme keeps it");
        tabs.setTitles(f, 7);
        assertEquals(f, tabs.getFont());
        tabs.setTitles(null, 7);
        assertEquals(theme, tabs.getFont());
    }

    @Test
    void tabsOnTopAreNeverShortened() {
        tabs.setSideWidth(120);
        tabs.setTabPlacement(JTabbedPane.TOP);
        layout();
        assertNull(tabs.getClientProperty(FlatClientProperties.TABBED_PANE_MAXIMUM_TAB_WIDTH));
        assertEquals(120, tabs.sideWidth());
        tabs.setTabPlacement(JTabbedPane.RIGHT);
        assertEquals(120, tabs.getClientProperty(FlatClientProperties.TABBED_PANE_MAXIMUM_TAB_WIDTH));
    }
}
