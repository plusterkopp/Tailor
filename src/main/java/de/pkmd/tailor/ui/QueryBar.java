package de.pkmd.tailor.ui;

import com.formdev.flatlaf.ui.FlatComboBoxUI;
import com.formdev.flatlaf.ui.FlatUIUtils;
import com.formdev.flatlaf.util.UIScale;
import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.SavedFilter;
import de.pkmd.tailor.settings.Settings;

import javax.swing.AbstractAction;
import javax.swing.AbstractListModel;
import javax.swing.Action;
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
import javax.swing.JPopupMenu;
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
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.List;
import java.util.StringJoiner;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import static de.pkmd.tailor.Messages.tr;

/**
 * Query input shared by the find bar and the filter pane: an editable combo box with a list of
 * queries, the syntax (Text / Simple / Regex), "Match case", in the filter "Invert", and live
 * validation.
 * <p>
 * The list is the find history or the saved filters. Each entry keeps the syntax and options of
 * its query, and the list shows them; picking one restores the query exactly. A query goes into
 * the find history once it has been used: when the owner calls {@link #remember()} (Enter, F3,
 * closing the bar, exit), when the list opens, and when the focus leaves the bar for something
 * else, like the log. The saved filters change only when the user asks for it, see
 * {@link SavedFilters}.
 */
final class QueryBar {

    /** Client property of the combo box: the menu for a right click on an entry of the list. */
    private static final String ENTRY_MENU = "Tailor.entryMenu";

    final JComboBox<Object> combo;
    final JTextField field;
    final JComboBox<Query.Mode> mode = new JComboBox<>(Query.Mode.values());
    final JCheckBox matchCase = new JCheckBox(tr("common.matchCase"));
    /** The filter's "Invert", part of its query; null in the find bar. */
    final JCheckBox invert;
    final JLabel error = new JLabel();
    /** The entries of the list, read as they are: {@link QueryEntry} or {@link SavedFilter}. */
    private final List<?> entries;
    /** The find history, to which {@link #remember()} adds; null when the list holds saved filters. */
    private final List<QueryEntry> history;
    /** What an empty list shows; null for nothing. */
    private final String emptyText;
    private final EntryModel model = new EntryModel();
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

    /** A query bar whose list is the history of the queries used, most recent first: find's. */
    static QueryBar withHistory(List<QueryEntry> history, String placeholder) {
        return new QueryBar(history, history, placeholder, null, null);
    }

    /**
     * A query bar whose list holds the saved filters: the filter's.
     *
     * @param invert    the filter's "Invert" check box, part of the query
     * @param emptyText what the list shows while there are none
     */
    static QueryBar withSavedFilters(List<SavedFilter> saved, String placeholder, JCheckBox invert,
                                     String emptyText) {
        return new QueryBar(saved, null, placeholder, invert, emptyText);
    }

    private QueryBar(List<?> entries, List<QueryEntry> history, String placeholder, JCheckBox invert,
                     String emptyText) {
        this.entries = entries;
        this.history = history;
        this.invert = invert;
        this.emptyText = emptyText;
        // An editor of our own: the look and feel replaces its own one when the theme changes, and
        // its new field would have none of the listeners and key bindings set up here.
        Editor editor = new Editor();
        field = (JTextField) editor.getEditorComponent();
        combo = new JComboBox<>(model) {
            /** An entry picked in the list, with the mouse or the arrow keys. */
            @Override
            public void setSelectedItem(Object item) {
                QueryEntry e = queryOf(item);
                if (e != null) {
                    pick(e);
                }
                super.setSelectedItem(item);
            }

            /** As JComboBox does, with a list wide enough for the entries' syntax and options. */
            @Override
            public void updateUI() {
                setUI(new EntryComboUI());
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
             * The list may also have grown by an import.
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

    /** The query in the bar as an entry of the list, with its syntax and options; null without text. */
    QueryEntry entry() {
        String t = field.getText();
        return t.isBlank() ? null : new QueryEntry(t, (Query.Mode) mode.getSelectedItem(), matchCase.isSelected(),
                invert != null && invert.isSelected());
    }

    /**
     * Puts the query in the bar in front of the find history, with its syntax and options; call
     * when it has been used. Empty and invalid queries are left out, and the saved filters are
     * left as they are: they change only on request.
     */
    void remember() {
        QueryEntry e = entry();
        if (history == null || e == null || query() == null) {
            return;
        }
        Settings.addToHistory(history, e, Settings.MAX_QUERY_HISTORY);
        model.changed();
    }

    /**
     * Remembers the query whenever the focus moves from {@code bar}, the panel with the query's
     * controls, to something else in Tailor, like the log: the query has been used. Moving
     * between the controls does not count, nor switching to another program for a while.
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

    /** The entries of the list changed: shows them as they are now. */
    void listChanged() {
        model.changed();
    }

    /**
     * The menu for a right click on entry {@code index} of the list; the provider may answer null.
     * The list closes, and the menu opens where it was clicked.
     */
    void entryMenu(IntFunction<JPopupMenu> menu) {
        combo.putClientProperty(ENTRY_MENU, (IntFunction<JPopupMenu>) i -> i < entries.size() ? menu.apply(i) : null);
    }

    /** Runs {@code r} when {@code ks} is pressed in the field; an open list closes first. */
    void bind(KeyStroke ks, String name, Runnable r) {
        bind(ks, name, r, true);
    }

    /** Like {@link #bind}, but while the list is open the key is left to it: ↓ moves in it. */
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

    /**
     * Runs {@code r} with the index of the entry marked in the open list when {@code ks} is
     * pressed in the field; otherwise the key does in the field what it does there anyway, like
     * Delete deleting a character.
     */
    void bindToMarkedEntry(KeyStroke ks, String name, IntConsumer r) {
        field.getInputMap(JComponent.WHEN_FOCUSED).put(ks, name);
        field.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int i = markedEntry();
                if (i >= 0) {
                    r.accept(i);
                    return;
                }
                // the field's own action for the key, from the look and feel's maps below ours
                Object own = field.getInputMap(JComponent.WHEN_FOCUSED).getParent() == null ? null
                        : field.getInputMap(JComponent.WHEN_FOCUSED).getParent().get(ks);
                Action a = own == null ? null : field.getActionMap().get(own);
                if (a != null && a.isEnabled()) {
                    a.actionPerformed(e);
                }
            }
        });
    }

    /** The index of the entry marked in the open list, or -1. */
    int markedEntry() {
        if (!combo.isPopupVisible() || !(combo.getUI() instanceof EntryComboUI ui) || ui.list() == null) {
            return -1;
        }
        int i = ui.list().getSelectedIndex();
        return i < entries.size() ? i : -1;
    }

    void focus() {
        field.requestFocusInWindow();
        field.selectAll();
    }

    void setFound(boolean found) {
        field.putClientProperty("JComponent.outline", found ? null : "warning");
    }

    /** Puts query {@code e} into the bar exactly: its text, syntax and options. */
    void use(QueryEntry e) {
        pick(e);
    }

    /** Restores the query of an entry: its text, syntax and options. */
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

    /** The syntax and options of an entry as the list shows them, e.g. "Regex · match case". */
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

    /** The query of an entry of the list, or null for anything else. */
    static QueryEntry queryOf(Object entry) {
        return entry instanceof SavedFilter f ? f.query() : entry instanceof QueryEntry e ? e : null;
    }

    /** What an empty list shows instead of entries; picking it does nothing. */
    record Empty(String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    /** The entries as the list of the combo box; reads them directly, so it is always current. */
    private final class EntryModel extends AbstractListModel<Object> implements ComboBoxModel<Object> {

        @Override
        public int getSize() {
            return entries.isEmpty() && emptyText != null ? 1 : entries.size();
        }

        @Override
        public Object getElementAt(int index) {
            return entries.isEmpty() ? new Empty(emptyText) : entries.get(index);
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
         * another entry: the combo box puts what this returns into the field.
         */
        @Override
        public Object getSelectedItem() {
            QueryEntry e = entry();
            if (e != null) {
                for (Object o : entries) {
                    if (e.equals(queryOf(o))) {
                        return o;
                    }
                }
            }
            return field.getText();
        }

        void changed() {
            fireContentsChanged(this, 0, Math.max(0, getSize() - 1));
        }
    }

    /**
     * FlatLaf's combo box, with a list as wide as its entries need up to a limit (FlatLaf makes it
     * as wide as the field, which leaves little room for the text when the syntax and options are
     * shown too), and a menu for a right click on an entry instead of picking it.
     */
    static final class EntryComboUI extends FlatComboBoxUI {

        /** The widest list, in unscaled pixels; longer entries are cut off and show as tooltip. */
        static final int MAX_LIST_WIDTH = 600;

        @Override
        protected ComboPopup createPopup() {
            return new FlatComboPopup(comboBox) {
                @Override
                protected Rectangle computePopupBounds(int px, int py, int pw, int ph) {
                    return super.computePopupBounds(px, py, Math.max(pw, listWidth()), ph);
                }

                /** Picks an entry on a click with the left button; the right one opens its menu. */
                @Override
                protected MouseListener createListMouseListener() {
                    MouseListener picker = super.createListMouseListener();
                    return new MouseListener() {
                        @Override
                        public void mousePressed(MouseEvent e) {
                            if (!menu(e)) {
                                picker.mousePressed(e);
                            }
                        }

                        @Override
                        public void mouseReleased(MouseEvent e) {
                            if (!menu(e)) {
                                picker.mouseReleased(e);
                            }
                        }

                        @Override
                        public void mouseClicked(MouseEvent e) {
                            picker.mouseClicked(e);
                        }

                        @Override
                        public void mouseEntered(MouseEvent e) {
                            picker.mouseEntered(e);
                        }

                        @Override
                        public void mouseExited(MouseEvent e) {
                            picker.mouseExited(e);
                        }
                    };
                }

                /**
                 * Handles a click with another button than the left one: never picks an entry, and
                 * on the platform's popup trigger opens the menu of the entry under the mouse.
                 */
                private boolean menu(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger()) {
                        return false;
                    }
                    if (e.isPopupTrigger()) {
                        int i = list.locationToIndex(e.getPoint());
                        Rectangle cell = i < 0 ? null : list.getCellBounds(i, i);
                        JPopupMenu m = cell != null && cell.contains(e.getPoint())
                                && comboBox.getClientProperty(ENTRY_MENU) instanceof IntFunction<?> f
                                ? (JPopupMenu) f.apply(i) : null;
                        if (m != null) {
                            list.setSelectedIndex(i);
                            Point p = list.isShowing() ? SwingUtilities.convertPoint(list, e.getPoint(), comboBox)
                                    : new Point(0, comboBox.getHeight());
                            comboBox.setPopupVisible(false);
                            if (comboBox.isShowing()) {
                                m.show(comboBox, p.x, p.y);
                            }
                        }
                    }
                    return true;
                }
            };
        }

        /** The list of the popup, or null before there is one. */
        JList<Object> list() {
            return popup == null ? null : popup.getList();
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

    /**
     * Shows entries as their text, and leaves the text as it is for what an empty list shows;
     * what it returns is always the text, never an entry.
     */
    private static final class Editor extends BasicComboBoxEditor {

        @Override
        public void setItem(Object item) {
            if (!(item instanceof Empty)) {
                QueryEntry e = queryOf(item);
                super.setItem(e != null ? e.text() : item);
            }
        }
    }

    /**
     * An entry of a list of queries: its query, and at the right in gray its syntax and options. A
     * saved filter with a name shows the name first and its query after it in gray. Stays a
     * DefaultListCellRenderer, so that FlatLaf paints the selection as in other lists.
     */
    static final class EntryRenderer extends DefaultListCellRenderer {

        private static final int GAP = 16;
        private static final int NAME_GAP = 10;
        private JList<?> list;
        private QueryEntry entry;
        private String name;
        private String options;
        private Color gray;

        EntryRenderer() {
            // a query is text, never markup
            putClientProperty("html.disable", Boolean.TRUE);
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                      boolean focused) {
            QueryEntry e = queryOf(value);
            String n = value instanceof SavedFilter f ? f.name() : null;
            Object shown = n != null ? n : e != null ? e.text() : value;
            super.getListCellRendererComponent(list, shown, index, selected, focused);
            this.list = list;
            gray = selected ? getForeground() : Hint.color();
            // index -1: the combo box measures the width it needs, that of the text alone
            entry = index >= 0 ? e : null;
            name = entry != null ? n : null;
            options = entry != null ? describe(entry) : null;
            if (value instanceof Empty) {
                setForeground(gray);
            }
            if (options != null) {
                int room = UIScale.scale(GAP) + getFontMetrics(getFont()).stringWidth(options);
                // room at the right for the options: a long text is cut off before them
                setBorder(BorderFactory.createCompoundBorder(getBorder(), BorderFactory.createEmptyBorder(0, 0, 0,
                        room)));
            }
            return this;
        }

        /** Room for the query after the name, if there is one. */
        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            if (name != null) {
                d.width += UIScale.scale(NAME_GAP) + getFontMetrics(getFont()).stringWidth(entry.text());
            }
            return d;
        }

        /** The whole entry if it is cut off. Asked after FlatLaf put its padding around the cell. */
        @Override
        public String getToolTipText(MouseEvent event) {
            if (entry == null || list == null) {
                return null;
            }
            Insets in = getInsets();
            FontMetrics fm = getFontMetrics(getFont());
            int room = list.getWidth() - in.left - in.right;
            int needed = fm.stringWidth(entry.text())
                    + (name != null ? fm.stringWidth(name) + UIScale.scale(NAME_GAP) : 0);
            return needed <= room ? null : name != null ? name + " – " + entry.text() : entry.text();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (entry == null) {
                return;
            }
            Insets in = getInsets();
            FontMetrics fm = getFontMetrics(getFont());
            int y = in.top + (getHeight() - in.top - in.bottom - fm.getHeight()) / 2 + fm.getAscent();
            g.setColor(gray);
            if (name != null) {
                int x = in.left + fm.stringWidth(name) + UIScale.scale(NAME_GAP);
                String q = clip(entry.text(), fm, getWidth() - in.right - x);
                if (q != null) {
                    FlatUIUtils.drawString(this, g, q, x, y);
                }
            }
            if (options != null) {
                FlatUIUtils.drawString(this, g, options, getWidth() - in.right + UIScale.scale(GAP), y);
            }
        }

        /** {@code s} cut off with "…" to fit into {@code room} pixels; null if not even that fits. */
        static String clip(String s, FontMetrics fm, int room) {
            if (fm.stringWidth(s) <= room) {
                return s;
            }
            // the longest start that fits with the ellipsis
            int fits = 0;
            int tooLong = s.length();
            while (tooLong - fits > 1) {
                int n = (fits + tooLong) >>> 1;
                if (fm.stringWidth(s.substring(0, n) + "…") <= room) {
                    fits = n;
                } else {
                    tooLong = n;
                }
            }
            return fits > 0 ? s.substring(0, fits) + "…" : null;
        }
    }
}
