package de.pkmd.tailor.ui;

import de.pkmd.tailor.io.LogFile;
import de.pkmd.tailor.io.TimeFormat;
import de.pkmd.tailor.settings.FileEntry;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.pkmd.tailor.Messages.tr;

/**
 * Asks which open files to merge into one tab by time: each with a check box, the color it will
 * have, the first time stamp found in it, a time stamp pattern if the format is not detected, and
 * a shift for its times. Lines with the same time follow the order of the list.
 */
final class MergeDialog {

    /**
     * An open file that can be merged.
     *
     * @param timeFormat   its time stamp pattern, null to detect the format
     * @param shiftSeconds added to its times
     */
    record Candidate(LogFile file, boolean checked, String timeFormat, long shiftSeconds) {
    }

    private static final Pattern SHIFT = Pattern.compile("([+\\-−]?)(\\d{1,3})(?::(\\d{1,2}))?(?::(\\d{1,2}))?");

    private MergeDialog() {
    }

    /**
     * Shows the dialog.
     *
     * @param name the name of the merged tab, null to make one from the files
     * @return the merged tab to open, or null if cancelled
     */
    static FileEntry show(Frame owner, String title, List<Candidate> candidates, String name) {
        Color background = owner instanceof MainFrame m ? m.viewBackground() : Color.WHITE;
        Editor editor = new Editor(candidates, name, MergeDialog::sample, background);
        JDialog d = new JDialog(owner, title, true);
        FileEntry[] result = {null};
        JButton merge = new JButton(tr("merge.ok"));
        merge.addActionListener(e -> {
            editor.stopEditing();
            String problem = editor.problem();
            if (problem != null) {
                JOptionPane.showMessageDialog(d, problem, title, JOptionPane.WARNING_MESSAGE);
                return;
            }
            result[0] = editor.result();
            d.dispose();
        });
        JButton cancel = new JButton(tr("common.cancel"));
        cancel.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(merge);
        buttons.add(cancel);
        d.getRootPane().setDefaultButton(merge);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(editor, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        d.setContentPane(content);
        d.setSize(Math.max(900, content.getPreferredSize().width + 40),
                Math.min(640, Math.max(380, content.getPreferredSize().height + 60)));
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
        return result[0];
    }

    /** The first lines of {@code file}, to find its time stamps in. */
    static List<String> sample(LogFile file) {
        List<String> lines = new ArrayList<>();
        try {
            file.lines().forEachLine(0, TimeFormat.DETECT_LINES, (n, text) -> lines.add(text), () -> false);
        } catch (IOException | RuntimeException e) {
            // nothing to detect from
        }
        return lines;
    }

    /** Seconds of a shift written {@code [±]h[:mm[:ss]]}, 0 if empty; null if invalid. */
    static Long parseShift(String text) {
        String s = text == null ? "" : text.strip();
        if (s.isEmpty()) {
            return 0L;
        }
        Matcher m = SHIFT.matcher(s);
        if (!m.matches()) {
            return null;
        }
        long h = Long.parseLong(m.group(2));
        long min = m.group(3) != null ? Long.parseLong(m.group(3)) : 0;
        long sec = m.group(4) != null ? Long.parseLong(m.group(4)) : 0;
        if (min > 59 || sec > 59) {
            return null;
        }
        long v = h * 3600 + min * 60 + sec;
        return m.group(1).isEmpty() || m.group(1).equals("+") ? v : -v;
    }

    /** A shift as {@code +h:mm} or {@code -h:mm:ss}, empty for none. */
    static String formatShift(long seconds) {
        if (seconds == 0) {
            return "";
        }
        long a = Math.abs(seconds);
        String s = String.format(Locale.ROOT, "%s%d:%02d", seconds < 0 ? "-" : "+", a / 3600, a / 60 % 60);
        return a % 60 != 0 ? s + String.format(Locale.ROOT, ":%02d", a % 60) : s;
    }

    /** The content of the dialog: the name and the table of the files. */
    static final class Editor extends JPanel {

        /** One file in the table. */
        static final class Row {
            final LogFile file;
            boolean checked;
            String pattern;
            String shift;
            final TimeFormat detected;
            final List<String> sample;

            Row(Candidate c, List<String> sample) {
                file = c.file();
                checked = c.checked();
                pattern = c.timeFormat() == null ? "" : c.timeFormat();
                shift = formatShift(c.shiftSeconds());
                this.sample = sample;
                detected = TimeFormat.detect(sample, TimeFormat.BUILT_IN);
            }

            String fileName() {
                return file.path().getFileName().toString();
            }

            /** The pattern's format, or null if there is none; throws if it is invalid. */
            TimeFormat custom() {
                return pattern.isBlank() ? null : TimeFormat.ofPattern(pattern.strip());
            }

            /** The format in effect: the pattern's if valid, else the detected one; may be null. */
            TimeFormat format() {
                try {
                    TimeFormat c = custom();
                    return c != null ? c : detected;
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }

            /** The first time stamp found with the format in effect, or null. */
            String firstTimeStamp() {
                TimeFormat f = format();
                if (f != null) {
                    for (String line : sample) {
                        String t = f.text(line);
                        if (t != null) {
                            return t;
                        }
                    }
                }
                return null;
            }
        }

        final List<Row> rows = new ArrayList<>();
        final JTextField name = new JTextField(40);
        final Model model = new Model();
        final JTable table = new JTable(model);
        final JLabel problem = new JLabel(" ");
        final JButton up = new JButton("▲");
        final JButton down = new JButton("▼");
        private final Color background;
        /** The name made from the files, as long as the user has not typed another. */
        private String autoName;
        /** True while the name is set to {@link #autoName}, which is no typing. */
        private boolean naming;

        Editor(List<Candidate> candidates, String initialName, Function<LogFile, List<String>> sampler,
               Color background) {
            super(new BorderLayout(0, 8));
            this.background = background;
            for (Candidate c : candidates) {
                rows.add(new Row(c, sampler.apply(c.file())));
            }

            JPanel top = new JPanel(new BorderLayout(6, 0));
            top.add(new JLabel(tr("merge.name")), BorderLayout.WEST);
            top.add(name, BorderLayout.CENTER);
            add(top, BorderLayout.NORTH);
            autoName = autoName();
            name.setText(initialName != null ? initialName : autoName);
            name.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    typed();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    typed();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    typed();
                }
            });
            if (initialName != null && !initialName.equals(autoName)) {
                autoName = null;
            }

            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setRowHeight(Math.max(table.getRowHeight(), 24));
            table.getTableHeader().setReorderingAllowed(false);
            table.putClientProperty("terminateEditOnFocusLost", true);
            table.setDefaultRenderer(Object.class, new Renderer());
            int[] widths = {28, 220, 250, 230, 80};
            for (int i = 0; i < widths.length; i++) {
                table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            }
            table.getColumnModel().getColumn(0).setMaxWidth(40);
            JScrollPane scroll = new JScrollPane(table);
            scroll.setPreferredSize(new Dimension(820, Math.min(10, Math.max(3, rows.size())) * table.getRowHeight()
                    + table.getTableHeader().getPreferredSize().height + 6));

            up.setToolTipText(tr("common.moveUp"));
            down.setToolTipText(tr("common.moveDown"));
            up.addActionListener(e -> move(-1));
            down.addActionListener(e -> move(1));
            JPanel moves = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            moves.add(up);
            moves.add(down);
            moves.add(new JLabel(tr("merge.orderHint")));

            JPanel south = new JPanel(new BorderLayout(0, 6));
            south.add(moves, BorderLayout.NORTH);
            south.add(Hint.label(tr("merge.hint"), 820), BorderLayout.CENTER);
            problem.setForeground(UIManager.getColor("Component.error.focusedBorderColor") != null
                    ? UIManager.getColor("Component.error.focusedBorderColor") : new Color(0xC03030));
            south.add(problem, BorderLayout.SOUTH);

            add(scroll, BorderLayout.CENTER);
            add(south, BorderLayout.SOUTH);
            changed();
        }

        private void typed() {
            if (!naming && autoName != null && !name.getText().equals(autoName)) {
                autoName = null;
            }
        }

        /** The checked files' names joined, as name for the merged tab. */
        private String autoName() {
            List<String> names = rows.stream().filter(r -> r.checked).map(Row::fileName).toList();
            return names.isEmpty() ? tr("merge.defaultName") : String.join(" + ", names);
        }

        void stopEditing() {
            if (table.isEditing()) {
                table.getCellEditor().stopCellEditing();
            }
        }

        /** Index of a checked row among the checked rows, which gives its color; -1 if not checked. */
        int colorIndex(int row) {
            if (!rows.get(row).checked) {
                return -1;
            }
            int i = 0;
            for (int r = 0; r < row; r++) {
                if (rows.get(r).checked) {
                    i++;
                }
            }
            return i;
        }

        void move(int delta) {
            stopEditing();
            int i = table.getSelectedRow();
            if (i < 0 || i + delta < 0 || i + delta >= rows.size()) {
                return;
            }
            rows.add(i + delta, rows.remove(i));
            model.fireTableDataChanged();
            table.setRowSelectionInterval(i + delta, i + delta);
            changed();
        }

        /** After a change: the name made from the files, and what keeps them from being merged. */
        void changed() {
            if (autoName != null) {
                autoName = autoName();
                naming = true;
                try {
                    name.setText(autoName);
                } finally {
                    naming = false;
                }
            }
            String p = problem();
            if (p == null) {
                List<String> none = rows.stream().filter(r -> r.checked && r.format() == null).map(Row::fileName)
                        .toList();
                p = none.isEmpty() ? null : tr("merge.noTimeStampWarning", String.join(", ", none));
            }
            problem.setText(p == null ? " " : p);
        }

        /** Why the files cannot be merged as they are, or null. */
        String problem() {
            int checked = 0;
            for (Row r : rows) {
                if (!r.checked) {
                    continue;
                }
                checked++;
                try {
                    r.custom();
                } catch (IllegalArgumentException e) {
                    return tr("merge.badPattern", r.fileName(), e.getMessage());
                }
                if (parseShift(r.shift) == null) {
                    return tr("merge.badShift", r.fileName(), r.shift);
                }
            }
            return checked < 2 ? tr("merge.needTwoChecked") : null;
        }

        /** The merged tab to open; call only if there is no {@link #problem()}. */
        FileEntry result() {
            List<FileEntry> files = new ArrayList<>();
            for (Row r : rows) {
                if (r.checked) {
                    Charset cs = r.file.forcedCharset();
                    FileEntry e = new FileEntry(r.file.path().toString(), null, cs == null ? null : cs.name());
                    e.setTimeFormat(r.pattern.strip());
                    e.setTimeShift(parseShift(r.shift));
                    files.add(e);
                }
            }
            String n = name.getText().strip();
            return FileEntry.merged(n.isEmpty() ? autoName() : n, files);
        }

        final class Model extends AbstractTableModel {
            private final String[] columns = {"", tr("merge.col.file"), tr("merge.col.timeStamp"),
                    tr("merge.col.format"), tr("merge.col.shift")};

            @Override
            public int getRowCount() {
                return rows.size();
            }

            @Override
            public int getColumnCount() {
                return columns.length;
            }

            @Override
            public String getColumnName(int c) {
                return columns[c];
            }

            @Override
            public Class<?> getColumnClass(int c) {
                return c == 0 ? Boolean.class : Object.class;
            }

            @Override
            public boolean isCellEditable(int r, int c) {
                return c == 0 || c == 3 || c == 4;
            }

            @Override
            public Object getValueAt(int r, int c) {
                Row row = rows.get(r);
                return switch (c) {
                    case 0 -> row.checked;
                    case 1 -> row.fileName();
                    case 2 -> row.firstTimeStamp();
                    case 3 -> row.pattern;
                    default -> row.shift;
                };
            }

            @Override
            public void setValueAt(Object v, int r, int c) {
                Row row = rows.get(r);
                switch (c) {
                    case 0 -> row.checked = Boolean.TRUE.equals(v);
                    case 3 -> row.pattern = v == null ? "" : v.toString();
                    case 4 -> row.shift = v == null ? "" : v.toString().strip();
                    default -> {
                        return;
                    }
                }
                fireTableDataChanged();
                changed();
            }
        }

        /** File names with their color, the time stamp found, and what is detected where no pattern is given. */
        private final class Renderer extends DefaultTableCellRenderer {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                                                           int r, int c) {
                // the colors set for the last cell would stay: DefaultTableCellRenderer keeps them
                setForeground(null);
                setBackground(null);
                super.getTableCellRendererComponent(t, value, selected, focus, r, c);
                Row row = rows.get(r);
                setIcon(null);
                setToolTipText(null);
                setFont(t.getFont());
                Color dim = selected ? getForeground() : Hint.color();
                switch (c) {
                    case 1 -> {
                        int ci = colorIndex(r);
                        setIcon(Icons.swatch(ci >= 0 ? OriginColors.stripe(ci, background) : null, 12, 12));
                        setToolTipText(row.file.path().toString());
                    }
                    case 2 -> {
                        if (value == null) {
                            setText(tr("merge.noTimeStamp"));
                            setForeground(dim);
                            setFont(t.getFont().deriveFont(Font.ITALIC));
                        }
                    }
                    case 3 -> {
                        if (row.pattern.isBlank()) {
                            setText(row.detected != null ? tr("merge.detected", row.detected.name())
                                    : tr("merge.notDetected"));
                            setForeground(dim);
                            setFont(t.getFont().deriveFont(Font.ITALIC));
                        } else {
                            try {
                                row.custom();
                            } catch (IllegalArgumentException e) {
                                setToolTipText(e.getMessage());
                                if (!selected) {
                                    setForeground(problem.getForeground());
                                }
                            }
                        }
                    }
                    case 4 -> {
                        if (parseShift(row.shift) == null && !selected) {
                            setForeground(problem.getForeground());
                        }
                    }
                    default -> {
                    }
                }
                return this;
            }
        }
    }
}
