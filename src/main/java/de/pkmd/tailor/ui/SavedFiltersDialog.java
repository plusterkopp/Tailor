package de.pkmd.tailor.ui;

import de.pkmd.tailor.highlight.Query;
import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.SavedFilter;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

import static de.pkmd.tailor.Messages.tr;
import static de.pkmd.tailor.Messages.trn;

/**
 * The saved filters to name, edit, put in order and delete, and to use one of them. Changes take
 * effect with OK or "Use Filter", and only if every filter is valid.
 */
final class SavedFiltersDialog extends JDialog {

    private final SavedFilters saved;
    private final Editor editor;

    static void show(Frame owner, SavedFilters saved, List<SavedFilter> filters) {
        new SavedFiltersDialog(owner, saved, filters).setVisible(true);
    }

    private SavedFiltersDialog(Frame owner, SavedFilters saved, List<SavedFilter> filters) {
        super(owner, tr("filters.title"), true);
        this.saved = saved;
        editor = new Editor(filters, saved.saveAction.getValue(javax.swing.Action.ACCELERATOR_KEY) instanceof KeyStroke ks
                ? SavedFilters.keyText(ks) : "");
        editor.confirm = q -> JOptionPane.showConfirmDialog(this, q, tr("filters.title"),
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
        editor.onUse = this::use;

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton use = button(tr("filters.useFilter"), () -> use(editor.list.getSelectedIndex()));
        JButton ok = button(tr("common.ok"), () -> {
            if (apply()) {
                dispose();
            }
        });
        buttons.add(use);
        buttons.add(ok);
        buttons.add(button(tr("common.cancel"), this::dispose));
        getRootPane().setDefaultButton(ok);
        editor.list.addListSelectionListener(e -> use.setEnabled(editor.list.getSelectedIndices().length == 1));
        use.setEnabled(editor.list.getSelectedIndices().length == 1);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(editor, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        setSize(Math.max(940, content.getPreferredSize().width + 40), 500);
        setLocationRelativeTo(owner);
    }

    /** Takes over the changes and uses filter {@code i}. */
    private void use(int i) {
        if (i >= 0 && apply()) {
            dispose();
            saved.use(i);
        }
    }

    /** Takes over the changes, unless a filter is empty, invalid or there twice: then shows it. */
    private boolean apply() {
        String problem = editor.problem();
        if (problem != null) {
            JOptionPane.showMessageDialog(this, problem, tr("filters.title"), JOptionPane.WARNING_MESSAGE);
            return false;
        }
        saved.setAll(editor.filters());
        return true;
    }

    private static JButton button(String text, Runnable r) {
        JButton b = new JButton(text);
        b.addActionListener(e -> r.run());
        return b;
    }

    /**
     * The content of the dialog: the list of the saved filters, and the selected one to edit. It
     * works on a copy, which {@link #filters()} returns.
     */
    static final class Editor extends JPanel {

        final DefaultListModel<SavedFilter> model = new DefaultListModel<>();
        final JList<SavedFilter> list = new JList<>(model);
        final JTextField name = new JTextField(24);
        final JTextField text = new JTextField(36);
        final JComboBox<Query.Mode> mode = new JComboBox<>(Query.Mode.values());
        final JCheckBox matchCase = new JCheckBox(tr("common.matchCase"));
        final JCheckBox invert = new JCheckBox(tr("filter.invert"));
        final JLabel error = new JLabel(" ");
        final JButton duplicate = button(tr("common.duplicate"), this::duplicate);
        final JButton delete = button(tr("common.delete"), this::delete);
        final JButton up = button("▲", () -> move(-1));
        final JButton down = button("▼", () -> move(1));
        /** Asks whether to delete; tests answer instead. */
        Predicate<String> confirm = q -> true;
        /** Uses the filter with the index given, from the menu of the list. */
        IntConsumer onUse = i -> { };
        private final List<JComponent> form = new ArrayList<>();
        /** Set while the form shows a filter, so that it is not stored back. */
        private boolean loading;

        /** @param saveKey the shortcut that saves the filter in use, for the hint */
        Editor(List<SavedFilter> filters, String saveKey) {
            super(new BorderLayout());
            filters.forEach(model::addElement);
            list.setCellRenderer(new QueryBar.EntryRenderer());
            list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            list.addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    load();
                }
            });
            list.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    showMenu(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    showMenu(e);
                }
            });
            list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteFilters");
            list.getActionMap().put("deleteFilters", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    delete();
                }
            });

            JPanel left = new JPanel(new BorderLayout(0, 6));
            left.add(new JLabel(tr("filters.list")), BorderLayout.NORTH);
            left.add(new JScrollPane(list), BorderLayout.CENTER);
            // the arrows as wide as they need, at the right below the list
            JPanel edit = new JPanel(new GridLayout(1, 0, 4, 0));
            edit.add(button(tr("common.new"), this::addNew));
            edit.add(duplicate);
            edit.add(delete);
            JPanel order = new JPanel(new GridLayout(1, 0, 4, 0));
            up.setToolTipText(tr("common.moveUp"));
            down.setToolTipText(tr("common.moveDown"));
            order.add(up);
            order.add(down);
            JPanel lb = new JPanel(new BorderLayout(8, 0));
            lb.add(edit, BorderLayout.WEST);
            lb.add(order, BorderLayout.EAST);
            left.add(lb, BorderLayout.SOUTH);
            left.setMinimumSize(new Dimension(lb.getPreferredSize().width, 200));
            left.setPreferredSize(new Dimension(Math.max(380, lb.getPreferredSize().width), 300));

            JPanel right = new JPanel(new GridBagLayout());
            GridBagConstraints c = new GridBagConstraints();
            c.anchor = GridBagConstraints.LINE_START;
            c.insets = new Insets(0, 0, 6, 8);
            c.gridy = 0;
            row(right, c, tr("filters.name"), name);
            row(right, c, tr("filter.label"), text);
            JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            options.add(mode);
            options.add(javax.swing.Box.createHorizontalStrut(8));
            options.add(matchCase);
            options.add(javax.swing.Box.createHorizontalStrut(8));
            options.add(invert);
            row(right, c, tr("filters.syntax"), options);
            mode.setToolTipText(tr("query.mode.tip"));
            invert.setToolTipText(tr("filter.invert.tip"));
            form.addAll(List.of(name, text, mode, matchCase, invert));
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            error.setForeground(new Color(0xD03838));
            right.add(error, c);
            c.gridy++;
            c.gridx = 0;
            c.gridwidth = 2;
            c.weighty = 1;
            c.anchor = GridBagConstraints.FIRST_LINE_START;
            c.insets = new Insets(12, 0, 0, 0);
            right.add(Hint.label(tr("filters.hint", saveKey), 460), c);

            JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
            split.setResizeWeight(0.45);
            split.setBorder(null);
            add(split, BorderLayout.CENTER);

            DocumentListener edited = new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    store();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    store();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    store();
                }
            };
            name.getDocument().addDocumentListener(edited);
            text.getDocument().addDocumentListener(edited);
            mode.addActionListener(e -> store());
            matchCase.addActionListener(e -> store());
            invert.addActionListener(e -> store());
            if (!model.isEmpty()) {
                list.setSelectedIndex(0);
            }
            load();
        }

        private static void row(JPanel p, GridBagConstraints c, String label, JComponent field) {
            c.gridx = 0;
            c.fill = GridBagConstraints.NONE;
            p.add(new JLabel(label), c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            p.add(field, c);
            c.weightx = 0;
            c.gridy++;
        }

        /** The filters as edited, in their order. */
        List<SavedFilter> filters() {
            List<SavedFilter> l = new ArrayList<>();
            for (int i = 0; i < model.size(); i++) {
                l.add(model.get(i));
            }
            return l;
        }

        /**
         * What keeps the filters from being taken over: one that is empty, invalid or the same
         * as one before it. Selects that filter; null if there is none.
         */
        String problem() {
            Set<QueryEntry> seen = new HashSet<>();
            for (int i = 0; i < model.size(); i++) {
                SavedFilter f = model.get(i);
                String p = problem(f.query());
                if (p == null && !seen.add(f.query())) {
                    p = tr("filters.twice", SavedFilters.abbreviate(f.label()));
                }
                if (p != null) {
                    list.setSelectedIndex(i);
                    list.ensureIndexIsVisible(i);
                    return p;
                }
            }
            return null;
        }

        /** Why {@code q} cannot filter, or null if it can. */
        private static String problem(QueryEntry q) {
            if (q.text().isBlank()) {
                return tr("filters.empty");
            }
            try {
                Query.compile(q.text(), q.mode(), q.matchCase());
                return null;
            } catch (Query.SyntaxException e) {
                return e.getMessage();
            }
        }

        /** Shows the selected filter in the form; with none or several selected, the form is off. */
        private void load() {
            int[] sel = list.getSelectedIndices();
            SavedFilter f = sel.length == 1 ? model.get(sel[0]) : null;
            loading = true;
            try {
                name.setText(f == null || f.name() == null ? "" : f.name());
                text.setText(f == null ? "" : f.query().text());
                mode.setSelectedItem(f == null ? Query.Mode.SIMPLE : f.query().mode());
                matchCase.setSelected(f != null && f.query().matchCase());
                invert.setSelected(f != null && f.query().invert());
            } finally {
                loading = false;
            }
            form.forEach(x -> x.setEnabled(f != null));
            duplicate.setEnabled(f != null);
            delete.setEnabled(sel.length > 0);
            up.setEnabled(f != null && sel[0] > 0);
            down.setEnabled(f != null && sel[0] < model.size() - 1);
            showProblem(f);
        }

        /** Puts the form back into the selected filter. */
        private void store() {
            int[] sel = list.getSelectedIndices();
            if (loading || sel.length != 1) {
                return;
            }
            SavedFilter f = new SavedFilter(name.getText(), new QueryEntry(text.getText(),
                    (Query.Mode) mode.getSelectedItem(), matchCase.isSelected(), invert.isSelected()));
            model.set(sel[0], f);
            showProblem(f);
        }

        private void showProblem(SavedFilter f) {
            String p = f == null ? null : problem(f.query());
            error.setText(p == null ? " " : p);
            text.putClientProperty("JComponent.outline", p == null ? null : "error");
        }

        /** Adds an empty filter and selects it, to be filled in. */
        void addNew() {
            model.addElement(new SavedFilter(new QueryEntry("", Query.Mode.SIMPLE, false, false)));
            select(model.size() - 1);
            text.requestFocusInWindow();
        }

        private void duplicate() {
            int i = list.getSelectedIndex();
            if (i < 0) {
                return;
            }
            SavedFilter f = model.get(i);
            model.add(i + 1, f.name() == null ? f : f.withName(tr("common.copyName", f.name())));
            select(i + 1);
            text.requestFocusInWindow();
        }

        /** Deletes the selected filters, after asking. */
        private void delete() {
            int[] sel = list.getSelectedIndices();
            if (sel.length == 0) {
                return;
            }
            String question = sel.length == 1
                    ? tr("filters.removeConfirm", SavedFilters.abbreviate(model.get(sel[0]).label()))
                    : trn("filters.deleteConfirm", sel.length, sel.length);
            if (!confirm.test(question)) {
                return;
            }
            for (int k = sel.length - 1; k >= 0; k--) {
                model.remove(sel[k]);
            }
            if (!model.isEmpty()) {
                select(Math.min(sel[0], model.size() - 1));
            }
            load();
        }

        private void move(int delta) {
            int i = list.getSelectedIndex();
            if (list.getSelectedIndices().length != 1 || i + delta < 0 || i + delta >= model.size()) {
                return;
            }
            SavedFilter f = model.remove(i);
            model.add(i + delta, f);
            select(i + delta);
        }

        private void select(int i) {
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
        }

        /** The menu for a right click into the list, for the filter clicked and those selected with it. */
        private void showMenu(MouseEvent e) {
            if (!e.isPopupTrigger()) {
                return;
            }
            int i = list.locationToIndex(e.getPoint());
            if (i < 0 || !list.getCellBounds(i, i).contains(e.getPoint())) {
                return;
            }
            if (!list.isSelectedIndex(i)) {
                select(i);
            }
            JPopupMenu m = menu();
            m.show(list, e.getX(), e.getY());
        }

        /** The menu for the selected filters. */
        JPopupMenu menu() {
            boolean one = list.getSelectedIndices().length == 1;
            JPopupMenu m = new JPopupMenu();
            JMenuItem use = item(tr("filters.useFilter"), () -> onUse.accept(list.getSelectedIndex()));
            use.setEnabled(one);
            m.add(use);
            m.addSeparator();
            JMenuItem dup = item(tr("common.duplicate"), this::duplicate);
            dup.setEnabled(one);
            m.add(dup);
            m.add(item(tr("common.delete"), this::delete));
            m.addSeparator();
            JMenuItem moveUp = item(tr("common.moveUp"), () -> move(-1));
            moveUp.setEnabled(up.isEnabled());
            m.add(moveUp);
            JMenuItem moveDown = item(tr("common.moveDown"), () -> move(1));
            moveDown.setEnabled(down.isEnabled());
            m.add(moveDown);
            return m;
        }

        private static JMenuItem item(String text, Runnable r) {
            JMenuItem it = new JMenuItem(text);
            it.addActionListener(e -> r.run());
            return it;
        }
    }
}
