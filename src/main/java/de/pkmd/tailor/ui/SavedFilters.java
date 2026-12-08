package de.pkmd.tailor.ui;

import de.pkmd.tailor.settings.QueryEntry;
import de.pkmd.tailor.settings.SavedFilter;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;

import static de.pkmd.tailor.Messages.tr;

/**
 * The saved filters of the filter pane, and what can be done with them. The star next to the
 * query saves the query in use; the menu of a saved filter (a right click on it in the list at the
 * query, or a click on the star of a saved query) uses, renames or removes it; the Filters menu
 * offers them all. A filter is saved only when the user asks for it, so the list holds what they
 * chose to keep and does not grow on its own.
 */
final class SavedFilters {

    /** Asks the user; tests answer instead. */
    interface Ask {
        /** A new name for {@code f}, blank for none; null to leave it as it is. */
        String name(Component parent, SavedFilter f);

        /** Whether to go ahead with what {@code question} asks. */
        boolean confirm(Component parent, String question);
    }

    /** Asks with dialogs. */
    static final Ask DIALOGS = new Ask() {
        @Override
        public String name(Component parent, SavedFilter f) {
            Object n = JOptionPane.showInputDialog(parent, tr("filters.namePrompt", abbreviate(f.query().text())),
                    tr("filters.title"), JOptionPane.PLAIN_MESSAGE, null, null, f.name() == null ? "" : f.name());
            return n == null ? null : n.toString();
        }

        @Override
        public boolean confirm(Component parent, String question) {
            return JOptionPane.showConfirmDialog(parent, question, tr("filters.title"), JOptionPane.OK_CANCEL_OPTION)
                    == JOptionPane.OK_OPTION;
        }
    };

    private static final Icon SAVED = Icons.star(true);
    private static final Icon NOT_SAVED = Icons.star(false);
    /** Longest label of a saved filter in a menu or question; longer ones are cut off. */
    private static final int MAX_LABEL = 60;

    /** Saves the query in use, if it is not saved yet; next to the query. */
    final JButton star = new JButton();
    /** Saves the query in use: for the Filters menu and its shortcut, enabled while there is one to save. */
    final Action saveAction;
    private final List<SavedFilter> saved;
    private final QueryBar query;
    private final Component parent;
    private final KeyStroke saveKey;
    private Ask ask = DIALOGS;
    private Runnable beforeUse = () -> { };
    private Runnable manage = () -> { };
    private Runnable onChange = () -> { };

    /**
     * @param saved   the saved filters, which the list at the query shows
     * @param parent  for the dialogs that ask for a name or whether to remove one
     * @param saveKey the shortcut of {@link #saveAction}
     */
    SavedFilters(List<SavedFilter> saved, QueryBar query, Component parent, KeyStroke saveKey) {
        this.saved = saved;
        this.query = query;
        this.parent = parent;
        this.saveKey = saveKey;
        saveAction = new AbstractAction(tr("menu.saveFilter")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                save();
            }
        };
        saveAction.putValue(Action.ACCELERATOR_KEY, saveKey);
        star.putClientProperty("JButton.buttonType", "toolBarButton");
        star.addActionListener(e -> starClicked());
        query.entryMenu(this::menu);
        query.bindToMarkedEntry(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeSavedFilter", i -> {
            if (i < saved.size()) {
                remove(saved.get(i));
            }
        });
        update();
    }

    /** Runs {@code r} when the saved filters changed: to save the settings, to update the menu. */
    void onChange(Runnable r) {
        onChange = r;
    }

    /** Runs {@code r} before a saved filter is used: to show the filter pane. */
    void beforeUse(Runnable r) {
        beforeUse = r;
    }

    /** Runs {@code r} for "Manage Saved Filters…" in the menu of a saved filter. */
    void onManage(Runnable r) {
        manage = r;
    }

    void ask(Ask a) {
        ask = a;
    }

    /** The index of the saved filter with the query in the bar, or -1. */
    int current() {
        QueryEntry e = query.entry();
        return e == null ? -1 : indexOf(e);
    }

    private int indexOf(QueryEntry q) {
        for (int i = 0; i < saved.size(); i++) {
            if (saved.get(i).query().equals(q)) {
                return i;
            }
        }
        return -1;
    }

    /** Whether the query in the bar can be saved: it is valid, and not saved yet. */
    boolean canSave() {
        return current() < 0 && query.entry() != null && query.query() != null;
    }

    /**
     * Saves the query in the bar with its syntax and options, at the end of the list, if it is
     * valid and not saved yet; returns whether it did.
     */
    boolean save() {
        if (!canSave()) {
            return false;
        }
        saved.add(new SavedFilter(query.entry()));
        changed();
        return true;
    }

    /** Uses saved filter {@code i}: its query goes into the bar exactly, and the filter pane shows. */
    void use(int i) {
        if (i >= 0 && i < saved.size()) {
            beforeUse.run();
            query.use(saved.get(i).query());
        }
    }

    void use(SavedFilter f) {
        use(saved.indexOf(f));
    }

    /** Asks for a name for saved filter {@code f}; a blank one removes its name. */
    void rename(SavedFilter f) {
        if (!saved.contains(f)) {
            return;
        }
        String n = ask.name(parent, f);
        int i = saved.indexOf(f);
        if (n != null && i >= 0) {
            saved.set(i, f.withName(n));
            changed();
        }
    }

    /** Removes saved filter {@code f}, after asking. */
    void remove(SavedFilter f) {
        if (saved.contains(f) && ask.confirm(parent, tr("filters.removeConfirm", abbreviate(f.label())))) {
            saved.remove(f);
            changed();
        }
    }

    /**
     * The menu of saved filter {@code i}, for a right click on it in the list at the query and for
     * the star of a saved query: use it, rename it, remove it, manage them all.
     */
    JPopupMenu menu(int i) {
        if (i < 0 || i >= saved.size()) {
            return null;
        }
        SavedFilter f = saved.get(i);
        JPopupMenu m = new JPopupMenu();
        JMenuItem title = new JMenuItem();
        title.putClientProperty("html.disable", Boolean.TRUE); // a name or query is text, never markup
        title.setText(abbreviate(f.label()));
        title.setEnabled(false);
        m.add(title);
        m.addSeparator();
        m.add(item(tr("filters.use"), () -> use(f)));
        m.add(item(tr("common.rename"), () -> rename(f)));
        m.add(item(tr("filters.remove"), () -> remove(f)));
        m.addSeparator();
        m.add(item(tr("menu.manageFilters"), () -> manage.run()));
        return m;
    }

    /** Saves the query in use; for a saved one, opens its menu. */
    private void starClicked() {
        int i = current();
        if (i < 0) {
            save();
        } else {
            menu(i).show(star, 0, star.getHeight());
        }
    }

    /** Shows whether the query in the bar is saved: a filled star, else an empty one that saves it. */
    void update() {
        int i = current();
        boolean savable = i < 0 && canSave();
        String name = i >= 0 ? saved.get(i).name() : null;
        star.setIcon(i >= 0 ? SAVED : NOT_SAVED);
        star.setEnabled(i >= 0 || savable);
        star.setToolTipText(i < 0 ? tr("filters.save.tip", keyText(saveKey))
                : name != null ? tr("filters.savedAs.tip", name) : tr("filters.saved.tip"));
        saveAction.setEnabled(savable);
    }

    /** The saved filters changed, here or elsewhere (the dialog, an import): shows them as they are. */
    void changed() {
        query.listChanged();
        update();
        onChange.run();
    }

    /** Replaces the saved filters with {@code filters}, e.g. as edited in the dialog. */
    void setAll(List<SavedFilter> filters) {
        saved.clear();
        saved.addAll(filters);
        changed();
    }

    /** {@code s}, cut off with "…" if it is too long for a menu. */
    static String abbreviate(String s) {
        return s.length() <= MAX_LABEL ? s : s.substring(0, MAX_LABEL - 1) + "…";
    }

    /** A shortcut as menus show it, e.g. "Ctrl+S". */
    static String keyText(KeyStroke ks) {
        String mods = InputEvent.getModifiersExText(ks.getModifiers());
        return (mods.isEmpty() ? "" : mods + "+") + KeyEvent.getKeyText(ks.getKeyCode());
    }

    private static JMenuItem item(String text, Runnable r) {
        JMenuItem it = new JMenuItem(text);
        it.addActionListener(e -> r.run());
        return it;
    }
}
