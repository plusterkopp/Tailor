package de.pkmd.tailor.ui;

import com.formdev.flatlaf.ui.FlatComboBoxUI;
import com.formdev.flatlaf.ui.FlatUIUtils;
import com.formdev.flatlaf.util.UIScale;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.Settings;

import javax.swing.AbstractAction;
import javax.swing.AbstractListModel;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.basic.BasicComboBoxEditor;
import javax.swing.plaf.basic.ComboPopup;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.StringJoiner;

import static de.pkmd.tailor.Messages.tr;

/**
 * Query input shared by the find bar and the filter pane: an editable combo box with the history
 * of the queries used, the syntax (Text / Simple / Regex), "Match case", in the filter "Invert",
 * and live validation.
 * <p>
 * Each history entry keeps the syntax and options it was used with, and the list shows them;
 * picking one restores the query exactly. A query goes into the history once it has been used:
 * when the owner calls {@link #remember()} (Enter, F3, closing the bar, exit), when the list
 * opens, and when the focus leaves the bar for something else, like the results or the log.
 */
final class QueryBar {

    final JComboBox<QueryEntry> combo;
    final JTextField field;
    final JComboBox<Query.Mode> mode = new JComboBox<>(Query.Mode.values());
    final JCheckBox matchCase = new JCheckBox(tr("common.matchCase"));
    /** The filter's "Invert", part of its query; null in the find bar. */
    final JCheckBox invert;
    final JLabel error = new JLabel();
    private final List<QueryEntry> history;
    private final HistoryModel model = new HistoryModel();
    private final Timer debounce;
    private Query query;
    /** What {@link #query} was compiled from: it stays the same object while they stay the same. */
    private String compiledText;
    private Query.Mode compiledMode;
    private boolean compiledMatchCase;
    /** Set while an entry is restored, so that its parts do not each update the query. */
    private boolean picking;
    /** Whether the focus was in the bar when it last moved, see {@link #focusMovedTo}. */
    private boolean focusInside;
    private Runnable onChange = () -> { };

    /**
     * @param history the history to show and add to, most recent first
     * @param invert  the filter's "Invert" check box, part of the query; null in the find bar
     */
    QueryBar(List<QueryEntry> history, String placeholder, JCheckBox invert) {
        this.history = history;
        this.invert = invert;
        // An editor of our own: the look and feel replaces its own one when the theme changes, and
        // its new field would have none of the listeners and key bindings set up here.
        Editor editor = new Editor();
        field = (JTextField) editor.getEditorComponent();
        combo = new JComboBox<>(model) {
            /** An entry picked in the list, with the mouse or the arrow keys. */
            @Override
            public void setSelectedItem(Object item) {
                if (item instanceof QueryEntry e) {
                    pick(e);
                }
                super.setSelectedItem(item);
            }

            /** As JComboBox does, with a list wide enough for the entries' syntax and options. */
            @Override
            public void updateUI() {
                setUI(new HistoryComboUI());
                if (getRenderer() instanceof Component c) {
                    SwingUtilities.updateComponentTreeUI(c);
                }
            }
        };
        combo.setEditor(editor);
        combo.setEditable(true);
        combo.setRenderer(new EntryRenderer());
        field.putClientProperty("JTextField.placeholderText", placeholder);
        field.putClientProperty("JTextField.showClearButton", true);
        combo.setPrototypeDisplayValue(new QueryEntry("x".repeat(36), Query.Mode.SIMPLE, false, false));
        combo.setMaximumSize(new Dimension(460, combo.getPreferredSize().height));
        combo.addPopupMenuListener(new PopupMenuListener() {
            /**
             * The query shown has been used: picking another one in the list would lose it.
             * The history may also have grown by an import.
             */
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                remember();
                model.changed();
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });
        mode.setSelectedItem(Query.Mode.SIMPLE);
        mode.setMaximumSize(mode.getPreferredSize());
        mode.setToolTipText(tr("query.mode.tip"));
        error.setForeground(new Color(0xD03838));

        debounce = new Timer(250, e -> update());
        debounce.setRepeats(false);
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                debounce.restart();
            }
        });
        mode.addActionListener(e -> optionChanged());
        matchCase.addActionListener(e -> optionChanged());
        if (invert != null) {
            invert.addActionListener(e -> optionChanged());
        }
    }

    void onChange(Runnable r) {
        onChange = r;
    }

    /** Adds the components to a horizontal panel; the owner adds "Invert". */
    void addTo(JPanel p, String label) {
        p.add(new JLabel(label));
        p.add(combo);
        p.add(Box.createHorizontalStrut(6));
        p.add(mode);
        p.add(Box.createHorizontalStrut(6));
        p.add(matchCase);
    }

    String text() {
        return field.getText();
    }

    void setText(String t) {
        field.setText(t == null ? "" : t);
    }

    /** The compiled query, or null if empty or invalid. */
    Query query() {
        if (debounce.isRunning()) {
            debounce.stop();
            update();
        }
        return query;
    }

    /** The query in the bar as a history entry, with its syntax and options; null without text. */
    QueryEntry entry() {
        String t = field.getText();
        return t.isBlank() ? null : new QueryEntry(t, (Query.Mode) mode.getSelectedItem(), matchCase.isSelected(),
                invert != null && invert.isSelected());
    }

    /**
     * Puts the query in the bar in front of the history, with its syntax and options; call when it
     * has been used. Empty and invalid queries are left out.
     */
    void remember() {
        QueryEntry e = entry();
        if (e == null || query() == null) {
            return;
        }
        Settings.addToHistory(history, e, Settings.MAX_QUERY_HISTORY);
        model.changed();
    }

    /**
     * Remembers the query whenever the focus moves from {@code bar}, the panel with the query's
     * controls, to something else in Tailor, like the results or the log: the query has been used.
     * Moving between the controls does not count, nor switching to another program for a while.
     */
    void rememberWhenLeaving(Container bar) {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner",
                e -> {
                    // on its way, the focus is with nobody for a moment
                    if (e.getNewValue() instanceof Component to) {
                        focusMovedTo(to, bar);
                    }
                });
    }

    /** The focus moved to {@code to} for good; if it left {@code bar}, the query has been used. */
    void focusMovedTo(Component to, Container bar) {
        boolean inside = SwingUtilities.isDescendingFrom(to, bar);
        if (focusInside && !inside) {
            remember();
        }
        focusInside = inside;
    }

    /** Runs {@code r} when {@code ks} is pressed in the field; an open history list closes first. */
    void bind(KeyStroke ks, String name, Runnable r) {
        bind(ks, name, r, true);
    }

    /** Like {@link #bind}, but while the history list is open the key is left to it: ↓ moves in it. */
    void bindWhenListClosed(KeyStroke ks, String name, Runnable r) {
        bind(ks, name, r, false);
    }

    private void bind(KeyStroke ks, String name, Runnable r, boolean whileListOpen) {
        field.getInputMap(JComponent.WHEN_FOCUSED).put(ks, name);
        field.getActionMap().put(name, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return whileListOpen || !combo.isPopupVisible();
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                combo.setPopupVisible(false);
                r.run();
            }
        });
    }

    void focus() {
        field.requestFocusInWindow();
        field.selectAll();
    }

    void setFound(boolean found) {
        field.putClientProperty("JComponent.outline", found ? null : "warning");
    }

    /** Restores the query of a history entry: its text, syntax and options. */
    private void pick(QueryEntry e) {
        picking = true;
        try {
            field.setText(e.text());
            mode.setSelectedItem(e.mode());
            matchCase.setSelected(e.matchCase());
            if (invert != null) {
                invert.setSelected(e.invert());
            }
        } finally {
            picking = false;
        }
        debounce.stop();
        update();
    }

    private void optionChanged() {
        if (!picking) {
            update();
        }
    }

    /**
     * Compiles the query if its text, syntax or case changed, then tells the owner. An unchanged
     * query stays the same object, so that the filter does not scan the file again.
     */
    private void update() {
        String t = field.getText();
        Query.Mode m = (Query.Mode) mode.getSelectedItem();
        boolean mc = matchCase.isSelected();
        if (!t.equals(compiledText) || m != compiledMode || mc != compiledMatchCase) {
            compiledText = t;
            compiledMode = m;
            compiledMatchCase = mc;
            Query q = null;
            error.setText("");
            field.putClientProperty("JComponent.outline", null);
            if (!t.isEmpty()) {
                try {
                    q = Query.compile(t, m, mc);
                } catch (Query.SyntaxException ex) {
                    error.setText(ex.getMessage());
                    field.putClientProperty("JComponent.outline", "error");
                }
            }
            query = q;
        }
        onChange.run();
    }

    /** The syntax and options of an entry as the history list shows them, e.g. "Regex · match case". */
    static String describe(QueryEntry e) {
        StringJoiner j = new StringJoiner(" · ");
        j.add(e.mode().toString());
        if (e.matchCase()) {
            j.add(tr("query.history.matchCase"));
        }
        if (e.invert()) {
            j.add(tr("query.history.invert"));
        }
        return j.toString();
    }

    /** The history as the list of the combo box; reads it directly, so it is always current. */
    private final class HistoryModel extends AbstractListModel<QueryEntry> implements ComboBoxModel<QueryEntry> {

        @Override
        public int getSize() {
            return history.size();
        }

        @Override
        public QueryEntry getElementAt(int index) {
            return history.get(index);
        }

        /**
         * Entries picked in the list arrive through the combo box's setSelectedItem; what comes
         * here otherwise is the text typed, which stays in the field as it is.
         */
        @Override
        public void setSelectedItem(Object item) {
        }

        /**
         * The entry of the query in the bar, so that the list marks it; else the text typed. Never
         * an older entry: the combo box puts what this returns into the field.
         */
        @Override
        public Object getSelectedItem() {
            QueryEntry e = entry();
            return e != null && history.contains(e) ? e : field.getText();
        }

        void changed() {
            fireContentsChanged(this, 0, Math.max(0, history.size() - 1));
        }
    }

    /**
     * FlatLaf's combo box, with a history list as wide as its entries need up to a limit:
     * FlatLaf makes it as wide as the field, which leaves little room for the text when the
     * syntax and options are shown too.
     */
    static final class HistoryComboUI extends FlatComboBoxUI {

        /** The widest list, in unscaled pixels; longer entries are cut off and show as tooltip. */
        static final int MAX_LIST_WIDTH = 600;

        @Override
        protected ComboPopup createPopup() {
            return new FlatComboPopup(comboBox) {
                @Override
                protected Rectangle computePopupBounds(int px, int py, int pw, int ph) {
                    return super.computePopupBounds(px, py, Math.max(pw, listWidth()), ph);
                }
            };
        }

        /** The width of the list's scroll pane for the entries, at most {@link #MAX_LIST_WIDTH}. */
        int listWidth() {
            if (popup == null) {
                return 0;
            }
            JList<Object> list = popup.getList();
            ListCellRenderer<? super Object> r = list.getCellRenderer();
            int w = 0;
            for (int i = 0; i < comboBox.getItemCount(); i++) {
                w = Math.max(w, r.getListCellRendererComponent(list, comboBox.getItemAt(i), i, false, false)
                        .getPreferredSize().width);
            }
            JScrollPane scroller = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, list);
            if (scroller != null) {
                for (Border b : new Border[] {scroller.getViewportBorder(), scroller.getBorder()}) {
                    if (b != null) {
                        Insets in = b.getBorderInsets(scroller);
                        w += in.left + in.right;
                    }
                }
                if (comboBox.getItemCount() > comboBox.getMaximumRowCount()) {
                    w += scroller.getVerticalScrollBar().getPreferredSize().width;
                }
            }
            return Math.min(w, UIScale.scale(MAX_LIST_WIDTH));
        }
    }

    /** Shows entries as their text; what it returns is always the text, never an entry. */
    private static final class Editor extends BasicComboBoxEditor {

        @Override
        public void setItem(Object item) {
            super.setItem(item instanceof QueryEntry e ? e.text() : item);
        }
    }

    /**
     * An entry in the history list: its text, and at the right in gray its syntax and options.
     * Stays a DefaultListCellRenderer, so that FlatLaf paints the selection as in other lists.
     */
    private static final class EntryRenderer extends DefaultListCellRenderer {

        private static final int GAP = 16;
        private JList<?> list;
        private QueryEntry entry;
        private String options;
        private Color optionsColor;

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                      boolean focused) {
            QueryEntry e = value instanceof QueryEntry q ? q : null;
            super.getListCellRendererComponent(list, e != null ? e.text() : value, index, selected, focused);
            this.list = list;
            // index -1: the combo box measures the width it needs, that of the text alone
            entry = index >= 0 ? e : null;
            options = entry != null ? describe(entry) : null;
            if (options != null) {
                optionsColor = selected ? getForeground() : Hint.color();
                int room = UIScale.scale(GAP) + getFontMetrics(getFont()).stringWidth(options);
                // room at the right for the options: a long text is cut off before them
                setBorder(BorderFactory.createCompoundBorder(getBorder(), BorderFactory.createEmptyBorder(0, 0, 0,
                        room)));
            }
            return this;
        }

        /** The text of an entry that is cut off. Asked after FlatLaf put its padding around the cell. */
        @Override
        public String getToolTipText(MouseEvent event) {
            if (entry == null || list == null) {
                return null;
            }
            Insets in = getInsets();
            int room = list.getWidth() - in.left - in.right;
            return getFontMetrics(getFont()).stringWidth(entry.text()) > room ? entry.text() : null;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (options != null) {
                Insets in = getInsets();
                FontMetrics fm = getFontMetrics(getFont());
                int x = getWidth() - in.right + UIScale.scale(GAP);
                int y = in.top + (getHeight() - in.top - in.bottom - fm.getHeight()) / 2 + fm.getAscent();
                g.setColor(optionsColor);
                FlatUIUtils.drawString(this, g, options, x, y);
            }
        }
    }
}
