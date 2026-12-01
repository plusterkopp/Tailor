package de.pkmd.tailor.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.text.StyleContext;
import java.awt.AWTEvent;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.function.IntConsumer;

/**
 * The tabs of the open files. On the left or right side, titles are left-aligned, and the strip
 * can be made narrower than its longest title by dragging its inner edge; titles that no longer
 * fit are shortened and show the full title as tooltip. Dragging the edge out again, or
 * double-clicking it, fits the strip to the titles. The titles' font and the tabs' height can be
 * set, e.g. a condensed font and low tabs to fit many.
 */
final class FileTabs extends JTabbedPane {

    /** Pixels of the inner edge that can be grabbed (unscaled). */
    private static final int GRIP = 5;
    /** Narrowest tabs on the side (unscaled pixels). */
    private static final int MIN_WIDTH = 72;

    /** Width of the tabs on the side in unscaled pixels; 0 fits them to the titles. */
    private int sideWidth;
    private IntConsumer onSideWidth = w -> { };
    private boolean dragging;
    /** While the edge is dragged: mouse x minus edge x. */
    private int grab;

    FileTabs() {
        super(TOP, SCROLL_TAB_LAYOUT);
        putClientProperty(FlatClientProperties.TABBED_PANE_TAB_ALIGNMENT, FlatClientProperties.TABBED_PANE_ALIGN_LEADING);
        enableEvents(AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK);
        ToolTipManager.sharedInstance().registerComponent(this);
    }

    /** Called with the new side width when the user has changed it. */
    void onSideWidthChanged(IntConsumer listener) {
        onSideWidth = listener;
    }

    /** Width of the tabs when they are on the side, in unscaled pixels; 0 fits them to the titles. */
    void setSideWidth(int width) {
        sideWidth = Math.max(0, width);
        putClientProperty(FlatClientProperties.TABBED_PANE_MAXIMUM_TAB_WIDTH,
                onSide() && sideWidth > 0 ? Math.max(MIN_WIDTH, sideWidth) : null);
    }

    int sideWidth() {
        return sideWidth;
    }

    /**
     * Sets the font of the titles, null for the theme's, and the height of the tabs in unscaled
     * pixels, 0 for the theme's. Tabs are at least as high as their titles need. Lower tabs get less
     * space left and right of the titles too: 12 pixels at 32 high, down to 6 at 20.
     */
    void setTitles(Font font, int height) {
        setFont(font != null ? font : UIManager.getFont("TabbedPane.font"));
        int side = Math.clamp(6 + (height - 20) / 2, 6, 12);
        putClientProperty(FlatClientProperties.TABBED_PANE_TAB_HEIGHT, height > 0 ? height : null);
        putClientProperty(FlatClientProperties.TABBED_PANE_TAB_INSETS, height > 0 ? new Insets(2, side, 2, side) : null);
    }

    /**
     * The font for titles in {@code family}, or in the theme's if null or not installed, and of
     * {@code size}, or of the theme's if 0; null if both are the theme's.
     */
    static Font titleFont(String family, int size) {
        Font theme = UIManager.getFont("TabbedPane.font");
        boolean installed = family != null && ViewConfig.installedFamilies().contains(family);
        if (!installed && size <= 0) {
            return null;
        }
        float s = size > 0 ? size : theme.getSize2D();
        // like the theme's font, the style context's falls back to other fonts for characters it lacks;
        // derived from it, the font is no UIResource, which a change of theme would replace
        Font f = installed ? StyleContext.getDefaultStyleContext().getFont(family, Font.PLAIN, Math.round(s)) : theme;
        return f.deriveFont(s);
    }

    @Override
    public void setTabPlacement(int placement) {
        super.setTabPlacement(placement);
        setSideWidth(sideWidth);
    }

    private boolean onSide() {
        return getTabPlacement() == LEFT || getTabPlacement() == RIGHT;
    }

    /** Bounds of the tabs on the side (they all have the same x and width), or null. */
    private Rectangle sideTab() {
        return onSide() && getTabCount() > 0 ? getBoundsAt(0) : null;
    }

    /** True if {@code x} is on the inner edge of tabs on the side. */
    private boolean onEdge(int x) {
        Rectangle r = sideTab();
        if (r == null) {
            return false;
        }
        int grip = UIScale.scale(GRIP);
        return getTabPlacement() == LEFT ? x >= r.x + r.width - grip && x <= r.x + r.width + 2
                : x >= r.x - 2 && x <= r.x + grip;
    }

    @Override
    protected void processMouseEvent(MouseEvent e) {
        // the edge is handled before the tabbed pane's own listeners, which would select a tab
        if (e.getID() == MouseEvent.MOUSE_PRESSED && SwingUtilities.isLeftMouseButton(e) && onEdge(e.getX())) {
            if (e.getClickCount() == 2) {
                setSideWidth(0);
                onSideWidth.accept(0);
            } else {
                Rectangle r = sideTab();
                grab = e.getX() - (getTabPlacement() == LEFT ? r.x + r.width : r.x);
                dragging = true;
            }
            e.consume();
            return;
        }
        if (dragging && e.getID() == MouseEvent.MOUSE_RELEASED) {
            dragging = false;
            onSideWidth.accept(sideWidth);
            e.consume();
            return;
        }
        super.processMouseEvent(e);
    }

    @Override
    protected void processMouseMotionEvent(MouseEvent e) {
        if (dragging && e.getID() == MouseEvent.MOUSE_DRAGGED) {
            Rectangle r = sideTab();
            if (r != null) {
                int edge = e.getX() - grab;
                int width = getTabPlacement() == LEFT ? edge - r.x : r.x + r.width - edge;
                int widest = 0;
                for (int i = 0; i < getTabCount(); i++) {
                    widest = Math.max(widest, naturalWidth(i));
                }
                // dragged out to where all titles fit: fit to the titles again
                setSideWidth(width >= widest ? 0 : Math.max(MIN_WIDTH, UIScale.unscale(width)));
                revalidate();
            }
            e.consume();
            return;
        }
        if (e.getID() == MouseEvent.MOUSE_MOVED) {
            setCursor(onEdge(e.getX()) ? Cursor.getPredefinedCursor(
                    getTabPlacement() == LEFT ? Cursor.E_RESIZE_CURSOR : Cursor.W_RESIZE_CURSOR) : null);
        }
        super.processMouseMotionEvent(e);
    }

    /** The tab's own tooltip, or its full title if it is shortened. */
    @Override
    public String getToolTipText(MouseEvent e) {
        String tip = super.getToolTipText(e);
        if (tip != null) {
            return tip;
        }
        int i = indexAtLocation(e.getX(), e.getY());
        if (i < 0) {
            return null;
        }
        Rectangle r = getBoundsAt(i);
        return r != null && naturalWidth(i) > r.width ? getTitleAt(i) : null;
    }

    /** Width tab {@code i} would have without a maximum: its title, the insets and the close button. */
    private int naturalWidth(int i) {
        Insets in = getClientProperty(FlatClientProperties.TABBED_PANE_TAB_INSETS) instanceof Insets own ? own
                : UIManager.getInsets("TabbedPane.tabInsets");
        Dimension close = UIManager.getDimension("TabbedPane.closeSize");
        int extra = (in != null ? in.left + in.right : 24)
                + (Boolean.TRUE.equals(getClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE))
                && close != null ? close.width : 0);
        return getFontMetrics(getFont()).stringWidth(getTitleAt(i)) + UIScale.scale(extra);
    }
}
