package de.pkmd.tailor.ui;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import java.awt.Component;
import java.util.function.Function;

/** Shows the items of a list or combo box under a name made from them, e.g. stored identifiers translated. */
final class NameRenderer extends DefaultListCellRenderer {

    private final Function<Object, String> name;

    NameRenderer(Function<Object, String> name) {
        this.name = name;
    }

    @Override
    public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                  boolean focus) {
        return super.getListCellRendererComponent(list, value == null ? null : name.apply(value), index, selected,
                focus);
    }
}
