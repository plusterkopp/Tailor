package de.pkmd.tailor.ui;

import javax.swing.JPanel;
import javax.swing.JScrollBar;
import java.awt.BorderLayout;

/**
 * A {@link LogView} with scrollbars. The vertical scrollbar counts logical lines, in steps of
 * {@value #SUB_STEPS} per line so that it can also move within lines taller than the view (or
 * scaled down if there are too many lines for that). The horizontal one counts pixels of the
 * widest line seen so far.
 */
final class LogViewPane extends JPanel {

    private static final long SCROLL_RANGE = 1_000_000_000L;
    private static final int SUB_STEPS = 1000;

    private final LogView view;
    private final JScrollBar vbar = new JScrollBar(JScrollBar.VERTICAL);
    private final JScrollBar hbar = new JScrollBar(JScrollBar.HORIZONTAL);
    private boolean adjusting;
    /** Scrollbar units per line. */
    private double unitsPerLine = 1;
    /** Pixels per horizontal scrollbar unit. */
    private double hScale = 1;

    LogViewPane(LogView view) {
        super(new BorderLayout());
        this.view = view;
        add(view, BorderLayout.CENTER);
        add(vbar, BorderLayout.EAST);
        add(hbar, BorderLayout.SOUTH);
        hbar.setVisible(false);
        vbar.addAdjustmentListener(e -> {
            if (adjusting) {
                return;
            }
            int v = vbar.getValue();
            if (v + vbar.getVisibleAmount() >= vbar.getMaximum()) {
                view.scrollToEnd();
            } else {
                view.scrollToPosition(v / unitsPerLine);
            }
        });
        hbar.addAdjustmentListener(e -> {
            if (!adjusting) {
                view.setXOffset(hbar.getValue() * hScale);
            }
        });
        view.addChangeListener(this::sync);
    }

    LogView view() {
        return view;
    }

    void sync() {
        adjusting = true;
        try {
            long n = view.lineCount();
            unitsPerLine = n <= SCROLL_RANGE / SUB_STEPS ? SUB_STEPS : 1.0 / (n / SCROLL_RANGE + 1);
            int max = (int) Math.ceil(n * unitsPerLine);
            int extent = (int) Math.max(1, Math.round(view.visibleLines() * unitsPerLine));
            int value = (int) Math.round(view.topPosition() * unitsPerLine);
            if (view.isFollow()) {
                value = Math.max(0, max - extent);
            }
            vbar.setValues(value, extent, 0, Math.max(max, value + extent));
            vbar.setUnitIncrement((int) Math.max(1, Math.round(unitsPerLine)));
            vbar.setBlockIncrement((int) Math.max(1, extent - Math.round(unitsPerLine)));

            double width = view.maxLineWidth() + 24;
            double visible = view.textAreaWidth();
            boolean needH = !view.config().wrap() && width > visible;
            if (hbar.isVisible() != needH) {
                hbar.setVisible(needH);
                revalidate();
            }
            if (needH) {
                hScale = Math.max(1, width / SCROLL_RANGE);
                hbar.setValues((int) (view.xOffset() / hScale), (int) Math.max(1, visible / hScale), 0,
                        (int) (width / hScale));
                hbar.setUnitIncrement((int) Math.max(1, 16 / hScale));
                hbar.setBlockIncrement((int) Math.max(1, (visible - 32) / hScale));
            }
        } finally {
            adjusting = false;
        }
    }
}
