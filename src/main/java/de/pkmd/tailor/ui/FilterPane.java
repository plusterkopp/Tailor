package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.FilterState;
import de.pkmd.tailor.settings.QueryEntry;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static de.pkmd.tailor.Messages.tr;

/**
 * The filter pane below the tabs. Its query belongs to the window, so it stays as it is when
 * switching tabs; the list below shows the matching lines of the selected tab's file. The list at
 * the query holds the saved filters, see {@link SavedFilters}.
 */
final class FilterPane extends JPanel {

    private final MainFrame owner;
    private final QueryBar query;
    private final SavedFilters saved;
    private final JCheckBox invert = new JCheckBox(tr("filter.invert"));
    private final JLabel status = new JLabel(" ");
    private final JLabel noTab = new JLabel(tr("filter.noFile"), SwingConstants.CENTER);
    private LogTab shown;
    private Component center;

    /** @param saveKey the shortcut that saves the filter in use */
    FilterPane(MainFrame owner, KeyStroke saveKey) {
        super(new BorderLayout());
        this.owner = owner;
        query = QueryBar.withSavedFilters(owner.settings().savedFilters, tr("filter.placeholder"), invert,
                tr("filters.none"));
        saved = new SavedFilters(owner.settings().savedFilters, query, this, saveKey);
        saved.beforeUse(() -> owner.setFilterVisible(true));
        noTab.setForeground(UIManager.getColor("Label.disabledForeground"));

        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.X_AXIS));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, UIManager.getColor("Separator.foreground")),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)));
        query.addTo(bar, tr("filter.label") + " ");
        bar.add(Box.createHorizontalStrut(6));
        bar.add(invert);
        bar.add(Box.createHorizontalStrut(4));
        bar.add(saved.star);
        bar.add(Box.createHorizontalStrut(10));
        bar.add(query.error);
        bar.add(status);
        bar.add(Box.createHorizontalGlue());
        JButton close = new JButton("✕");
        close.putClientProperty("JButton.buttonType", "toolBarButton");
        close.setToolTipText(tr("filter.close.tip"));
        close.addActionListener(e -> owner.setFilterVisible(false));
        bar.add(close);
        invert.setToolTipText(tr("filter.invert.tip"));
        add(bar, BorderLayout.NORTH);
        setCenter(noTab);

        query.onChange(() -> {
            apply();
            saved.update();
        });
        query.bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "toResults", () -> {
            if (shown != null) {
                shown.results().view().requestFocusInWindow();
            }
        });
        query.bindWhenListClosed(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "toList", () -> {
            if (shown != null) {
                shown.results().view().requestFocusInWindow();
            }
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "hide");
        getActionMap().put("hide", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                owner.setFilterVisible(false);
            }
        });
    }

    /**
     * Takes a new theme over where FlatLaf, which updates only what is in a window, does not: this
     * pane while it is hidden, the results of the tabs it does not show, the note for no tab.
     */
    void updateUIOutOfSight(List<LogTab> tabs) {
        List<JComponent> parts = new ArrayList<>(List.of(this, noTab));
        for (LogTab t : tabs) {
            parts.add(t.results().pane());
        }
        for (JComponent c : parts) {
            if (c.getParent() == null) {
                SwingUtilities.updateComponentTreeUI(c);
            }
        }
    }

    /** Shows the results of {@code tab} (null: none), bringing them up to date with the query. */
    void show(LogTab tab) {
        if (shown != null && shown != tab) {
            shown.results().onStatus(() -> { });
        }
        shown = tab;
        if (tab == null) {
            setCenter(noTab);
            status.setText(" ");
            return;
        }
        FilterResults r = tab.results();
        r.onStatus(() -> status.setText(r.status()));
        setCenter(r.pane());
        r.setQuery(query.query(), invert.isSelected());
        status.setText(r.status());
    }

    /** The selected tab's file grew. */
    void tabGrew(LogTab tab) {
        if (tab == shown) {
            tab.results().update();
        }
    }

    void focusQuery() {
        query.focus();
    }

    SavedFilters savedFilters() {
        return saved;
    }

    /**
     * Filters for the literal {@code text}, e.g. a selection: as Text, or quoted in a Regex query;
     * not inverted.
     */
    void filterFor(String text) {
        boolean regex = query.mode.getSelectedItem() == Query.Mode.REGEX;
        query.use(new QueryEntry(regex ? Pattern.quote(text) : text, regex ? Query.Mode.REGEX : Query.Mode.TEXT,
                query.matchCase.isSelected(), false));
    }

    boolean hasFocus(Component c) {
        return c != null && isAncestorOf(c);
    }

    private void apply() {
        if (shown != null) {
            shown.results().setQuery(query.query(), invert.isSelected());
        }
    }

    private void setCenter(JComponent c) {
        if (center == c) {
            return;
        }
        if (center != null) {
            remove(center);
        }
        center = c;
        add(c, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    // ------------------------------------------------------------------ state

    void restore(FilterState s) {
        query.mode.setSelectedItem(Query.Mode.parse(s.mode));
        query.matchCase.setSelected(s.matchCase);
        invert.setSelected(s.invert);
        query.setText(s.text);
        query.query(); // compile now rather than after the debounce delay
    }

    void store(FilterState s) {
        String t = query.text();
        s.text = t.isEmpty() ? null : t;
        s.mode = ((Query.Mode) query.mode.getSelectedItem()).name();
        s.matchCase = query.matchCase.isSelected();
        s.invert = invert.isSelected();
    }
}
